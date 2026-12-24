// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Locale;

/**
 * Distinguishes a datasource registry entry by its operational role.
 *
 * <p>Used together with {@link TargetType} in the app-db {@code datasource_registry}
 * table to drive engine selection and Vault path resolution without relying on
 * try/catch dances against the secret backend.</p>
 */
public enum DatasourceKind {
    SOURCE,
    TARGET;

    public static DatasourceKind from(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("DatasourceKind value is required");
        }
        try {
            return DatasourceKind.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(OneLine.of("Unknown DatasourceKind: " + value));
        }
    }
}
