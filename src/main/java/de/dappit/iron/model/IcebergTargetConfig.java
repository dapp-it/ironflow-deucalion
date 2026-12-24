// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

/**
 * Vault-backed configuration for an Iceberg target.
 * Detected by the presence of a {@code connector=iceberg} key in the Vault secret.
 * Any blank field will be filled with the application-level default before use.
 */
public record IcebergTargetConfig(
        // Catalog
        String catalogType,
        String catalogUri,
        String catalogName,
        String warehousePath,
        // S3 / MinIO
        String region,
        String accessKey,
        String secretKey,
        String endpoint,
        String pathStyleAccess,
        String s3CrtEnabled,
        // Polaris auth
        String polarisAuthMode,
        String polarisTokenUri,
        String polarisRealm,
        String polarisRealmHeaderName,
        String polarisClientId,
        String polarisClientSecret,
        String polarisScope,
        /**
         * Optional: path within Vault (relative to base-path) that holds a dedicated
         * credential secret for this target. When set, {@code clientId:clientSecret} are
         * read from that path instead of the default polaris secret.
         */
        String catalogCredentialVaultPath,
        // Sink behaviour
        String createTableIfNotExists,
        String partitionBy,
        String autoSchemaChange,
        /**
         * Optional storage provider for this target — selects the Iceberg {@code FileIO}
         * (S3/GCS/Azure) and, where applicable, the raw-blob adapter. Blank/absent → {@code S3}.
         * Resolved via {@link StorageProvider#resolveProvider(String)}.
         */
        String storageProvider
) {
    /** Sentinel key that marks a Vault secret as an Iceberg target. */
    public static final String CONNECTOR_KEY = "connector";
    public static final String CONNECTOR_VALUE = "iceberg";

    /**
     * Backward-compatible constructor without {@code storageProvider} (defaults to {@code null} → S3).
     * Keeps the existing 21-arg call sites working while the new field rolls out.
     */
    public IcebergTargetConfig(
            String catalogType, String catalogUri, String catalogName, String warehousePath,
            String region, String accessKey, String secretKey, String endpoint, String pathStyleAccess,
            String s3CrtEnabled, String polarisAuthMode, String polarisTokenUri, String polarisRealm,
            String polarisRealmHeaderName, String polarisClientId, String polarisClientSecret, String polarisScope,
            String catalogCredentialVaultPath,
            String createTableIfNotExists, String partitionBy, String autoSchemaChange) {
        this(catalogType, catalogUri, catalogName, warehousePath, region, accessKey, secretKey, endpoint,
                pathStyleAccess, s3CrtEnabled, polarisAuthMode, polarisTokenUri, polarisRealm, polarisRealmHeaderName,
                polarisClientId, polarisClientSecret, polarisScope, catalogCredentialVaultPath, createTableIfNotExists,
                partitionBy, autoSchemaChange, null);
    }

    @Override
    public String toString() {
        return SecretComponents.redacted(this);
    }
}
