// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.DimensionMeasureRule;
import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.util.SqlDialect;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds the {@code SELECT} for one named dimension aggregation — pure + dialect-light so
 * it is fully unit-tested without a database. The fact table is LEFT-joined to the dimension table on
 * {@code fact.<fk> = dim.<key>}; the result groups by the carry-through dimension columns (plus any
 * discovered time-dimension id columns) and projects the measures.
 *
 * <p>Global measure rules are <b>concat-then-aggregate</b>: a single column aggregates directly
 * ({@code AGG(f.col)}); multiple columns are concatenated with the rule's delimiter first
 * ({@code AGG(CONCAT(f.c1, '<delim>', f.c2, …))}). Identifiers are assumed already validated upstream.
 *
 * <p>The statement itself is {@link FactAggregationSql}'s, the GROUP BY renderer every aggregation shares: this
 * builder joins the fact to its dimension tables into the one relation it reads.
 */
public final class DimensionAggregationSqlBuilder {

    /** A SELECT-list item: {@code expr AS alias}. Group keys reuse {@code expr} in GROUP BY. */
    public record Projection(String expr, String alias) {
        public String select() {
            return (alias == null || alias.isBlank()) ? expr : expr + " AS " + alias;
        }
    }

    /**
     * One discovered extra-table join: {@code LEFT JOIN <relation> <alias>
     * ON <leftAlias>.<baseJoinColumn> = <alias>.<extraJoinColumn>}. {@code leftAlias} names the
     * relation the extra hangs off — the base dimension ({@code d}, the pre-existing shape), the fact
     * ({@code f}), or an EARLIER extra's alias (snowflake depth ≥ 2).
     */
    public record ExtraJoin(String relation, String alias, String baseJoinColumn, String extraJoinColumn,
                            String leftAlias) {
        /** Back-compat constructor — extras joined the base dimension before. */
        public ExtraJoin(String relation, String alias, String baseJoinColumn, String extraJoinColumn) {
            this(relation, alias, baseJoinColumn, extraJoinColumn, "d");
        }
    }

    private DimensionAggregationSqlBuilder() {}

    /** Wrap {@code inner} in the SQL aggregator for {@code type} (mirrors time-agg's aggregate mapping). */
    public static String aggregate(MeasureAggType type, String inner) {
        return aggregate(type, inner, SqlDialect.UNKNOWN);
    }

    /** As {@link #aggregate(MeasureAggType, String)}, with the list aggregates spelled per {@code dialect}. */
    public static String aggregate(MeasureAggType type, String inner, SqlDialect dialect) {
        SqlDialect d = dialect == null ? SqlDialect.UNKNOWN : dialect;
        MeasureAggType t = type == null ? MeasureAggType.SUM : type;
        return switch (t) {
            case SUM -> "SUM(" + inner + ")";
            case COUNT -> "COUNT(" + inner + ")";
            case AVG -> "AVG(" + inner + ")";
            case MIN -> "MIN(" + inner + ")";
            case MAX -> "MAX(" + inner + ")";
            case ARRAY_AGG -> d.arrayAggregate(inner, false);
            case ARRAY_AGG_DISTINCT -> d.arrayAggregate(inner, true);
            case ARRAY_UNIQUE_AGG -> "ARRAY_UNIQUE_AGG(" + inner + ")";
            case COUNT_STAR -> "COUNT(*)";                      // Inner is ignored by design
            case COUNT_DISTINCT -> "COUNT(DISTINCT " + inner + ")";
        };
    }

