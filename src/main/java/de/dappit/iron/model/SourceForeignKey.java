// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.List;

public record SourceForeignKey(
        String referencedSchema,
        String referencedTable,
        List<String> sourceColumns,
        List<String> referencedColumns) {
}