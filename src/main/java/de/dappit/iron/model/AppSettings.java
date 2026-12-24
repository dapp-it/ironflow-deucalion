// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Runtime-mutable application settings, persisted as a single-row JSONB document in
 * {@code jobs.app_settings}.
 *
 * <p>The time-aggregation model is split into:
 * <ul>
 *   <li>{@link #timeAggColumnDetection()} — global column-name patterns used to
 *       discover aggregable tables (time / measure / carry-through-exclude name lists).</li>
 *   <li>{@link #timeConvertConfig()} — global location of the {@code time_convert}
 *       helper table. Optional.</li>
 *   <li>{@link #timeDimensionConfig()} — global location of the {@code time_dimension}
 *       helper table. Required for aggregation to succeed.</li>
 *   <li>{@link #tableTimeAggConfig()} — slim per-table override map keyed by bare
 *       table name; each entry may pin a time column, measure columns, or carry-through
 *       columns for that single table.</li>
 *   <li>{@link #autoAggregateOnFreshTransfer()} — when {@code true} (default), every
 *       transfer of an aggregable table to a freshly-created target also schedules a
 *       time-aggregation run using the global default dimension columns.</li>
 * </ul>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AppSettings(
        int maxActiveJobs,
        String executionPolicyDefault,
        boolean executionPolicyAllowPerTableOverride,
        int regexMaxLength,
        long snapshotTimeoutSeconds,
        int nativeConcurrency,
        int nativeBatchSize,
        boolean nativeMysqlTargetEnabled,
        int r2dbcTargetBatchSize,
        int r2dbcTransferTimeoutSeconds,
        int r2dbcRetryAttempts,
        boolean icebergEnabled,
        boolean icebergAutoFallbackToStarrocks,
        String icebergFallbackTargetId,
        String starrocksCatalogName,
        boolean starrocksVendedCredentialsEnabled,
        boolean catalogFallbackEnabled,
        boolean statusSyncEnabled,
        int statusSyncMinNewObjects,
        int statusSyncTimeoutSeconds,
        int statusSyncPollIntervalMillis,
        String monitoringPrometheusUrl,
        String monitoringLokiUrl,
        String monitoringTempoUrl,
        String monitoringGrafanaUrl,
        Set<String> excludeTables,
        Map<String, Set<String>> partitionByColumns,
        Map<String, Map<String, MeasureAggColumn>> aggregateColumns,
        Map<String, TableTimeAggConfig> tableTimeAggConfig,
        TimeAggColumnDetection timeAggColumnDetection,
        TimeConvertConfig timeConvertConfig,
        TimeDimensionConfig timeDimensionConfig,
        boolean autoAggregateOnFreshTransfer,
        boolean partitioningEnabled,
        int dropTableParallelism,
        boolean dropS3PurgeEnabled,
        int dropDeleteRetries,
        int maxTableConcurrency,
        int tableParallelismPerJob,
        int maxTablesPerSource,
        long smallTableRowThreshold,
        long largeTableRowThreshold,
        List<DimensionAggConfig> dimensionAggConfigs,
        List<CustomQueryConfig> customQueryConfigs,
        long nativeTransferTimeoutSeconds,
        List<CustomQueryTemplate> customQueryTemplates,
        // The knobs of the service that lists a datasource's schemas. serviceUrl
        // null/blank = env-driven (unchanged wiring); the lease pair is applied fail-soft at service boot.
        // Both ints ride mergeZeroSchedulerFields: an old JSONB row reads them as 0, which must become the yaml default, never a 0-second lease.
        String discoveryServiceUrl,
        int discoveryLeaseRenewalSeconds,
        int discoveryLeaseExpirationSeconds,
        // The sink's live backpressure knob. 0 = OFF, which is
        // why it is NOT in mergeZeroSchedulerFields: unlike a scheduler field, 0 is a legal, meaningful
        // value here (backpressure disabled), so rewriting it to a default would turn an operator's
        // deliberate "off" back on at every restart. (Its sibling sinkMaxBatchRows, a cap no
        // consumer could honour, was retired; a stored row that still carries it loads, the key ignored.)
        long sinkPauseAboveCommitMillis) {

    /**
     * Default native-transfer block timeout (seconds) — 3h. The native Iceberg transfer
     * (extract → Parquet → S3 → Polaris commit, plus any queue-wait behind the bounded native
     * scheduler) is unbounded in duration for a large table, so it must NOT reuse the per-statement
     * {@link #snapshotTimeoutSeconds}. Generous but finite so a genuinely hung run cannot pin a
     * dispatch listener thread forever. Live-adjustable in Settings; a value {@code <= 0} means
     * "block until the transfer completes" (no wall-clock bound) — reachable only outside the UI
     * (env / direct DB), since {@link de.dappit.iron.model.AppSettings} validation requires {@code >= 1}.
     */
    public static final long DEFAULT_NATIVE_TRANSFER_TIMEOUT_SECONDS = 10_800L;

    /**
     * The discovery lease defaults, as CONSTANTS because three planes must agree on them: this
     * record's {@link #defaults()}, the yaml-backed {@code @Value} defaults in AppSettingsService, and
     * the fallback of whoever reads a row that predates the fields (which reads them as 0).
     * Three restated literals is how one of them eventually becomes a 0-second lease.
     */
    public static final int DEFAULT_DISCOVERY_LEASE_RENEWAL_SECONDS = 30;
    public static final int DEFAULT_DISCOVERY_LEASE_EXPIRATION_SECONDS = 90;

    public AppSettings {
        dimensionAggConfigs = dimensionAggConfigs == null
                ? List.of()
                : List.copyOf(dimensionAggConfigs);
        customQueryConfigs = customQueryConfigs == null
                ? List.of()
                : List.copyOf(customQueryConfigs);
        customQueryTemplates = customQueryTemplates == null
                ? List.of()
                : List.copyOf(customQueryTemplates);
            // partitioningEnabled: default false if null (for future-proofing)
        excludeTables = excludeTables == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(excludeTables));
        partitionByColumns = partitionByColumns == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(deepCopyTableCols(partitionByColumns));
        aggregateColumns = aggregateColumns == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(deepCopyAggregates(aggregateColumns));
        tableTimeAggConfig = tableTimeAggConfig == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new TreeMap<>(tableTimeAggConfig));
        timeAggColumnDetection = timeAggColumnDetection == null
                ? TimeAggColumnDetection.defaults()
                : timeAggColumnDetection;
        // timeConvertConfig + timeDimensionConfig are intentionally allowed to be null
        // (= disabled). Validation lives in AppSettingsService.
    }

    public static AppSettings defaults() {
        return new AppSettings(
                25,
                "TRUNCATE_THEN_INSERT",
                true,
                120,
                120L,
                4,
                10_000,
                false,
                5_000,
                1_800,
                2,
                false,
                true,
                "target-starrocks",
                "polaris_iceberg",
                false,
                true,
                true,
                0,
                180,
                2_000,
                "http://localhost:9090/graph",
                "http://localhost:3100/loki/api/v1/query_range",
                "http://localhost:3200",
                "http://localhost:3000",
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                TimeAggColumnDetection.defaults(),
                null,
                null,
                true,
                false,
                4,
                true,
                3,
                16,
                4,
                8,
                100_000L,
                1_000_000L,
                // The discovery defaults belong HERE, not only in the yaml: defaults() is what a
                // fresh install and every test start from, and a 0/0 lease pair would be refused by the
                // applier, making the governed knobs inert on exactly the path that has no operator yet.
                List.of(),
                List.of(),
                DEFAULT_NATIVE_TRANSFER_TIMEOUT_SECONDS,
                List.of(),
                null,
                DEFAULT_DISCOVERY_LEASE_RENEWAL_SECONDS,
                DEFAULT_DISCOVERY_LEASE_EXPIRATION_SECONDS,
                // Backpressure OFF by default: it is a lever for a degraded target, not a behaviour every
                // deployment should acquire silently on upgrade.
                0L);
    }

    private static Map<String, Set<String>> deepCopyTableCols(Map<String, Set<String>> src) {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        src.forEach((k, v) -> out.put(k, v == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(v))));
        return out;
    }

    private static Map<String, Map<String, MeasureAggColumn>> deepCopyAggregates(
            Map<String, Map<String, MeasureAggColumn>> src) {
        Map<String, Map<String, MeasureAggColumn>> out = new LinkedHashMap<>();
        src.forEach((table, cols) -> {
            if (cols == null) {
                out.put(table, Map.of());
            } else {
                Map<String, MeasureAggColumn> inner = new LinkedHashMap<>();
                cols.forEach((col, entry) -> inner.put(
                        col,
                        entry == null
                                ? MeasureAggColumn.ofDimensions(Set.of())
                                : new MeasureAggColumn(entry.dimensions(), entry.aggType())));
                out.put(table, Collections.unmodifiableMap(inner));
            }
        });
        return out;
    }
}
