// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.api.IngestionStartRequest.TablePolicyOverride;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.IngestionJob;
import de.dappit.iron.model.IngestionTableRun;
import de.dappit.iron.model.JobStatus;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * What "rerun only what did not finish" starts, decided once, here: the job's own launch again (its
 * source, target, filter and policy), told to leave out what the job already settled. No table is named here: a table that
 * never started has no record to take its name from, and the ingestion side drops the settled ones after it has discovered
 * the tables ({@link SettledInParent}). What is decided here is whether such a rerun can be started, and which tables keep
 * a policy of their own.
 */
public final class UnfinishedRerunPlan {

    /** How many of a job's recorded table runs succeeded, and how many wait for a person's approval. */
    public record Settled(long succeeded, long awaitingApproval) {}

    private UnfinishedRerunPlan() {}

    /**
     * A success counts only for the copy it was: the same source, database and target, under the same policy. A rerun that
     * leaves tables out can therefore not change any of them; left alone it would leave out tables the new target never got.
     *
     * @throws RequestRefusedException naming what the request changes
     */
    public static void requireSameCopy(IngestionJob job, String sourceId, String targetId, String database, ExecutionPolicy policy) {
        String changed = !Objects.equals(job.sourceId(), sourceId) ? "source"
                : !Objects.equals(job.targetId(), targetId) ? "target"
                : !orEmpty(job.databaseName()).equals(orEmpty(database)) ? "database"
                : job.executionPolicy() != policy ? "execution policy" : null;
        if (changed != null) {
            throw new RequestRefusedException("This rerun of job " + job.jobId() + " leaves out the tables that already succeeded,"
                    + " so it cannot change the " + changed + ": they succeeded only for the one the job ran with. Rerun the whole"
                    + " job from its first launch, or name the tables. Nothing was started.");
        }
    }

    /**
     * The per-table policies the rerun carries: the ones the job was launched with, corrected by its run records (a job
     * launched before its overrides were stored has them only there), without the tables that are settled.
     *
     * @param job              the job being rerun
     * @param settled          the count of its settled runs
     * @param launched         the overrides stored with the job, {@code schema.table} to policy name
     * @param underOtherPolicy its run records whose policy is not the job's own
     * @throws RequestRefusedException when the job has not ended, when its records do not cover the successes it counted, or
     *                                 when nothing is left to rerun
     */
    public static List<TablePolicyOverride> overrides(IngestionJob job, Settled settled, Map<String, String> launched,
            List<IngestionTableRun> underOtherPolicy) {
        if (SettledInParent.stillRuns(job.status())) {
            throw new RequestRefusedException("Job " + job.jobId() + " is " + job.status() + ": what it did not finish is known only"
                    + " when it has ended. Wait for it or stop it, then rerun. Nothing was started.");
        }
        if (settled.succeeded() < job.succeededTables()) {
            throw SettledInParent.recordsMissing(job.jobId(), job.succeededTables(), settled.succeeded());
        }
        if (job.status() == JobStatus.SUCCEEDED
                || job.totalTables() > 0 && settled.succeeded() + settled.awaitingApproval() >= job.totalTables()) {
            throw new RequestRefusedException("Job " + job.jobId() + " has nothing to rerun: every table succeeded"
                    + " (or awaits an approval decision). Rerun the whole job to run them again.");
        }
        Map<String, String> kept = new TreeMap<>(launched);
        for (IngestionTableRun run : underOtherPolicy) {
            String table = run.schemaName() + "." + run.tableName();
            if (run.status() == JobStatus.SUCCEEDED || run.status() == JobStatus.AWAITING_APPROVAL) {
                kept.remove(table);
            } else {
                kept.put(table, run.executionPolicy().name());
            }
        }
        return TablePolicyOverrides.toOverrides(kept);
    }

    static String orEmpty(String database) {
        return database == null || database.isBlank() ? "" : database;
    }
}
