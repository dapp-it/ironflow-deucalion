// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Global location of the {@code time_dimension} helper table holding the dimension
 * columns the user can aggregate by (day / week / month / quarter / halfyear / year /
 * etc.). {@code null} (or any blank field) makes all aggregation requests fail
 * validation.
 *
 * <p>Joins the fact table on {@code fact.<detectedTime> = td.<idColumn>}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TimeDimensionConfig(
        String schema,
        String table,
        String idColumn,
        Set<String> availableDimensionColumns,
        Set<String> defaultDimensionColumns,
        Set<String> partitionDimensionColumns) {

    public TimeDimensionConfig {
        availableDimensionColumns = availableDimensionColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(availableDimensionColumns));
        defaultDimensionColumns = defaultDimensionColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(defaultDimensionColumns));
        partitionDimensionColumns = partitionDimensionColumns == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(partitionDimensionColumns));
    }

    /** Back-compat: no partition dimensions configured (e.g. old JSONB rows / pre-v5 callers). */
    public TimeDimensionConfig(String schema, String table, String idColumn,
                               Set<String> availableDimensionColumns, Set<String> defaultDimensionColumns) {
        this(schema, table, idColumn, availableDimensionColumns, defaultDimensionColumns, null);
    }

    public boolean isComplete() {
        return notBlank(table) && notBlank(idColumn) && !availableDimensionColumns.isEmpty();
    }

    /** Whether a dimension column is flagged "use as partition" on the time-aggregated result table. */
    public boolean isPartitionDimension(String dim) {
        return dim != null && partitionDimensionColumns.contains(dim);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
