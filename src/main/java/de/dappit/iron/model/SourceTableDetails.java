// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.List;

public record SourceTableDetails(
        String sourceId,
        String database,
        String schema,
        String table,
        List<SourceColumn> columns,
        List<String> primaryKey,
        List<SourceForeignKey> foreignKeys) {
}