// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Per-table override of the global time-aggregation defaults. All fields are optional —
 * {@code null}/blank means "fall back to the global setting from
 * {@link AppSettings#timeAggColumnDetection()} / {@link AppSettings#timeConvertConfig()}
 * / {@link AppSettings#timeDimensionConfig()}".
 *
 * <p>Stored keyed by bare table name (no schema prefix) so the same override applies
 * to every schema in which the table name appears.
 *
 * <ul>
 *   <li>{@code timeColumn} — pin which source column is the time column for this table
 *       (skip global name-matching).</li>
 *   <li>{@code measureColumns} — pin which columns are measures (SUM'd). Empty/null →
 *       fall back to global {@code measureColumnNames}.</li>
 *   <li>{@code carryThroughColumns} — explicit list of carry-through (group-by) columns.
 *       Empty/null → auto-derive at aggregation time.</li>
 *   <li>{@code excludeCarryThroughColumns} — extra exclusions on top of the global
 *       exclude list when auto-deriving carry-through columns.</li>
 * </ul>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TableTimeAggConfig(
        String timeColumn,
        Set<String> measureColumns,
        Set<String> carryThroughColumns,
        Set<String> excludeCarryThroughColumns) {

    public TableTimeAggConfig {
        measureColumns = measureColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(measureColumns));
        carryThroughColumns = carryThroughColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(carryThroughColumns));
        excludeCarryThroughColumns = excludeCarryThroughColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(excludeCarryThroughColumns));
    }
}
