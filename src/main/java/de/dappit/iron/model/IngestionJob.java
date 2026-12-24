// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

public record IngestionJob(
        String jobId,
        String databaseName,
        String schemaName,
        String regexFilter,
        String sourceId,
        String targetId,
        String rerunOfJobId,
        int runAttempt,
        ExecutionPolicy executionPolicy,
        String tableName,
        JobStatus status,
        String message,
        boolean usedFallback,
        int totalTables,
        int succeededTables,
        int evidenceVerifiedTables,
        boolean writeEvidenceVerified,
        JobKind jobKind,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String initiatedBy
) {
    /**
     * Backward-compatible constructor (no {@code initiatedBy}). Keeps OSS and other call
     * sites that predate the audit-identity column compiling — {@code initiatedBy} defaults to null.
     */
    public IngestionJob(
            String jobId, String databaseName, String schemaName, String regexFilter,
            String sourceId, String targetId, String rerunOfJobId, int runAttempt,
            ExecutionPolicy executionPolicy, String tableName, JobStatus status, String message,
            boolean usedFallback, int totalTables, int succeededTables, int evidenceVerifiedTables,
            boolean writeEvidenceVerified, JobKind jobKind, OffsetDateTime createdAt,
            OffsetDateTime startedAt, OffsetDateTime finishedAt) {
        this(jobId, databaseName, schemaName, regexFilter, sourceId, targetId, rerunOfJobId,
                runAttempt, executionPolicy, tableName, status, message, usedFallback, totalTables,
                succeededTables, evidenceVerifiedTables, writeEvidenceVerified, jobKind, createdAt,
                startedAt, finishedAt, null);
    }
}

