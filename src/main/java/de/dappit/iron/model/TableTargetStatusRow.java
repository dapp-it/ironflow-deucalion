// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

/**
 * Latest ingestion status for a single (schema, table, targetId) triple within a
 * {@code sourceId}. Unlike {@link TableStatusRow}, this carries the {@code targetId}
 * so the UI can render the full set of targets a table was transferred to, with the
 * job id and aggregation status per target.
 *
 * <p>The {@code status}/{@code jobId}/{@code copiedRows}/{@code message}/
 * {@code startedAt}/{@code finishedAt} fields reflect the most recent
 * {@code job_kind = 'INGESTION'} row by {@code created_at} for that target. The
 * {@code lastAggregation*} fields reflect the most recent {@code job_kind = 'AGGREGATION'}
 * row, and are {@code null} when no aggregation job has run for this table/target.
 */
public record TableTargetStatusRow(
        String schemaName,
        String tableName,
        String targetId,
        String status,
        String jobId,
        Long copiedRows,
        String message,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String lastAggregationStatus,
        String lastAggregationJobId,
        OffsetDateTime lastAggregationFinishedAt) {}
