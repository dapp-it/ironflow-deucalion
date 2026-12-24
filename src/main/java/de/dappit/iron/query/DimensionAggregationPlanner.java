// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.DimensionAggregation;
import de.dappit.iron.model.DimensionMeasureRule;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.Projection;
import de.dappit.iron.util.OneLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pure planning for one named dimension aggregation: turns the config + the fact table's
 * columns into the SELECT projections (group keys + measures), the result-table name, and the partition
 * columns — all without I/O, so it is fully unit-tested. The service then feeds these to
 * {@link DimensionAggregationSqlBuilder} and wraps the SELECT in a CTAS with the partitioning.
 *
 * <p>Conventions: carry-through dimension columns project as {@code d.<col> AS id_<col>} (the {@code id_}
 * prefix, configurable per column via {@code resultColumnNames}); time-dimension columns (present on a
 * time-aggregated fact table, e.g. {@code id_<dim>}) project as {@code f.<idCol> AS <idCol>}. Global
 * measure rules are presence-gated against the fact's columns and built concat-then-aggregate.
 */
public final class DimensionAggregationPlanner {

    private DimensionAggregationPlanner() {}

    /**
     * Group keys in SELECT order: <b>time-dimension id columns first</b>, then carry-through dim columns
     * (id_ prefixed) in configured order. (Measures are appended after these by the SQL builder.)
     */
    public static List<Projection> groupKeys(DimensionAggregation agg, List<String> timeDimIdColumns) {
        return groupKeys(agg, timeDimIdColumns, null, java.util.Map.of());
    }

