// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.time.OffsetDateTime;

/**
 * Persisted registry entry binding a datasource id to its declared kind
 * (source/target) and storage type (jdbc dialect or iceberg).
 *
 * <p>Stored in the app-db {@code jobs.datasource_registry} table and used as
 * the single source of truth for routing decisions (engine selection,
 * Vault path resolution). Secrets themselves remain exclusively in Vault.</p>
 */
public record DatasourceRegistryRow(
        String id,
        DatasourceKind kind,
        TargetType type,
        String vaultPath,
        OffsetDateTime updatedAt) {
}
