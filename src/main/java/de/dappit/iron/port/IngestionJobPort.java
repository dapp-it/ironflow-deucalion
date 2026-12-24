// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.api.FilteredRerunRequest;
import de.dappit.iron.api.IngestionStartRequest;
import de.dappit.iron.model.IngestionContext;
import de.dappit.iron.model.IngestionJob;
import de.dappit.iron.model.IngestionTableRun;
import de.dappit.iron.model.IcebergTargetConfig;
import de.dappit.iron.model.SourceTableDetails;
import de.dappit.iron.model.StatusPage;
import de.dappit.iron.model.TableStatusRow;
import de.dappit.iron.model.TableStatusSummaryRow;
import de.dappit.iron.model.TableTargetStatusRow;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import reactor.core.publisher.Mono;

/**
 * Port for job orchestration operations. The monolith implements it with its IngestionJobService.
 */
public interface IngestionJobPort {

    Mono<String> enqueueJobWithContext(IngestionContext context);

    Mono<String> enqueueJob(String schema, IngestionStartRequest request);

    /**
     * Scheduled ingestion: enqueue a job to run at {@code runAt}. A null/past {@code runAt} runs immediately. The default
     * refuses it: the monolith has no broker that delivers a message later.
     */
    default Mono<String> scheduleJob(String schema, IngestionStartRequest request, java.time.Instant runAt) {
        return Mono.error(new UnsupportedOperationException(
                "Scheduled ingestion requires the enterprise edition (Pulsar delayed delivery)"));
    }

    /**
     * Scheduled ingestion, optionally RECURRING: a positive {@code recurEverySeconds} makes this run the
     * head of a chain, each successful completion scheduling the next occurrence.
     *
     * <p>The default REFUSES a recurrence rather than quietly dropping it. An implementation that ignored
     * the parameter would answer 202 to "run this every hour" and then run it exactly once — the operator
     * has no way to tell those apart until the second run does not happen, which is a whole period later
     * and, for a daily schedule, a day of missing data.
     */
    default Mono<String> scheduleJob(String schema, IngestionStartRequest request, java.time.Instant runAt,
            long recurEverySeconds) {
        if (recurEverySeconds > 0) {
            return Mono.error(new UnsupportedOperationException(
                    "Recurring ingestion requires the enterprise edition (the chain is driven by the Pulsar "
                            + "job-progress subscription)"));
        }
        return scheduleJob(schema, request, runAt);
    }

    /**
     * Downstream orchestration: enqueue a job whose dispatch is WITHHELD until
     * {@code afterJobId} succeeds. The upstream's failure or cancellation fails the held job — a trigger
     * that can never fire must not leave a job QUEUED forever.
     *
     * <p>The default REFUSES, for the same reason the recurrence default does: an implementation that
     * dropped the dependency would answer 202 to "run this after job X" and then run it immediately —
     * against the very half-written target the caller was sequencing around.
     */
    default Mono<String> scheduleJobAfter(String schema, IngestionStartRequest request, String afterJobId) {
        return Mono.error(new UnsupportedOperationException(
                "Downstream ingestion (afterJobId) requires the enterprise edition (the release is driven "
                        + "by the Pulsar job-progress subscription)"));
    }

    Mono<List<String>> enqueueJobs(List<String> schemas, IngestionStartRequest request);

    Mono<Optional<IngestionJob>> findJob(String jobId);

    Mono<Map<String, Object>> listJobs(
            String status,
            String sourceId,
            String targetId,
            String databaseName,
            String schemaName,
            String tableName,
            String jobKind,
            String createdFrom,
            String createdTo,
            String jobIdSearch,
            int page,
            int size,
            String sortBy,
            String sortDir);

    /**
     * The latest status of each table of ONE schema, one bounded {@link StatusPage} of it: the list is as long
     * as the source has tables, so it is never read whole. A blank {@code schema} is refused, not answered with every schema.
     * {@code tables} narrows it to the named tables (the names a tree shows; see {@link StatusPage#names}); null narrows nothing.
     */
    Mono<List<TableStatusRow>> findTableStatuses(
            String sourceId, String targetId, String schema, List<String> tables, StatusPage page);

