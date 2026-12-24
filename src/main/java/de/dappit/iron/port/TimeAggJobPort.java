// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.util.OneLine;

public interface TimeAggJobPort {
    void create(String jobId, String databaseName, String schemaName, String regexFilter,
                String sourceId, String targetId, String rerunOfJobId, int runAttempt,
                ExecutionPolicy executionPolicy, JobKind jobKind);

    /**
     * The job row, stamped with whose it is: {@code org} and {@code tenant} are the organisation and the tenant of the request
     * that enqueued it, each its default when the request named none. A job is written from the aggregation's own executor
     * thread, where the Reactor context does not exist, so both travel as parameters, and apart: the scope a secret is read
     * under joins them into one name, which no list of jobs asks for. A single-tenant store has nobody else to write for: it
     * takes the defaults and refuses any other, rather than land another's job under them.
     */
    default void create(String org, String tenant, String jobId, String databaseName, String schemaName, String regexFilter,
                        String sourceId, String targetId, String rerunOfJobId, int runAttempt,
                        ExecutionPolicy executionPolicy, JobKind jobKind) {
        if (!TenantContextPort.DEFAULT_TENANT.equals(tenant)) {
            throw new UnsupportedOperationException("this job store is single-tenant: it cannot write a job of tenant '"
                    + tenant + "'");
        }
        if (OrgContextPort.nullIfDefault(org) != null) {
            throw new UnsupportedOperationException(OneLine.of("this job store serves one organisation: it cannot write a job of '" + org + "'"));
        }
        create(jobId, databaseName, schemaName, regexFilter, sourceId, targetId, rerunOfJobId, runAttempt,
                executionPolicy, jobKind);
    }

    /**
     * The three writes below move a job that has NOT ended ({@link de.dappit.iron.model.JobStatus#NOT_ENDED_SQL}), and
     * the first one that ends it wins: a cancel is not overwritten by the end of the work it cancelled, and an ended job
     * is not opened again.
     *
     * @return rows updated: 1 = the job moved, 0 = it had already ended (or has no row), so the caller neither goes on
     *         with its work nor triggers what follows its end
     */
    int markRunning(String jobId, String message, String tableName);

    /** As {@link #markRunning}: 1 = this call ended the job, 0 = it had already ended. */
    int markSucceeded(String jobId, String message, boolean usedCatalogFallback,
                       int totalTables, int succeededTables, int evidenceVerifiedTables,
                       boolean writeEvidenceVerified);

    /** As {@link #markRunning}: 1 = this call ended the job, 0 = it had already ended. */
    int markFailed(String jobId, String message);

    /**
     * Whether the job has ended, by a cancel say, while its statement still runs: then nobody wants the statement's answer and it
     * is ended at the database. A store that cannot tell answers false: the statement runs on, under its time limit.
     */
    default boolean hasEnded(String jobId) {
        return false;
    }
}
