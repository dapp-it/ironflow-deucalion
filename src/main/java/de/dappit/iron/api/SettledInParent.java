// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.JobStatus;
import de.dappit.iron.util.OneLine;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The tables a rerun leaves out because the job it finishes has already settled them: they succeeded there, or
 * wait there for a person's approval. Read and judged once, here, after the rerun discovered its tables.
 *
 * <p><b>A rerun of a rerun.</b> A job that itself left tables out (its {@code skip_succeeded_of_job_id} names an earlier
 * job) never ran them, so its own records do not show them as done. They count as settled too: the read follows that column
 * from job to job. It stops at the first job that ran its whole launch, whose records are complete, so what succeeded
 * before a "rerun all" does not count.
 *
 * <p><b>What counts is that the table was copied, not that it is unchanged.</b> A table whose definition or rows changed in
 * the source since then stays left out (a "rerun all" copies it again); one that is gone from the source is not discovered,
 * and its copy in the target stays as it is.
 *
 * <p><b>Fails closed.</b> A job that is not found, has not ended, belongs to another organisation, copied something else or
 * lacks records of its successes is refused by name. None of these ever reads as "nothing succeeded", which would run, and
 * so empty, every table again.
 */
public final class SettledInParent {

    /**
     * One row per settled table of the job {@code :parentId} and of the jobs it left tables to, and at least one row per job;
     * all in the tenant bound as {@code :__tenant}. One statement, whatever the number of tables; both joins are served by
     * indexes ({@code job_id}).
     */
    public static final String SQL = """
            WITH RECURSIVE chain AS (
                SELECT job_id, skip_succeeded_of_job_id
                FROM jobs.ingestion_jobs
                WHERE job_id = :parentId AND tenant_id = :__tenant
                UNION
                SELECT p.job_id, p.skip_succeeded_of_job_id
                FROM jobs.ingestion_jobs p JOIN chain c ON p.job_id = c.skip_succeeded_of_job_id
                WHERE p.tenant_id = :__tenant
            )
            SELECT j.job_id, j.skip_succeeded_of_job_id, j.job_kind, j.status, j.org_id, j.source_id, j.target_id,
                   j.database_name, j.schema_name, j.execution_policy, j.succeeded_tables,
                   r.table_name AS settled_table, r.status AS settled_status
            FROM chain c
            JOIN jobs.ingestion_jobs j ON j.job_id = c.job_id
            LEFT JOIN jobs.ingestion_table_runs r
                   ON r.job_id = j.job_id AND r.tenant_id = j.tenant_id
                  AND r.source_id = j.source_id AND r.target_id = j.target_id AND r.schema_name = j.schema_name
                  AND r.status IN ('SUCCEEDED', 'AWAITING_APPROVAL')
            """;

    /** What the rerun copies: a success counts only for the same copy. {@code orgId} and {@code database}: null or blank is none. */
    public record Copy(String orgId, String sourceId, String targetId, String database, String schema, ExecutionPolicy policy) {
        public Copy {
            orgId = UnfinishedRerunPlan.orEmpty(orgId);
            database = UnfinishedRerunPlan.orEmpty(database);
        }
    }

    /** One row of {@link #SQL}: a job and one of its settled tables, {@code table} null when it settled none. */
    public record Row(String jobId, String skipsSucceededOf, JobKind kind, JobStatus status, Copy copy, int succeededTables,
            String table, boolean succeeded) {

        /** Reads a row through the driver's {@code get(name, type)} (the domain has no driver): pass {@code row::get}. */
        public static Row read(Columns row) {
            Integer succeededTables = row.get("succeeded_tables", Integer.class);
            return new Row(row.get("job_id", String.class), row.get("skip_succeeded_of_job_id", String.class),
                    JobKind.fromPersisted(row.get("job_kind", String.class)), JobStatus.valueOf(row.get("status", String.class)),
                    new Copy(row.get("org_id", String.class), row.get("source_id", String.class),
                            row.get("target_id", String.class), row.get("database_name", String.class),
                            row.get("schema_name", String.class),
                            ExecutionPolicy.fromNullable(row.get("execution_policy", String.class))),
                    succeededTables == null ? 0 : succeededTables, row.get("settled_table", String.class),
                    JobStatus.SUCCEEDED.name().equals(row.get("settled_status", String.class)));
        }
    }

