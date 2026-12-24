// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Global column-name patterns used to detect aggregable tables.
 *
 * <p>A table is considered aggregable when (a) ≥1 of its source columns matches a name
 * in {@link #timeColumnNames()} (case-insensitive) AND (b) ≥1 column matches a name in
 * {@link #measureColumnNames()}. The {@link #carryThroughExcludeColumnNames()} set is
 * subtracted from auto-derived carry-through columns at aggregation time.
 *
 * <p>This config is global — it applies to every source table — but each per-table
 * entry in {@link AppSettings#tableTimeAggConfig()} can override the detected time
 * column and/or measure columns for that one table.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TimeAggColumnDetection(
        Set<String> timeColumnNames,
        Set<String> measureColumnNames,
        Set<String> carryThroughExcludeColumnNames) {

    public TimeAggColumnDetection {
        timeColumnNames = timeColumnNames == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(timeColumnNames));
        measureColumnNames = measureColumnNames == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(measureColumnNames));
        carryThroughExcludeColumnNames = carryThroughExcludeColumnNames == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(carryThroughExcludeColumnNames));
    }

    /**
     * Sensible out-of-the-box detection: common timestamp / measure column names
     * plus the bundled NYC-taxi sample columns, so the time-aggregation feature is
     * demoable on a fresh stack without hand-seeding settings (the `sales.nyc_taxi_trips`
     * sample — `tpep_pickup_datetime` + `fare_amount` — is aggregable by default). Applies
     * to freshly-bootstrapped AppSettings rows; existing rows keep their stored value.
     */
    public static TimeAggColumnDetection defaults() {
        return new TimeAggColumnDetection(
                new LinkedHashSet<>(java.util.List.of(
                        "tpep_pickup_datetime", "time", "timestamp", "datetime",
                        "created_at", "event_time", "date")),
                new LinkedHashSet<>(java.util.List.of(
                        "fare_amount", "quantity", "amount", "total_amount", "count")),
                Set.of());
    }
}
