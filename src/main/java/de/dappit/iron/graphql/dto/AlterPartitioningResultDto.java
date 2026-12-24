// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.graphql.dto;

public record AlterPartitioningResultDto(
        String targetId,
        String schema,
        String table,
        boolean applied,
        String message) {

    public static AlterPartitioningResultDto ok(String targetId, String schema, String table) {
        return new AlterPartitioningResultDto(targetId, schema, table, true, null);
    }

    public static AlterPartitioningResultDto notApplied(String targetId, String schema, String table, String reason) {
        return new AlterPartitioningResultDto(targetId, schema, table, false, reason);
    }
}
