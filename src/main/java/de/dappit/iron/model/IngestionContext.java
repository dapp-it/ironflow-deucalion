// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.api.IngestionStartRequest;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Unified ingestion context representing shared state for both classic (JDBC)
 * and native (Arrow-Iceberg) ingestion paths.
 *
 * This record captures all inputs and resolved credentials needed for the full ingestion
 * pipeline, allowing both paths to share common phases (validation, credential resolution,
 * table discovery) and diverge cleanly at the transfer execution phase.
 */
public record IngestionContext(
        String jobId,
        String schema,
        String database,
        String sourceId,
        String targetId,
        String regex,
        List<TablePolicyOverride> tablePolicies,
        String whereClause,
        ExecutionPolicy executionPolicy,
        JdbcEndpoint sourceEndpoint,           // Resolved from Vault; nullable when source is an Iceberg-only id (no JDBC entry)
        JdbcEndpoint targetEndpoint,           // Resolved from Vault; nullable when target is an Iceberg-only id (no JDBC entry)
        OffsetDateTime createdAt,
        String rerunOfJobId,                   // For filtered reruns
        Integer runAttempt,                    // Rerun attempt counter
        IngestionStartRequest.TargetOptions targetOptions   // The job's target options, as the start carried them
) {
    public record TablePolicyOverride(
            String schema,
            String table,
            String executionPolicy
    ) {
    }
}
