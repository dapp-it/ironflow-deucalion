// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Set;

/**
 * Configuration for dimension aggregation. A fact table is joined to a dimension table on
 * {@code fact.<factJoinColumn> = dim.<keyColumn>}; results are grouped by carry-through columns of the
 * dimension table (plus any discovered time dimensions) and project the configured measures + global
 * measure rules. Lives in {@code AppSettings}, parallel to {@code TimeDimensionConfig}.
 *
 * <p>A fact table is dimension-aggregable when it carries the {@link #factJoinColumn} (so it can join to
 * the dimension table); both base fact tables and their time-aggregated variants
 * ({@code tbl_orders_halfyear}) qualify, mirroring time-agg discovery.
 *
 * @param schema               dimension-table schema (null/blank ⇒ resolved via search_path / fact schema)
 * @param table                dimension table (required), e.g. {@code tbl_places}
 * @param keyColumn            dimension-table key the fact joins to (required)
 * @param factJoinColumn       the FK column on fact tables referencing {@link #keyColumn} (required)
 * @param carryThroughColumns  global available carry-through set (dimension-table columns); a named
 *                             aggregation picks a subset, and the operator may deselect at trigger time
 * @param measureRules         global measure rules (presence-gated)
 * @param aggregations         the named aggregations (identifier + its carry-through subset)
 * @param extraTables          extra tables joined to THIS base dimension table;
 *                             each contributes additional carry-through columns and is skipped when
 *                             not discoverable in the executed schema
 * @param factTablePattern     which discovered fact tables this base dimension applies to — a full-match
 *                             regex over the BASE fact name. Blank/null ⇒ every discovered fact (the
 *                             default: a base dimension applies to all of them). Mirrors
 *                             {@code CustomQueryConfig.schemaPattern}'s gate.
 * @param discoverByTimeColumns whether the BASE fact table must additionally carry one of the
 *                             time-aggregation "time column names" to be discovered as a fact —
 *                             the same rule time aggregation uses to discover ITS base tables.
 *                             Null/true ⇒ apply the gate (a base table with no time column offers
 *                             only its time-agg grain variants); false ⇒ the FK alone qualifies it.
 *                             Grain variants are never gated (they are time-agg products by construction).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DimensionAggConfig(
        String schema,
        String table,
        String keyColumn,
        String factJoinColumn,
        Set<String> carryThroughColumns,
        List<DimensionMeasureRule> measureRules,
        List<DimensionAggregation> aggregations,
        List<DimensionExtraTable> extraTables,
        String factTablePattern,
        Boolean discoverByTimeColumns
) {
    public DimensionAggConfig {
        extraTables = extraTables == null ? List.of() : List.copyOf(extraTables);
    }

    /** Back-compat constructor (pre-time-column-gate shape — the gate defaults on via null). */
    public DimensionAggConfig(String schema, String table, String keyColumn, String factJoinColumn,
                              Set<String> carryThroughColumns, List<DimensionMeasureRule> measureRules,
                              List<DimensionAggregation> aggregations, List<DimensionExtraTable> extraTables,
                              String factTablePattern) {
        this(schema, table, keyColumn, factJoinColumn, carryThroughColumns, measureRules, aggregations,
                extraTables, factTablePattern, null);
    }

    /** Back-compat constructor (no fact-table scoping — applies to every discovered fact). */
    public DimensionAggConfig(String schema, String table, String keyColumn, String factJoinColumn,
                              Set<String> carryThroughColumns, List<DimensionMeasureRule> measureRules,
                              List<DimensionAggregation> aggregations, List<DimensionExtraTable> extraTables) {
        this(schema, table, keyColumn, factJoinColumn, carryThroughColumns, measureRules, aggregations,
                extraTables, null, null);
    }

    /** The time-column discovery gate, defaulting ON for saved configs that predate the field. */
    public boolean discoverByTimeColumnsEnabled() {
        return discoverByTimeColumns == null || discoverByTimeColumns;
    }

    /** Back-compat constructor (no extra tables — the older shape). */
    public DimensionAggConfig(String schema, String table, String keyColumn, String factJoinColumn,
                              Set<String> carryThroughColumns, List<DimensionMeasureRule> measureRules,
                              List<DimensionAggregation> aggregations) {
        this(schema, table, keyColumn, factJoinColumn, carryThroughColumns, measureRules, aggregations,
                List.of(), null);
    }

    /** True when the minimum join wiring is present (dimension table + key + fact FK). */
    public boolean isComplete() {
        return table != null && !table.isBlank()
                && keyColumn != null && !keyColumn.isBlank()
                && factJoinColumn != null && !factJoinColumn.isBlank();
    }
}
