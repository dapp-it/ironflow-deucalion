// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

/**
 * Latest ingestion status for a single (schema, table) within a (sourceId, targetId)
 * combination. The {@code status}/{@code jobId}/{@code copiedRows}/{@code message}/
 * {@code startedAt}/{@code finishedAt} fields reflect the most recent
 * {@code job_kind = 'INGESTION'} row by {@code created_at}. The {@code lastAggregation*}
 * fields reflect the most recent {@code job_kind = 'AGGREGATION'} row, and are
 * {@code null} when no aggregation job has ever run for this table.
 */
public record TableStatusRow(
        String schemaName,
        String tableName,
        String status,
        String jobId,
        Long copiedRows,
        String message,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String lastAggregationStatus,
        String lastAggregationJobId,
        OffsetDateTime lastAggregationFinishedAt) {}