    /** The twin across targets: the latest status of each (table, target) of ONE schema, one bounded page; {@code database} and {@code tables} narrow it further. */
    Mono<List<TableTargetStatusRow>> findTableTargetStatuses(
            String sourceId, String database, String schema, List<String> tables, StatusPage page);

    /**
     * The status counts of each schema of a source into ONE target, one row per schema, one bounded page of schemas:
     * what a schema's badge and panel show, without its per-table rows. {@code schemas} narrows it to the named schemas.
     */
    Mono<List<TableStatusSummaryRow>> findTableStatusSummaries(
            String sourceId, String targetId, List<String> schemas, StatusPage page);

    /** The twin across targets: one row per (schema, target) of the source; {@code database} and {@code schemas} narrow it. */
    Mono<List<TableStatusSummaryRow>> findTableTargetStatusSummaries(
            String sourceId, String database, List<String> schemas, StatusPage page);

    Mono<Map<String, Object>> listTableRunsByJob(String jobId, int page, int size, String sortBy, String sortDir);

    Mono<Optional<Map<String, Object>>> findEvidenceSummary(String jobId);

    Mono<Optional<IngestionTableRun>> findTableRun(String tableRunId);

    Mono<Map<String, Object>> listTableRuns(
            String status,
            String sourceId,
            String targetId,
            String database,
            String schema,
            String table,
            int page,
            int size);

    Mono<String> rerunJob(String jobId);

    Mono<String> rerunJobFiltered(String jobId, FilteredRerunRequest request);

    Mono<Boolean> cancelJob(String jobId);

    Mono<String> retryTableRun(String tableRunId);

    Mono<Map<String, Object>> approveTableRun(String tableRunId);

    Mono<Map<String, Object>> rejectTableRun(String tableRunId, String reason);

    Mono<Map<String, Object>> explorer(String sourceId, String schema, String tableRegex);

    /**
     * What a launch would run: the caller's {@code globalPolicy}, else the operator's {@code executionPolicyDefault}
     * (read from the settings, hence reactive), with each table's own policy or the job's. An implementation that
     * cannot tell the default errors rather than guess.
     */
    Mono<Map<String, Object>> policyPreview(String globalPolicy, List<IngestionStartRequest.TablePolicyOverride> tablePolicies);

    Mono<Map<String, Object>> monitoringSummary();

    Mono<List<Map<String, Object>>> listDatasources();

    Mono<Optional<Map<String, Object>>> findDatasource(String datasourceId);

    /**
     * @param region residency, as {@code DatasourceRegistryEntry.requestedRegion} resolves it: null =
     *               "said nothing" (an existing pin is KEPT — a password rotation must not unpin an entry),
     *               the literal {@code unpinned} = a deliberate clear, anything else = the declared region.
     */
    Mono<Map<String, Object>> upsertDatasource(
            String datasourceId,
            String databaseType,
            String url,
            String username,
            String password,
            String catalogId,
            String catalogType,
            String region);

    Mono<Boolean> deleteDatasource(String datasourceId);

    Mono<Map<String, Object>> listSourceDatabases(String sourceId);

    Mono<Map<String, Object>> listSourceSchemas(String sourceId, String database);

    Mono<Map<String, Object>> listSourceTables(String sourceId, String database, String schema, String regex);

    Mono<SourceTableDetails> getSourceTableDetails(String sourceId, String database, String schema, String table);

    Mono<List<Map<String, Object>>> listIcebergTargets();

    Mono<Optional<Map<String, Object>>> findIcebergTarget(String targetId);

    Mono<Map<String, Object>> upsertIcebergTarget(String targetId, IcebergTargetConfig config);

    Mono<Boolean> deleteIcebergTarget(String targetId);
}
