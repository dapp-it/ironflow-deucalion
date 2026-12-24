// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

/**
 * The latest per-table statuses of ONE schema into ONE target, counted: what a tree's schema badge and the schema
 * panel show, grouped in SQL so a schema's counts need none of its per-table rows. The rows counted are the rows
 * {@code tableStatuses} would answer for the schema (the latest ingestion run and the latest aggregation run of each table).
 *
 * @param tables                    every table with an ingestion or an aggregation run (the schema's status rows)
 * @param ingestions                the tables with an ingestion run
 * @param succeeded                 tables whose latest ingestion SUCCEEDED
 * @param failed                    tables whose latest ingestion FAILED
 * @param running                   tables whose latest ingestion is RUNNING
 * @param aggregations              the tables with an aggregation run
 * @param latestJobId               the ingestion job of the run that finished last; null when no run has a job
 * @param lastAggregationJobId      the aggregation job of the aggregation run that finished last; null when none has a job
 * @param lastAggregationStatus     that run's status
 * @param lastAggregationFinishedAt that run's finish time
 */
public record TableStatusSummaryRow(
        String schemaName,
        String targetId,
        long tables,
        long ingestions,
        long succeeded,
        long failed,
        long running,
        long aggregations,
        long aggregationsSucceeded,
        long aggregationsFailed,
        long aggregationsRunning,
        String latestJobId,
        String lastAggregationJobId,
        String lastAggregationStatus,
        OffsetDateTime lastAggregationFinishedAt) {}
