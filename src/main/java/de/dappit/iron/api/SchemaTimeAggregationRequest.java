// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import java.util.List;

/**
 * Request to launch an "aggregate by time" sweep across every aggregable table
 * in a schema. The service discovers tables matching {@code tableRegex} (or all
 * tables when null), classifies each via {@code TimeAggregationDetector},
 * and enqueues one per-table time-aggregation job per aggregable table.
 *
 * <p>{@code dimensionColumns} is optional — when null/empty the
 * {@code TimeDimensionConfig.defaultDimensionColumns} from AppSettings is used.
 */
public record SchemaTimeAggregationRequest(
        String sourceId,
        String targetId,
        String database,
        String schema,
        String tableRegex,
        List<String> dimensionColumns,
        ExecutionPolicy executionPolicy) {
}
