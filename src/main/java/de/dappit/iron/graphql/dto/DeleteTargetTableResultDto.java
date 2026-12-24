// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.graphql.dto;

/**
 * Result of a {@code deleteTargetTable} call. {@code tableDropped} is true when the
 * table was removed (or would be removed in {@code dryRun=true}). {@code skippedReason}
 * is non-null only when the drop or S3 purge failed and the table remains.
 */
public record DeleteTargetTableResultDto(
        String targetId,
        String schema,
        String table,
        boolean dryRun,
        boolean tableDropped,
        String skippedReason) {
}
