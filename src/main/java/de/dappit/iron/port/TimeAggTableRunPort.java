// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.JobKind;

public interface TimeAggTableRunPort {
    String create(String jobId, String databaseName, String sourceId, String targetId,
                  String schemaName, String tableName, String rerunOfTableRunId, int runAttempt,
                  ExecutionPolicy executionPolicy, JobKind jobKind, String sourceTableName);
    void updateTableName(String tableRunId, String tableName);
    void markRunning(String tableRunId, String message);
    void markSucceeded(String tableRunId, String message,
                       long copiedRows, long writeArtifactCount, boolean writeEvidenceVerified);
    void markFailed(String tableRunId, String message,
                    long copiedRows, long writeArtifactCount, boolean writeEvidenceVerified);
}
