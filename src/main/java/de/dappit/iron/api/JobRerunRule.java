// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.IngestionJob;
import de.dappit.iron.model.IngestionTableRun;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.port.IngestionJobPort;
import java.util.Optional;
import java.util.function.Supplier;
import reactor.core.publisher.Mono;

/**
 * Which jobs can be run again, decided once, here.
 *
 * <p>Ingestions, aggregations, custom queries, dashboard refreshes and deletions share one table, and a rerun starts an
 * INGESTION with the old row's source, target and policy. For any other kind that is another piece of work, and with the
 * default policy it empties the target first. So only a job recorded as an ingestion is run again. Every other kind is
 * refused by name, an unknown one included: no row but an ingestion's holds enough to launch its job a second time (the
 * definition of an aggregation and the text of a query are not stored with it).
 */
public final class JobRerunRule {

    private JobRerunRule() {
    }

    public static boolean canRerun(JobKind kind) {
        return kind == JobKind.INGESTION;
    }

    /** @throws RequestRefusedException naming the job and why its kind cannot be run again */
    public static void require(IngestionJob job) {
        if (!canRerun(job.jobKind())) {
            throw new RequestRefusedException("Job " + job.jobId() + " cannot be run again: " + why(job.jobKind())
                    + " Nothing was started.");
        }
    }

    /**
     * The job a table run belongs to must be one that can be run again: a retry starts an ingestion too. A run whose job
     * is not found is refused, because nothing says what it was.
     */
    public static void requireForRun(IngestionTableRun run, Optional<IngestionJob> job) {
        require(job.orElseThrow(() -> new RequestRefusedException("Table run " + run.tableRunId()
                + " cannot be retried: its job was not found, so what it did is not known. Nothing was started.")));
    }

    /** {@code rerun} when the job can be run again, else the refusal. An unknown job is left to {@code rerun}, which says so. */
    public static Mono<String> judged(IngestionJobPort jobs, String jobId, Supplier<Mono<String>> rerun) {
        return jobs.findJob(jobId).flatMap(job -> {
            job.ifPresent(JobRerunRule::require);
            return rerun.get();
        });
    }

    /** {@link #judged} for a table run: its retry, or the approval that retries it. */
    public static <T> Mono<T> judgedRun(IngestionJobPort jobs, String tableRunId, Supplier<Mono<T>> retry) {
        return jobs.findTableRun(tableRunId).flatMap(run -> run.isEmpty() ? retry.get()
                : jobs.findJob(run.get().jobId()).flatMap(job -> {
                    requireForRun(run.get(), job);
                    return retry.get();
                }));
    }

    private static String why(JobKind kind) {
        return switch (kind == null ? JobKind.UNKNOWN : kind) {
            case AGGREGATION, TIME_AGGREGATION, DIMENSION_AGGREGATION -> "it is an aggregation, and its definition is not "
                    + "stored with the job. Start the aggregation again where you started it.";
            case CUSTOM_QUERY -> "it is a custom query, and its text is not stored with the job. Start the query again "
                    + "where you started it.";
            case DASHBOARD_REFRESH -> "it is one refresh of a dashboard's schedule. Open the dashboard to see its data now, "
                    + "or schedule its refresh again.";
            case DELETE_SCHEMA, DELETE_TABLE -> "it is a deletion. If something is left to delete, start a new deletion.";
            case UNKNOWN -> "this version does not know what kind of job it is.";
            case INGESTION -> throw new IllegalStateException("an ingestion can be run again");
        };
    }
}
