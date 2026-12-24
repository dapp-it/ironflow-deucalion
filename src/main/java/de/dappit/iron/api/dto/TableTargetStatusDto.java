// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

public record TableTargetStatusDto(
        String schemaName,
        String tableName,
        String targetId,
        String status,
        String jobId,
        Double copiedRows,
        String message,
        String startedAt,
        String finishedAt,
        String lastAggregationStatus,
        String lastAggregationJobId,
        String lastAggregationFinishedAt) {}