    /** The aggregated inner expression for a measure rule: a single column, or a CONCAT of many. */
    public static String ruleInnerExpr(DimensionMeasureRule rule, String factAlias) {
        List<String> cols = rule.columns() == null ? List.of() : rule.columns();
        if (cols.size() == 1) {
            return factAlias + "." + cols.get(0);
        }
        StringBuilder sb = new StringBuilder("CONCAT(");
        String delim = rule.delimiterOrDefault().replace("'", "''");
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) sb.append(", '").append(delim).append("', ");
            sb.append(factAlias).append(".").append(cols.get(i));
        }
        return sb.append(")").toString();
    }

    /** The full {@code AGG(...) AS alias} projection for a global measure rule. */
    public static Projection ruleProjection(DimensionMeasureRule rule, String factAlias) {
        return ruleProjection(rule, factAlias, SqlDialect.UNKNOWN);
    }

    /** As {@link #ruleProjection(DimensionMeasureRule, String)}, spelled per {@code dialect}. */
    public static Projection ruleProjection(DimensionMeasureRule rule, String factAlias, SqlDialect dialect) {
        String alias = (rule.resultColumnName() == null || rule.resultColumnName().isBlank())
                ? defaultRuleAlias(rule) : rule.resultColumnName();
        // COUNT_STAR takes no source column — the inner expression is not built at all.
        String inner = rule.aggType() == MeasureAggType.COUNT_STAR ? "" : ruleInnerExpr(rule, factAlias);
        return new Projection(aggregate(rule.aggType(), inner, dialect), alias);
    }

    private static String defaultRuleAlias(DimensionMeasureRule rule) {
        if (rule.aggType() == MeasureAggType.COUNT_STAR) {
            return "row_count"; // No columns to derive a name from
        }
        String cols = String.join("_", rule.columns() == null ? List.of() : rule.columns());
        String agg = (rule.aggType() == null ? MeasureAggType.SUM : rule.aggType()).name().toLowerCase(Locale.ROOT);
        return cols + "_" + agg;
    }

    /**
     * Assemble the SELECT. {@code groupKeys} (ordered: time-dim id columns first, then carry-through dim
     * columns) appear in both the SELECT list and GROUP BY; {@code measures} appear last, in the SELECT
     * list only. {@code nullFilterExpr} (typically the first carry-through {@code d.<col>}) filters the
     * unmatched-dimension bucket via {@code WHERE <expr> IS NOT NULL}; null/blank ⇒ no filter.
     */
    public static String buildSelectSql(String factRelation, String dimRelation, String factJoinColumn,
                                        String dimKeyColumn, List<Projection> groupKeys, List<Projection> measures,
                                        String nullFilterExpr) {
        return buildSelectSql(factRelation, dimRelation, factJoinColumn, dimKeyColumn, List.of(),
                groupKeys, measures, nullFilterExpr);
    }

    /** Redesign overload: the base join plus every DISCOVERED extra-table join. */
    public static String buildSelectSql(String factRelation, String dimRelation, String factJoinColumn,
                                        String dimKeyColumn, List<ExtraJoin> extraJoins,
                                        List<Projection> groupKeys, List<Projection> measures,
                                        String nullFilterExpr) {
        if (groupKeys == null || groupKeys.isEmpty()) {
            throw new IllegalArgumentException("at least one group key (carry-through or time dimension) is required");
        }
        // A duplicate output column previously surfaced only at CTAS time as a raw engine
        // error. Detect collisions here (case-insensitive, like the engines) and name the columns.
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        List<String> duplicates = new ArrayList<>();
        java.util.stream.Stream.concat(groupKeys.stream(), measures == null ? java.util.stream.Stream.<Projection>empty() : measures.stream())
                .map(p -> (p.alias() == null || p.alias().isBlank()) ? p.expr() : p.alias())
                .forEach(alias -> {
                    if (!seen.add(alias.toLowerCase(java.util.Locale.ROOT))) {
                        duplicates.add(alias);
                    }
                });
        if (!duplicates.isEmpty()) {
            throw new IllegalArgumentException("duplicate result column(s): " + String.join(", ", duplicates)
                    + " — rename via resultColumnNames / measure resultColumnName");
        }
        Source source = source(factRelation, dimRelation, factJoinColumn, dimKeyColumn, extraJoins, nullFilterExpr);
        return FactAggregationSql.select(source.relation(), groupKeys, measures, source.where());
    }

    /**
     * The rows a dimension aggregation reads: the fact {@code f} LEFT-joined to {@code d} and every extra — one
     * relation, {@link FactAggregationSql}'s FROM — and the unmatched-dimension filter. What {@link #buildSelectSql}
     * groups, what {@link #buildSourceCountSql} counts, and what a rebuild's verification totals.
     */
    public record Source(String relation, String where) {}

    /** The {@link Source} of {@link #buildSelectSql}'s arguments — the same relation, the same filter. */
    public static Source source(String factRelation, String dimRelation, String factJoinColumn, String dimKeyColumn,
                                List<ExtraJoin> extraJoins, String nullFilterExpr) {
        return new Source(joined(factRelation, dimRelation, factJoinColumn, dimKeyColumn, extraJoins),
                notNull(nullFilterExpr));
    }

    /**
     * {@code SELECT COUNT(*)} over exactly the rows the aggregation SELECT reads —
     * same FROM/JOINs/WHERE, no projections or GROUP BY. The zero-row diagnostic previously wrapped the
     * whole aggregated SELECT, re-running the aggregation and reporting GROUP counts as "source rows".
     */
    public static String buildSourceCountSql(String factRelation, String dimRelation, String factJoinColumn,
                                             String dimKeyColumn, List<ExtraJoin> extraJoins,
                                             String nullFilterExpr) {
        Source source = source(factRelation, dimRelation, factJoinColumn, dimKeyColumn, extraJoins, nullFilterExpr);
        return FactAggregationSql.count(source.relation(), source.where());
    }

    /** The fact {@code f} LEFT-joined to the dimension {@code d} on {@code f.<fk> = d.<key>}, then every extra. */
    private static String joined(String factRelation, String dimRelation, String factJoinColumn,
                                 String dimKeyColumn, List<ExtraJoin> extraJoins) {
        List<ExtraJoin> joins = new ArrayList<>();
        joins.add(new ExtraJoin(dimRelation, "d", factJoinColumn, dimKeyColumn, "f"));
        if (extraJoins != null) {
            joins.addAll(extraJoins);
        }
        return FactAggregationSql.joined(factRelation, "f", joins);
    }

    /** The unmatched-dimension filter, {@code <expr> IS NOT NULL}; none for a blank expression. */
    private static String notNull(String nullFilterExpr) {
        return nullFilterExpr == null || nullFilterExpr.isBlank() ? null : nullFilterExpr + " IS NOT NULL";
    }
}
