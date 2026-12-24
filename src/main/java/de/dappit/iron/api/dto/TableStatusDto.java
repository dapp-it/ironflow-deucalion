// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

public record TableStatusDto(
        String schemaName,
        String tableName,
        String status,
        String jobId,
        Double copiedRows,
        String message,
        String startedAt,
        String finishedAt,
        String lastAggregationStatus,
        String lastAggregationJobId,
        String lastAggregationFinishedAt) {}
