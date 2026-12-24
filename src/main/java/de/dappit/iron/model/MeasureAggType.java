// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Locale;
import java.util.Optional;

/**
 * Aggregator function applied to a measure column during time aggregation.
 *
 * <p>Resolution at job time:
 * <ol>
 *   <li>Explicit user override from {@code AppSettings.aggregateColumns[table][col].aggType}.</li>
 *   <li>Auto-default by source column data type (numeric → SUM, array → ARRAY_UNIQUE_AGG
 *       on StarRocks+Iceberg else ARRAY_AGG, text/other → COUNT).</li>
 * </ol>
 *
 * <p>{@link #ARRAY_UNIQUE_AGG} is a StarRocks-specific dialect function and is only valid
 * when the target is a StarRocks datasource with an Iceberg external catalog. On other
 * targets it is silently degraded to {@link #ARRAY_AGG} with a WARN log.
 */
public enum MeasureAggType {
    SUM,
    COUNT,
    AVG,
    MIN,
    MAX,
    ARRAY_AGG,
    ARRAY_AGG_DISTINCT,
    ARRAY_UNIQUE_AGG,
    /** {@code COUNT(*)} — needs no source column (a rule may declare none). */
    COUNT_STAR,
    /** {@code COUNT(DISTINCT <inner>)} over the rule's column(s) (concat-then-distinct for many). */
    COUNT_DISTINCT;

    /**
     * Parses a case-insensitive string for a NEW write. Null/blank is an explicit "auto" and returns
     * {@link Optional#empty()}; an unrecognised value is REFUSED — it used to read as "auto" too, so a mistyped
     * {@code SUMM} aggregated the column with the type default and reported success.
     *
     * @throws IllegalArgumentException when {@code raw} is non-blank and not a known aggregator
     */
    public static Optional<MeasureAggType> require(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(MeasureAggType.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(OneLine.of("Unknown aggType '" + raw.trim() + "' (one of "
                    + java.util.Arrays.toString(values()) + ", or omit it for the type default)"));
        }
    }
}
