// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.query.DimensionAggregationSqlBuilder.ExtraJoin;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.Projection;
import java.util.ArrayList;
import java.util.List;

/**
 * The GROUP BY every Iron-Flow aggregation renders, in ONE place: {@code SELECT <group keys>, <measures> FROM
 * <relation> [WHERE <where>] GROUP BY <group keys>}. A denormalised fact — one table that already carries every
 * dimension, e.g. trips with their borough, zone, payment and day — is pre-aggregated with {@link #select} alone. The
 * dimension aggregation ({@link DimensionAggregationSqlBuilder}) and a time aggregation
 * render their fact with its LEFT JOINs as one relation through {@link #joined} and call
 * the same {@link #select}, and {@link #count} for their zero-row diagnostic over the same rows.
 *
 * <p><b>Identifiers.</b> This class renders; it does not quote. Every identifier in the pieces it is given was quoted —
 * and so validated through {@code SqlIdentifiers} — by the caller, with {@link de.dappit.iron.util.SqlDialect}'s
 * {@code quoteIdentifier} / {@code qualified}, or validated by {@code SqlIdentifiers.requireValidIdentifier} where the
 * caller's convention is the bare name. Pure: no I/O, no dialect of its own.
 */
public final class FactAggregationSql {

    private FactAggregationSql() {}

    /**
     * {@code SELECT <groupKeys…>, <measures…> FROM <factRelation> [WHERE <where>] GROUP BY <each group key's expr>} —
     * a GROUP BY over ONE relation: a table (the pre-aggregation of a denormalised fact), or a fact with its dimension
     * tables LEFT-JOINed into one relation by {@link #joined}.
     *
     * <pre>{@code
     * SqlDialect d = SqlDialect.STARROCKS;
     * FactAggregationSql.select(d.qualified("demo", "taxi_trips"),
     *         List.of(new Projection(d.quoteIdentifier("zone"), d.quoteIdentifier("zone"))),
     *         List.of(new Projection(DimensionAggregationSqlBuilder.aggregate(MeasureAggType.SUM,
     *                 d.quoteIdentifier("fare"), d), d.quoteIdentifier("fare"))),
     *         null);
     * // SELECT `zone` AS `zone`, SUM(`fare`) AS `fare` FROM `demo`.`taxi_trips` GROUP BY `zone`
     * }</pre>
     *
     * @param factRelation the relation after {@code FROM}: a table qualified and quoted through
     *                     {@code SqlDialect.qualified}, optionally followed by its correlation name — or what
     *                     {@link #joined} renders
     * @param groupKeys    at least one: {@code expr AS alias} in the SELECT list, in order, and each {@code expr} again
     *                     in the GROUP BY, in the same order
     * @param measures     the aggregated projections, after the group keys; none (or null) is a distinct grain
     * @param where        the row filter, emitted VERBATIM. Contract: a boolean SQL expression the caller BUILT from
     *                     validated pieces — identifiers quoted through {@code SqlDialect}, literals it rendered itself,
     *                     and a user's filter only as {@code WhereFilter}'s judged rendering (iron-sql-rules: that
     *                     module depends on this one, so the typed filter cannot be this parameter's type) — never
     *                     text a caller or user supplied spliced in raw. Null or blank: no WHERE.
     * @throws IllegalArgumentException when {@code factRelation} is blank, there is no group key, or a projection has
     *                                  no expression
     */
    public static String select(String factRelation, List<Projection> groupKeys, List<Projection> measures,
            String where) {
        if (groupKeys == null || groupKeys.isEmpty()) {
            throw new IllegalArgumentException("a GROUP BY needs at least one group key");
        }
        List<String> items = new ArrayList<>();
        List<String> groupBy = new ArrayList<>();
        for (Projection key : groupKeys) {
            items.add(requireExpr(key).select());
            groupBy.add(key.expr());
        }
        if (measures != null) {
            for (Projection measure : measures) {
                items.add(requireExpr(measure).select());
            }
        }
        return "SELECT " + String.join(", ", items) + from(factRelation, where) + " GROUP BY "
                + String.join(", ", groupBy);
    }

    /**
     * {@code SELECT COUNT(*) FROM <factRelation> [WHERE <where>]} — the rows {@link #select} groups, counted: the
     * zero-row diagnostic that tells "the source matches nothing" from "the build lost them". The same contracts as
     * {@link #select}.
     */
    public static String count(String factRelation, String where) {
        return "SELECT COUNT(*)" + from(factRelation, where);
    }

    /**
     * {@code SELECT COUNT(*)[, <expr>…] FROM <relation> [WHERE <where>]} — a relation's GRAND totals: its row count,
     * then each projection's expression over all of its rows, no GROUP BY. A build's verification asks it twice
     * — over the source rows the build read, with the
     * build's own measure aggregates, and over the build, re-aggregating its columns. The answer is read by position,
     * so aliases are not rendered; otherwise the same contracts as {@link #select}.
     */
    public static String totals(String relation, List<Projection> totals, String where) {
        List<String> items = new ArrayList<>();
        items.add("COUNT(*)");
        if (totals != null) {
            for (Projection total : totals) {
                items.add(requireExpr(total).expr());
            }
        }
        return "SELECT " + String.join(", ", items) + from(relation, where);
    }

    /**
     * {@code <factRelation> <factAlias> LEFT JOIN <relation> <alias> ON <leftAlias>.<baseJoinColumn> =
     * <alias>.<extraJoinColumn> …} — a fact and its dimension tables as the ONE relation {@link #select} and
     * {@link #count} read. Each join hangs off the relation its {@code leftAlias} names (blank: the base dimension,
     * {@code d}); the pieces follow {@link #select}'s identifier rule.
     */
    public static String joined(String factRelation, String factAlias, List<ExtraJoin> joins) {
        StringBuilder relation = new StringBuilder(factRelation).append(' ').append(factAlias);
        if (joins != null) {
            for (ExtraJoin join : joins) {
                relation.append(" LEFT JOIN ").append(join.relation()).append(' ').append(join.alias())
                        .append(" ON ")
                        .append(join.leftAlias() == null || join.leftAlias().isBlank() ? "d" : join.leftAlias())
                        .append('.').append(join.baseJoinColumn())
                        .append(" = ").append(join.alias()).append('.').append(join.extraJoinColumn());
            }
        }
        return relation.toString();
    }

    /** {@code " FROM <relation>[ WHERE <where>]"}, refusing a blank relation. */
    private static String from(String factRelation, String where) {
        if (factRelation == null || factRelation.isBlank()) {
            throw new IllegalArgumentException("a GROUP BY needs a relation to read");
        }
        return " FROM " + factRelation + (where == null || where.isBlank() ? "" : " WHERE " + where);
    }

    private static Projection requireExpr(Projection projection) {
        if (projection == null || projection.expr() == null || projection.expr().isBlank()) {
            throw new IllegalArgumentException("a projection needs an expression: " + projection);
        }
        return projection;
    }
}
