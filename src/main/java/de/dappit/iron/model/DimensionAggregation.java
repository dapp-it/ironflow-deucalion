// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;
import java.util.Set;

/**
 * A named dimension aggregation. The {@link #identifier} is the result-table naming token
 * (e.g. {@code country} → {@code tbl_orders_country[_halfyear]}); it need not be a column. The aggregation
 * groups by its {@link #carryThroughColumns} — a subset of the globally-configured carry-through set
 * (from the joined dimension table) that the operator may further deselect at job-trigger time.
 *
 * <p><b>Dimensions are projected with an {@code id_} prefix</b> (like time dims): a carry-through column
 * {@code city} resolves to {@code id_city} in the SELECT, and the discovered time dimension to
 * {@code id_halfyear}. {@link #partitionByDimensions} names the dimension {@code id_} columns the result
 * table is <b>partitioned by</b> — it may include the time-dimension column ({@code id_halfyear}, which may
 * be a text type).
 *
 * @param identifier            result-table naming token (also the conceptual name of the aggregation)
 * @param carryThroughColumns   dimension-table columns this aggregation groups by (projected as id_&lt;col&gt;)
 * @param resultColumnNames     per-source-column output-name overrides (column → alias)
 * @param partitionByDimensions dimension id_ columns to PARTITION the result table by (e.g. id_city,
 *                              id_halfyear); empty ⇒ unpartitioned
 * @param extraCarryThroughColumns per-EXTRA-table carry-through subsets:
 *                              extra table name → columns of that extra table this aggregation
 *                              groups by (projected id_&lt;col&gt; like base carry-throughs). An entry
 *                              whose extra table is not discovered in the executed schema is skipped.
 * @param timeDimensions        which time-dimension grains this aggregation runs against — a subset of
 *                              {@code TimeDimensionConfig.availableDimensionColumns}. Empty ⇒ every
 *                              discovered grain (the default). <b>This selects FACT TABLES, not GROUP BY
 *                              columns</b> (see {@link #runsAgainstGrain}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DimensionAggregation(
        String identifier,
        Set<String> carryThroughColumns,
        Map<String, String> resultColumnNames,
        Set<String> partitionByDimensions,
        Map<String, Set<String>> extraCarryThroughColumns,
        Set<String> timeDimensions,
        /** Explicit result-table name (identifier-validated at save); null/blank ⇒ derived
         *  {@code <fact>_<identifier>}. Grain-variant facts still append {@code _<grain>} so the
         *  result name always matches the grain it was built from. */
        String resultTable
) {
    public DimensionAggregation {
        // Order-preserving copies: these sets/maps drive SELECT projection order
        // and PARTITION BY order, so they must keep the CONFIG's (JSON array) order deterministically.
        // Map.copyOf/Set.copyOf scramble iteration order — with a positional INSERT on APPEND_ONLY a
        // re-run could write columns in a different order than the table was created with.
        carryThroughColumns = carryThroughColumns == null
                ? Set.of()
                : java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(carryThroughColumns));
        partitionByDimensions = partitionByDimensions == null
                ? Set.of()
                : java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(partitionByDimensions));
        timeDimensions = timeDimensions == null
                ? Set.of()
                : java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(timeDimensions));
        if (extraCarryThroughColumns == null) {
            extraCarryThroughColumns = Map.of();
        } else {
            java.util.LinkedHashMap<String, Set<String>> ordered = new java.util.LinkedHashMap<>();
            extraCarryThroughColumns.forEach((table, cols) -> ordered.put(table, cols == null
                    ? Set.of()
                    : java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(cols))));
            extraCarryThroughColumns = java.util.Collections.unmodifiableMap(ordered);
        }
    }

    /**
     * Whether this aggregation runs against the fact table of {@code grain} ({@code null} ⇒ the ungrained
     * BASE fact, which is always in scope).
     *
     * <p>Deselecting a grain removes its FACT TABLE from the run — it never merely drops {@code id_<grain>}
     * from the GROUP BY. The grain is encoded in the result name
     * ({@code tbl_<t>_<identifier>_<grain>}), so a projection-level deselection would roll the result up
     * ACROSS the grain while still naming the table after it: a table called {@code …_halfyear} holding one
     * row per identifier, summed over every half-year. Selecting fact tables keeps name ≡ grain by
     * construction.
     */
    public boolean runsAgainstGrain(String grain) {
        if (grain == null || grain.isBlank() || timeDimensions.isEmpty()) {
            return true;
        }
        return timeDimensions.stream().anyMatch(d -> d.equalsIgnoreCase(grain));
    }

    /** Back-compat constructor (the older shape: no explicit result-table name). */
    public DimensionAggregation(String identifier, Set<String> carryThroughColumns,
                                Map<String, String> resultColumnNames, Set<String> partitionByDimensions,
                                Map<String, Set<String>> extraCarryThroughColumns, Set<String> timeDimensions) {
        this(identifier, carryThroughColumns, resultColumnNames, partitionByDimensions,
                extraCarryThroughColumns, timeDimensions, null);
    }

    /** Back-compat constructor (no time-dimension scoping — runs against every discovered grain). */
    public DimensionAggregation(String identifier, Set<String> carryThroughColumns,
                                Map<String, String> resultColumnNames, Set<String> partitionByDimensions,
                                Map<String, Set<String>> extraCarryThroughColumns) {
        this(identifier, carryThroughColumns, resultColumnNames, partitionByDimensions,
                extraCarryThroughColumns, Set.of());
    }

    /** Back-compat constructor (no partitioning, no extra tables). */
    public DimensionAggregation(String identifier, Set<String> carryThroughColumns,
                                Map<String, String> resultColumnNames) {
        this(identifier, carryThroughColumns, resultColumnNames, java.util.Set.of(), Map.of());
    }

    /** Back-compat constructor (no extra tables — the older shape). */
    public DimensionAggregation(String identifier, Set<String> carryThroughColumns,
                                Map<String, String> resultColumnNames, Set<String> partitionByDimensions) {
        this(identifier, carryThroughColumns, resultColumnNames, partitionByDimensions, Map.of());
    }
}
