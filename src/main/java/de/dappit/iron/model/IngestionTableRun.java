// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

public record IngestionTableRun(
        String tableRunId,
        String jobId,
        String databaseName,
        String sourceId,
        String targetId,
        String schemaName,
        String tableName,
        String rerunOfTableRunId,
        int runAttempt,
        ExecutionPolicy executionPolicy,
        JobStatus status,
        String message,
        long copiedRows,
        long writeArtifactCount,
        boolean writeEvidenceVerified,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        // The SOURCE-side table this run read from, when it differs from tableName — aggregation
        // kinds write renamed result tables (fact_by_day) from a base table (fact). Null for plain
        // ingestion (source == target name) and for rows predating the column.
        String sourceTableName
) {

    /** Pre-rename-tracking shape (18 args) — kept so existing constructions stay source-compatible. */
    public IngestionTableRun(String tableRunId, String jobId, String databaseName, String sourceId,
            String targetId, String schemaName, String tableName, String rerunOfTableRunId, int runAttempt,
            ExecutionPolicy executionPolicy, JobStatus status, String message, long copiedRows,
            long writeArtifactCount, boolean writeEvidenceVerified, OffsetDateTime createdAt,
            OffsetDateTime startedAt, OffsetDateTime finishedAt) {
        this(tableRunId, jobId, databaseName, sourceId, targetId, schemaName, tableName, rerunOfTableRunId,
                runAttempt, executionPolicy, status, message, copiedRows, writeArtifactCount,
                writeEvidenceVerified, createdAt, startedAt, finishedAt, null);
    }

    /** The table the source-side read actually targeted (falls back to the written table's name). */
    public String effectiveSourceTable() {
        return sourceTableName != null && !sourceTableName.isBlank() ? sourceTableName : tableName;
    }
}