    @FunctionalInterface
    public interface Columns {
        <T> T get(String name, Class<T> type);
    }

    private SettledInParent() {}

    /**
     * The tables to leave out, judged from every row {@link #SQL} gave for {@code parentId}.
     *
     * @throws RequestRefusedException naming the job that cannot answer, and why
     */
    public static Set<String> tables(String parentId, Copy copy, List<Row> rows) {
        Map<String, Row> jobs = new LinkedHashMap<>();
        Map<String, Long> succeeded = new HashMap<>();
        Set<String> settled = new TreeSet<>();
        for (Row row : rows) {
            jobs.putIfAbsent(row.jobId(), row);
            if (row.table() != null) {
                settled.add(row.table());
                succeeded.merge(row.jobId(), row.succeeded() ? 1L : 0L, Long::sum);
            }
        }
        requireFound(jobs, parentId);
        for (Row job : jobs.values()) {
            if (job.skipsSucceededOf() != null) {
                requireFound(jobs, job.skipsSucceededOf());
            }
            if (!JobRerunRule.canRerun(job.kind())) {
                throw refused(job.jobId(), "is not an ingestion");
            }
            if (stillRuns(job.status())) {
                throw refused(job.jobId(), "is " + job.status() + " and has not ended");
            }
            if (!Objects.equals(job.copy(), copy)) {
                throw refused(job.jobId(), "is not the same copy (organisation, source, database, schema, target and execution"
                        + " policy must all be the same)");
            }
            long recorded = succeeded.getOrDefault(job.jobId(), 0L);
            if (recorded < job.succeededTables()) {
                throw recordsMissing(job.jobId(), job.succeededTables(), recorded);
            }
        }
        return settled;
    }

    /** {@code discovered} without the settled tables, in its order. */
    public static List<String> rest(Collection<String> discovered, Set<String> settled) {
        return discovered.stream().filter(table -> !settled.contains(table)).toList();
    }

    /** Why a rerun that found tables but none left to run is a failure and not "0 of 0 tables transferred". */
    public static String nothingLeft(String parentId, String schema, int discovered) {
        return "Nothing is left to run: each of the " + discovered + " table(s) found in schema '" + OneLine.of(schema) + "' already succeeded in"
                + " job " + OneLine.of(parentId) + " or an earlier run of it, or awaits an approval there. A table that did not finish may be"
                + " gone from the source. Rerun all runs every table again.";
    }

    /** What a finished rerun adds to its message, so that its count of tables explains itself. */
    public static String leftOut(String parentId, int count) {
        return "; " + count + " table(s) left out, settled in job " + parentId + " or an earlier run of it";
    }

    /** The refusal when the records could not be read at all: the cause stays attached, its text is not a person's to read. */
    public static IllegalStateException unreadable(String parentId, Throwable cause) {
        return new IllegalStateException("The table runs of job " + parentId + " could not be read, so what already succeeded there is"
                + " not known (" + cause.getClass().getSimpleName() + "). No table was run; run it again.", cause);
    }

    static boolean stillRuns(JobStatus status) {
        return status == JobStatus.QUEUED || status == JobStatus.RUNNING;
    }

    static RequestRefusedException recordsMissing(String jobId, long counted, long recorded) {
        return refused(jobId, "counted " + counted + " succeeded table(s) but has records of only " + recorded);
    }

    private static void requireFound(Map<String, Row> jobs, String jobId) {
        if (!jobs.containsKey(jobId)) {
            throw refused(jobId, "was not found");
        }
    }

    private static RequestRefusedException refused(String jobId, String why) {
        return new RequestRefusedException("Job " + jobId + " " + why + ", so what already succeeded there cannot be left out."
                + " No table was run. Rerun the whole job, or name the tables.");
    }
}
