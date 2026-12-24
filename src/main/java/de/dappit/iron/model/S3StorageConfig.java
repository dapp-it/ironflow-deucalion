// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

/**
 * Vault-backed object-store configuration, stored under
 * {@code s3_storage/{s3Id}}. Reached from a {@link CatalogConfig} via its
 * {@code s3Id} pointer, this holds the S3/MinIO endpoint and credentials the
 * Iceberg {@code FileIO} uses. It is the single source of this configuration —
 * never read from {@code @Value} defaults, Spring properties, or the
 * environment.
 *
 * <p>{@link #pathStyleAccess} is kept as a {@code String} (Vault stores
 * {@code "true"}/{@code "false"}) and parsed at the point of use. {@link
 * #storageProvider} selects the Iceberg {@code FileIO}
 * (S3/GCS/Azure via {@link StorageProvider}); blank/absent → {@code S3}. {@link #trust} is the hop's
 * declared TLS trust ({@link HopTrust}).
 */
public record S3StorageConfig(
        String endpoint,
        String region,
        String accessKey,
        String secretKey,
        String pathStyleAccess,
        String storageProvider,
        String s3CrtEnabled,
        // authMode=sts exchanges a Keycloak token at MinIO STS for temporary
        // credentials instead of the static accessKey/secretKey (which may then be absent).
        String authMode,
        String stsTokenUri,
        String stsClientId,
        String stsClientSecret,
        // Role-mapped provider (the dedicated ironflow-s3 MinIO OIDC provider uses ROLE_POLICY):
        // the provider-generated role ARN the AssumeRoleWithWebIdentity call must carry. Absent for
        // claim-mapped providers.
        String stsRoleArn,
        // WHERE the objects physically live, which is NOT `region` above: that one is the S3 client
        // SIGNING region, and for MinIO it is very often a meaningless "us-east-1" while the bucket sits in a
        // datacentre somewhere else entirely. Reading the signing region as residency is exactly the
        // collision that made every Iceberg datasource declare its bucket's region as its legal residency.
        // null = UNPINNED.
        String residencyRegion,
        // The DECLARED trust of this object-store hop (keys trust / trustStore / trustStorePassword /
        // trustStoreType on the record). Absent = the mesh trust, the JVM's own, which is closed to a peer outside the mesh.
        HopTrust trust) {

    /** The trust is never null: a record that declares none is on the mesh trust. */
    public S3StorageConfig {
        trust = trust == null ? HopTrust.MESH : trust;
    }

    /** A store with a static key pair (or none): no token exchange, residency unpinned, the mesh trust. */
    public S3StorageConfig(String endpoint, String region, String accessKey, String secretKey,
                           String pathStyleAccess, String storageProvider, String s3CrtEnabled) {
        this(endpoint, region, accessKey, secretKey, pathStyleAccess, storageProvider, s3CrtEnabled,
                null, null, null, null, null, null, null);
    }

    /** True when this record selects the STS temporary-credential exchange. */
    public boolean stsMode() {
        return "sts".equalsIgnoreCase(authMode);
    }

    @Override
    public String toString() {
        return SecretComponents.redacted(this);
    }
}
