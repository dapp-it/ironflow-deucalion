// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

import de.dappit.iron.model.TableStatusSummaryRow;

/** The GraphQL {@code TableStatusSummary}: one schema's status counts into one target. */
public record TableStatusSummaryDto(
        String schemaName,
        String targetId,
        int tables,
        int ingestions,
        int succeeded,
        int failed,
        int running,
        int aggregations,
        int aggregationsSucceeded,
        int aggregationsFailed,
        int aggregationsRunning,
        String latestJobId,
        String lastAggregationJobId,
        String lastAggregationStatus,
        String lastAggregationFinishedAt) {

    public static TableStatusSummaryDto of(TableStatusSummaryRow row) {
        return new TableStatusSummaryDto(
                row.schemaName(), row.targetId(),
                Math.toIntExact(row.tables()), Math.toIntExact(row.ingestions()),
                Math.toIntExact(row.succeeded()), Math.toIntExact(row.failed()), Math.toIntExact(row.running()),
                Math.toIntExact(row.aggregations()), Math.toIntExact(row.aggregationsSucceeded()),
                Math.toIntExact(row.aggregationsFailed()), Math.toIntExact(row.aggregationsRunning()),
                row.latestJobId(), row.lastAggregationJobId(), row.lastAggregationStatus(),
                row.lastAggregationFinishedAt() == null ? null : row.lastAggregationFinishedAt().toString());
    }
}
