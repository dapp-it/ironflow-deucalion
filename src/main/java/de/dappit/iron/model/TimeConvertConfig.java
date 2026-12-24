// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Global location of the {@code time_convert} helper table that maps raw fact-table
 * time values to a standardised time string. {@code null} (or any blank required field)
 * disables the {@code ARRAY_AGG(DISTINCT tc.timeStandardColumn)} projection in the
 * aggregate SELECT.
 *
 * <p>Joins the fact table on {@code fact.<detectedTime> = tc.<idColumn>}. The standardised
 * value is projected under {@code outputColumnName} (defaults to {@value #DEFAULT_OUTPUT_COLUMN}
 * when blank/null).
 *
 * <p>By default the column is aggregated as {@code ARRAY_AGG(DISTINCT tc.timeStandardColumn)}.
 * For any dimension listed in {@code groupByDimensions} the column is instead projected raw
 * ({@code tc.timeStandardColumn}) and added to the {@code GROUP BY} clause, so that dimension's
 * aggregate carries a single grouped time value rather than an array. The set is empty by
 * default, preserving the array-aggregation behaviour for every dimension.
 *
 * <p>For a group-by dimension an optional per-dimension output column name may be supplied in
 * {@code groupByDimensionOutputColumns} (dimension -&gt; column name, case-insensitive keys).
 * When present and non-blank the projected raw value is aliased with that name instead of the
 * global {@link #outputColumnName}; otherwise it falls back to the global value. The map only
 * affects group-by dimensions — array-aggregated dimensions always use the global name.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TimeConvertConfig(
        String schema,
        String table,
        String idColumn,
        String timeStandardColumn,
        String outputColumnName,
        Set<String> groupByDimensions,
        Map<String, String> groupByDimensionOutputColumns) {

    public static final String DEFAULT_OUTPUT_COLUMN = "time_standards";

    public TimeConvertConfig {
        groupByDimensions = groupByDimensions == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(groupByDimensions));
        if (groupByDimensionOutputColumns == null || groupByDimensionOutputColumns.isEmpty()) {
            groupByDimensionOutputColumns = Collections.emptyMap();
        } else {
            Map<String, String> normalised = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : groupByDimensionOutputColumns.entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                normalised.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
            groupByDimensionOutputColumns = Collections.unmodifiableMap(normalised);
        }
    }

    public boolean isComplete() {
        return notBlank(table) && notBlank(idColumn) && notBlank(timeStandardColumn);
    }

    /** The effective output column name, falling back to {@value #DEFAULT_OUTPUT_COLUMN}. */
    public String resolvedOutputColumnName() {
        return notBlank(outputColumnName) ? outputColumnName : DEFAULT_OUTPUT_COLUMN;
    }

    /**
     * The effective output column name for a specific aggregation {@code dim}. When {@code dim}
     * is a group-by dimension with a non-blank per-dimension override in
     * {@code groupByDimensionOutputColumns} (case-insensitive) that override is used; otherwise
     * the global {@link #resolvedOutputColumnName()} applies.
     */
    public String resolvedOutputColumnName(String dim) {
        if (dim != null && isGroupByDimension(dim) && !groupByDimensionOutputColumns.isEmpty()) {
            String override = groupByDimensionOutputColumns.get(dim.toLowerCase(Locale.ROOT));
            if (notBlank(override)) {
                return override;
            }
        }
        return resolvedOutputColumnName();
    }

    /**
     * Whether the standardised time column should be projected raw and added to the
     * {@code GROUP BY} for the given aggregation dimension (case-insensitive), instead of
     * being aggregated as a distinct array.
     */
    public boolean isGroupByDimension(String dim) {
        if (dim == null || groupByDimensions.isEmpty()) {
            return false;
        }
        String needle = dim.toLowerCase(Locale.ROOT);
        for (String d : groupByDimensions) {
            if (d != null && d.toLowerCase(Locale.ROOT).equals(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
