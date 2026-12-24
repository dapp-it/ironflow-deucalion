// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

public record SourceColumn(
        String name,
        String dataType,
        boolean nullable,
        int ordinalPosition,
        String defaultValue) {
}