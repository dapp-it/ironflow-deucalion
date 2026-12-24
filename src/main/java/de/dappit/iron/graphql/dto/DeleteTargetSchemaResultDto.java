// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.graphql.dto;

import java.util.Collections;
import java.util.List;

/**
 * Result of a {@code deleteTargetSchema} call. {@code droppedTables} are the table
 * names successfully removed (or scheduled in dryRun=true). {@code skippedTables}
 * carries per-table failure reasons when an individual drop fails but the overall
 * call should still return what succeeded.
 */
public record DeleteTargetSchemaResultDto(
        String targetId,
        String schema,
        boolean dryRun,
        boolean namespaceDropped,
        List<String> droppedTables,
        List<SkippedTableDto> skippedTables) {

    public DeleteTargetSchemaResultDto {
        droppedTables = droppedTables == null ? List.of() : Collections.unmodifiableList(droppedTables);
        skippedTables = skippedTables == null ? List.of() : Collections.unmodifiableList(skippedTables);
    }

    public record SkippedTableDto(String name, String reason) {}
}