    /**
     * Group keys. SELECT order: the <b>identifier column first</b> (when
     * {@code identifierAlias} names the relation carrying it — the identifier is BOTH a group key and a
     * projected column under its own name), then time-dimension id columns, then base-dim carry-throughs,
     * then per-extra-table carry-throughs (only for extra tables present in {@code extraAliasByTable} —
     * undiscovered extras drop out with their columns).
     *
     * @throws IllegalArgumentException when a time-dimension column is no bare identifier: those names are read from the fact table,
     *                                  so whoever can create a table there chose them
     */
    public static List<Projection> groupKeys(DimensionAggregation agg, List<String> timeDimIdColumns,
                                             String identifierAlias,
                                             java.util.Map<String, String> extraAliasByTable) {
        List<Projection> keys = new ArrayList<>();
        if (identifierAlias != null && !identifierAlias.isBlank()
                && agg.identifier() != null && !agg.identifier().isBlank()) {
            keys.add(new Projection(identifierAlias + "." + agg.identifier(), agg.identifier()));
        }
        if (timeDimIdColumns != null) {
            for (String idCol : timeDimIdColumns) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(idCol, "time dimension column of the fact table");
                keys.add(new Projection("f." + idCol, idCol));
            }
        }
        if (agg.carryThroughColumns() != null) {
            for (String col : agg.carryThroughColumns()) {
                keys.add(new Projection("d." + col, carryThroughAlias(agg, col)));
            }
        }
        if (agg.extraCarryThroughColumns() != null && extraAliasByTable != null) {
            for (var entry : agg.extraCarryThroughColumns().entrySet()) {
                String alias = extraAliasByTable.get(entry.getKey());
                if (alias == null || entry.getValue() == null) {
                    continue; // extra table not discovered in this schema — its carry-throughs drop out
                }
                for (String col : entry.getValue()) {
                    keys.add(new Projection(alias + "." + col, carryThroughAlias(agg, col)));
                }
            }
        }
        return keys;
    }

    /** A carry-through column's output alias: an explicit override, else {@code id_<col>}. */
    static String carryThroughAlias(DimensionAggregation agg, String col) {
        if (agg.resultColumnNames() != null) {
            String override = agg.resultColumnNames().get(col);
            if (override != null && !override.isBlank()) {
                return override;
            }
        }
        return "id_" + col;
    }

    /** One measure-bearing relation: its SQL alias + its discovered (case-folded) columns. */
    public record MeasureSource(String alias, Set<String> columns) {}

    /** Measures from the global rules whose columns are all present on the fact ("if present"). */
    public static List<Projection> measures(List<DimensionMeasureRule> rules, Set<String> factColumns) {
        return measures(rules, new MeasureSource("f", factColumns == null ? Set.of() : factColumns),
                java.util.Map.of());
    }

    /**
     * Source-bound measures. A rule binds to the FACT by default; {@code sourceTable} names the
     * base dimension or an extra table instead ({@code sourcesByTable}, keyed by lowercase table name).
     * The presence gate runs against the BOUND relation's discovered columns — a rule whose source is
     * unknown/undiscovered drops out exactly like a fact rule with an absent column always has.
     * {@code COUNT_STAR} needs no columns; when source-bound, it still requires the source to exist.
     */
    public static List<Projection> measures(List<DimensionMeasureRule> rules, MeasureSource fact,
                                            java.util.Map<String, MeasureSource> sourcesByTable) {
        return measures(rules, fact, sourcesByTable, de.dappit.iron.util.SqlDialect.UNKNOWN);
    }

    /** As above, with the list aggregates spelled per {@code dialect} (genuine MySQL has no ARRAY_AGG). */
    public static List<Projection> measures(List<DimensionMeasureRule> rules, MeasureSource fact,
                                            java.util.Map<String, MeasureSource> sourcesByTable,
                                            de.dappit.iron.util.SqlDialect dialect) {
        return appliedMeasures(rules, fact, sourcesByTable, dialect).stream().map(AppliedMeasure::projection)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * A measure rule that applies, with the projection it renders — what a measure column of the result IS (its rule:
     * the source column(s), the aggregation, the table it binds to) beside the SQL that computes it, so a reader of
     * the result (a rebuild's verification, the aggregate catalog) never re-derives it.
     */
    public record AppliedMeasure(DimensionMeasureRule rule, Projection projection) {}

    /** {@link #measures}, each with the rule it applies — the same rules, the same order, the same projections. */
    public static List<AppliedMeasure> appliedMeasures(List<DimensionMeasureRule> rules, MeasureSource fact,
                                                       java.util.Map<String, MeasureSource> sourcesByTable,
                                                       de.dappit.iron.util.SqlDialect dialect) {
        List<AppliedMeasure> out = new ArrayList<>();
        if (rules == null) {
            return out;
        }
        for (DimensionMeasureRule rule : rules) {
            MeasureSource source;
            if (rule.sourceTable() == null || rule.sourceTable().isBlank()) {
                source = fact;
            } else {
                source = sourcesByTable.get(rule.sourceTable().toLowerCase(Locale.ROOT));
                if (source == null) {
                    continue; // unknown/undiscovered source relation — the rule drops out
                }
            }
            Set<String> present = source.columns() == null ? Set.of()
                    : source.columns().stream().map(c -> c.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
            List<String> cols = rule.columns() == null ? List.of() : rule.columns();
            boolean applies = rule.aggType() == de.dappit.iron.model.MeasureAggType.COUNT_STAR
                    ? cols.isEmpty() || cols.stream().allMatch(c -> present.contains(c.toLowerCase(Locale.ROOT)))
                    : !cols.isEmpty() && cols.stream().allMatch(c -> present.contains(c.toLowerCase(Locale.ROOT)));
            if (applies) {
                out.add(new AppliedMeasure(rule, DimensionAggregationSqlBuilder.ruleProjection(rule, source.alias(),
                        dialect)));
            }
        }
        return out;
    }

    /**
     * Identifier-shape validation for every config-carried column name that
     * reaches generated SQL, with the offending field named. Used at BOTH boundaries: save time
     * ({@code AppSettingsService.validate}) so a bad config never persists, and run time (the service's
     * per-aggregation guard) for request-carried legacy configs that predate the save-time rule.
     * The measure delimiter is a literal, not an identifier — single quotes are escaped by the builder,
     * but a backslash breaks/escapes the literal on MySQL-family engines, so it is refused outright.
     * A blank identifier or result table names nothing and passes.
     */
    public static void requireIdentifierSafe(DimensionAggregation agg, List<DimensionMeasureRule> measureRules) {
        if (agg.identifier() != null && !agg.identifier().isBlank()) {
            de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(agg.identifier(), "aggregation identifier");
        }
        if (agg.resultTable() != null && !agg.resultTable().isBlank()) {
            de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(agg.resultTable(), "resultTable");
        }
        agg.partitionByDimensions().forEach(col -> de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(col, "partitionByDimension"));
        agg.timeDimensions().forEach(grain -> de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(grain, "timeDimension"));
        for (String col : agg.carryThroughColumns() == null ? Set.<String>of() : agg.carryThroughColumns()) {
            de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(col, "carryThroughColumn");
        }
        if (agg.resultColumnNames() != null) {
            agg.resultColumnNames().forEach((col, alias) -> {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(col, "resultColumnNames key");
                if (alias != null && !alias.isBlank()) {
                    de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(alias, "resultColumnNames value");
                }
            });
        }
        agg.extraCarryThroughColumns().forEach((table, cols) ->
                cols.forEach(col -> de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(col, "extraCarryThroughColumn")));
        for (DimensionMeasureRule rule : measureRules == null ? List.<DimensionMeasureRule>of() : measureRules) {
            if (rule == null) {
                continue;
            }
            if (rule.resultColumnName() != null && !rule.resultColumnName().isBlank()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(rule.resultColumnName(), "measure resultColumnName");
            }
            for (String col : rule.columns() == null ? List.<String>of() : rule.columns()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(col, "measure column");
            }
            if (rule.delimiter() != null && rule.delimiter().contains("\\")) {
                throw new IllegalArgumentException(
                        "measure delimiter must not contain a backslash (breaks MySQL-family string literals)");
            }
            if (rule.sourceTable() != null && !rule.sourceTable().isBlank()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(rule.sourceTable(), "measure sourceTable");
            }
        }
    }

    /**
     * Whole-config validation for save time — structural identifiers, extra-table join fields,
     * per-aggregation fields, and duplicate aggregation identifiers (which would collapse run-row
     * tracking at execution time).
     */
    public static void requireIdentifierSafe(de.dappit.iron.model.DimensionAggConfig config) {
        de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(config.table(), "dimension table");
        de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(config.keyColumn(), "keyColumn");
        de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(config.factJoinColumn(), "factJoinColumn");
        if (config.schema() != null && !config.schema().isBlank()) {
            de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(config.schema(), "dimension schema");
        }
        for (var extra : config.extraTables()) {
            if (extra == null) {
                continue;
            }
            if (extra.table() != null && !extra.table().isBlank()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(extra.table(), "extra table");
            }
            if (extra.baseJoinColumn() != null && !extra.baseJoinColumn().isBlank()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(extra.baseJoinColumn(), "extra baseJoinColumn");
            }
            if (extra.extraJoinColumn() != null && !extra.extraJoinColumn().isBlank()) {
                de.dappit.iron.util.SqlIdentifiers.requireValidIdentifier(extra.extraJoinColumn(), "extra extraJoinColumn");
            }
        }
        // joinTo must reference the dim, the fact, or an extra configured EARLIER in the list
        // (one-pass resolution at run time) — a forward/unknown reference is a config error, named.
        Set<String> earlierExtras = new java.util.HashSet<>();
        for (var extra : config.extraTables()) {
            if (extra == null || extra.table() == null || extra.table().isBlank()) {
                continue;
            }
            String joinTo = extra.joinTo();
            if (joinTo != null && !joinTo.isBlank()
                    && !"dim".equalsIgnoreCase(joinTo) && !"fact".equalsIgnoreCase(joinTo)
                    && !joinTo.equalsIgnoreCase(config.table())
                    && !earlierExtras.contains(joinTo.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(OneLine.of("extra table '" + extra.table() + "' joins '" + joinTo
                        + "' which is not 'dim', 'fact', or an extra table configured earlier in the list"));
            }
            earlierExtras.add(extra.table().toLowerCase(Locale.ROOT));
        }
        Set<String> seen = new java.util.HashSet<>();
        Set<String> explicitNames = new java.util.HashSet<>();
        for (DimensionAggregation agg : config.aggregations() == null
                ? List.<DimensionAggregation>of() : config.aggregations()) {
            if (agg == null) {
                continue;
            }
            if (agg.identifier() != null && !agg.identifier().isBlank()
                    && !seen.add(agg.identifier().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(OneLine.of("duplicate aggregation identifier '" + agg.identifier()
                        + "' in dimension config '" + config.table() + "'"));
            }
            requireIdentifierSafe(agg, config.measureRules());
            // Explicit result-table names are unique across the config's aggregations.
            if (agg.resultTable() != null && !agg.resultTable().isBlank()
                    && !explicitNames.add(agg.resultTable().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(OneLine.of("duplicate explicit resultTable '" + agg.resultTable()
                        + "' in dimension config '" + config.table() + "'"));
            }
        }
    }

    /**
     * Result-table name. If {@code factTable} ends with a configured time-dimension suffix
     * ({@code tbl_orders_halfyear} with {@code halfyear} a configured dim), the identifier is inserted
     * before it ({@code tbl_orders_country_halfyear}); otherwise the identifier is appended
     * ({@code tbl_orders_country}).
     */
    /**
     * The effective result-table name for an aggregation — its explicit {@code resultTable}
     * when set, else derived from fact + identifier. Grain-variant facts ALWAYS append the grain
     * (explicit or derived), preserving the name ≡ grain invariant.
     */
    public static String resultTableName(String factTable, DimensionAggregation agg, Set<String> configuredTimeDims) {
        String explicit = agg.resultTable();
        if (explicit == null || explicit.isBlank()) {
            return resultTableName(factTable, agg.identifier(), configuredTimeDims);
        }
        if (configuredTimeDims != null) {
            for (String dim : configuredTimeDims) {
                if (factTable.toLowerCase(Locale.ROOT).endsWith("_" + dim.toLowerCase(Locale.ROOT))) {
                    return explicit + "_" + dim;
                }
            }
        }
        return explicit;
    }

    public static String resultTableName(String factTable, String identifier, Set<String> configuredTimeDims) {
        if (configuredTimeDims != null) {
            for (String dim : configuredTimeDims) {
                String suffix = "_" + dim.toLowerCase(Locale.ROOT);
                if (factTable.toLowerCase(Locale.ROOT).endsWith(suffix)) {
                    String base = factTable.substring(0, factTable.length() - suffix.length());
                    return base + "_" + identifier + "_" + dim;
                }
            }
        }
        return factTable + "_" + identifier;
    }
}
