// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.Collections;
import java.util.List;

/**
 * Outcome of {@code TimeAggregationDetector#detect} for a
 * single table. {@link #aggregable()} is true iff a time column and at least one
 * measure column were resolved (either via per-table override or global detection
 * names). {@link #reason()} carries a non-null skip reason when {@code aggregable=false}.
 */
public record TableAggregability(
        boolean aggregable,
        String timeColumn,
        List<String> measureColumns,
        String reason) {

    public TableAggregability {
        measureColumns = measureColumns == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(measureColumns);
    }

    public static TableAggregability skip(String reason) {
        return new TableAggregability(false, null, List.of(), reason);
    }

    public static TableAggregability of(String timeColumn, List<String> measureColumns) {
        return new TableAggregability(true, timeColumn, measureColumns, null);
    }
}
