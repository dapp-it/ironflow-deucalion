// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.MeasureAggType;
import java.util.List;
import java.util.Map;

/**
 * Request to launch an "aggregate by time" job — joins a source fact table with the
 * globally-configured {@code time_convert} (optional) and {@code time_dimension}
 * (required) helper tables to produce one aggregate table per requested dimension
 * column.
 *
 * <p>{@code carryThroughOverride} (optional) replaces both the per-table
 * {@code carryThroughColumns} override and the auto-derivation for this single run.
 * When non-null and non-empty, exactly these columns become carry-through (group-by)
 * keys; when null/empty the per-table override (if any) or the auto-derivation logic
 * applies.
 *
 * <p>{@code measureColumnsOverride} (optional) replaces the measure columns resolved
 * by {@code TimeAggregationDetector}. When non-null and
 * non-empty, exactly these columns are aggregated as measures for this single run;
 * each must be in the detector's measure list (we never aggregate columns the
 * detector did not recognise as numeric).
 *
 * <p>{@code measureAggTypes} (optional) supplies a one-shot per-measure aggregator
 * override for this single run. Wins over {@code AppSettings.aggregateColumns[table][col].aggType}.
 * Keys are measure column names; entries missing from the map fall through to the
 * AppSettings override or the auto-default.
 */
public record TimeAggregationRequest(
        String sourceId,
        String targetId,
        String database,
        String schema,
        String table,
        List<String> dimensionColumns,
        ExecutionPolicy executionPolicy,
        String whereClause,
        List<String> carryThroughOverride,
        List<String> measureColumnsOverride,
        Map<String, MeasureAggType> measureAggTypes) {

    /** A request that overrides neither the measure columns nor their aggregations. */
    public TimeAggregationRequest(
            String sourceId, String targetId, String database, String schema, String table,
            List<String> dimensionColumns, ExecutionPolicy executionPolicy, String whereClause,
            List<String> carryThroughOverride) {
        this(sourceId, targetId, database, schema, table, dimensionColumns, executionPolicy, whereClause,
                carryThroughOverride, null, null);
    }
}
