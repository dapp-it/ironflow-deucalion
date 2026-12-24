// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

/**
 * Vault-backed configuration for an Iceberg catalog, stored under
 * {@code catalogs/{catalogId}}. An Iceberg datasource
 * ({@code datasources/{id}}) carries only {@code databaseType=ICEBERG} and a
 * {@code catalogId} pointer; the catalog connection details (Polaris REST URI,
 * auth, warehouse) live here, decoupled from any single datasource so many
 * targets can share one catalog.
 *
 * <p>{@link #s3Id} points at the {@code s3_storage/{s3Id}} secret that holds the
 * object-store credentials this catalog's {@code FileIO} uses. The catalog and
 * its storage are the only sources of this configuration — it is never read
 * from {@code @Value} defaults, Spring properties, or the environment.
 */
public record CatalogConfig(
        String catalogType,
        String catalogUri,
        String catalogName,
        String warehousePath,
        // Polaris auth (direct client-secret /token exchange)
        String polarisAuthMode,
        String polarisTokenUri,
        String polarisRealm,
        String polarisRealmHeaderName,
        String polarisClientId,
        String polarisClientSecret,
        String polarisScope,
        // Keycloak-federated OIDC auth (POLARIS_AUTH_MODE=oidc)
        String oidcTokenUri,
        String oidcClientId,
        String oidcClientSecret,
        String oidcScope,
        // Object-store pointer → s3_storage/{s3Id}
        String s3Id,
        /**
         * WHERE this catalog's metadata lives. Declarative only at this step
         * (the fail-closed tenant→region guard is {@link RegionResidencyGuard}). {@code null} means UNPINNED, which is every
         * catalog written before this field existed, so behaviour stays byte-identical.
         */
        String region,
        /**
         * The DECLARED trust of this catalog hop: its REST endpoint and its OAuth token endpoint (keys
         * trust / trustStore / trustStorePassword / trustStoreType on the record). Absent = the mesh trust, the JVM's own,
         * which is closed to a peer outside the mesh.
         */
        HopTrust trust) {

    /** The trust is never null: a record that declares none is on the mesh trust. */
    public CatalogConfig {
        trust = trust == null ? HopTrust.MESH : trust;
    }

    /** The older shape — no declared trust (the mesh trust). */
    public CatalogConfig(String catalogType, String catalogUri, String catalogName, String warehousePath,
            String polarisAuthMode, String polarisTokenUri, String polarisRealm, String polarisRealmHeaderName,
            String polarisClientId, String polarisClientSecret, String polarisScope, String oidcTokenUri,
            String oidcClientId, String oidcClientSecret, String oidcScope, String s3Id, String region) {
        this(catalogType, catalogUri, catalogName, warehousePath, polarisAuthMode, polarisTokenUri,
                polarisRealm, polarisRealmHeaderName, polarisClientId, polarisClientSecret, polarisScope,
                oidcTokenUri, oidcClientId, oidcClientSecret, oidcScope, s3Id, region, null);
    }

    /** The older shape — region UNPINNED. Keeps existing call sites compiling and behaving identically. */
    public CatalogConfig(String catalogType, String catalogUri, String catalogName, String warehousePath,
            String polarisAuthMode, String polarisTokenUri, String polarisRealm, String polarisRealmHeaderName,
            String polarisClientId, String polarisClientSecret, String polarisScope, String oidcTokenUri,
            String oidcClientId, String oidcClientSecret, String oidcScope, String s3Id) {
        this(catalogType, catalogUri, catalogName, warehousePath, polarisAuthMode, polarisTokenUri,
                polarisRealm, polarisRealmHeaderName, polarisClientId, polarisClientSecret, polarisScope,
                oidcTokenUri, oidcClientId, oidcClientSecret, oidcScope, s3Id, null, null);
    }

    /** The declared region, or {@code unpinned} when this catalog does not name one — never null. */
    public String regionOrUnpinned() {
        return region == null || region.isBlank() ? DatasourceRegistryEntry.UNPINNED : region;
    }

    @Override
    public String toString() {
        return SecretComponents.redacted(this);
    }
}
