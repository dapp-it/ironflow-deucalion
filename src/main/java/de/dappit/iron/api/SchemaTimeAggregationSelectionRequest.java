// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.MeasureAggType;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * User-curated schema-level aggregate-by-time launch request. Unlike
 * {@link SchemaTimeAggregationRequest} (default-behaviour sweep), this carries an
 * explicit per-table list — the UI builds it from a preview, lets the user uncheck
 * tables, and may override the dimensions and measures for individual tables.
 */
public record SchemaTimeAggregationSelectionRequest(
        String sourceId,
        String targetId,
        String database,
        String schema,
        List<String> defaultDimensionColumns,
        List<TableSelection> tables,
        ExecutionPolicy executionPolicy) {

    public SchemaTimeAggregationSelectionRequest {
        defaultDimensionColumns = defaultDimensionColumns == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(defaultDimensionColumns);
        tables = tables == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(tables);
    }

    /**
     * Per-table override. {@code dimensionColumns} (optional) overrides
     * {@link SchemaTimeAggregationSelectionRequest#defaultDimensionColumns()} for
     * this table only. {@code measureColumns} (optional) overrides the detector's
     * measure-list for this table only (must be a subset). {@code measureAggTypes}
     * (optional) supplies a one-shot per-measure aggregator override for this table
     * only — wins over {@code AppSettings.aggregateColumns[table][col].aggType}.
     */
    public record TableSelection(
            String table,
            List<String> dimensionColumns,
            List<String> measureColumns,
            Map<String, MeasureAggType> measureAggTypes) {

        public TableSelection {
            dimensionColumns = dimensionColumns == null
                    ? null
                    : Collections.unmodifiableList(dimensionColumns);
            measureColumns = measureColumns == null
                    ? null
                    : Collections.unmodifiableList(measureColumns);
            measureAggTypes = measureAggTypes == null
                    ? null
                    : Collections.unmodifiableMap(new LinkedHashMap<>(measureAggTypes));
        }

        public TableSelection(String table, List<String> dimensionColumns, List<String> measureColumns) {
            this(table, dimensionColumns, measureColumns, null);
        }
    }
}
