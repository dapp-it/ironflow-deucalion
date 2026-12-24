// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Locale;

/**
 * The object-storage backend behind a target — the routing key for {@link
 * de.dappit.iron.port.BlobStorePort} (raw blob) and for Iceberg {@code FileIO} selection.
 *
 * <p>Resolution is a single chokepoint, {@link #resolveProvider(String)}, mirroring {@code
 * TargetType.resolveType(...)}: an explicit configured value wins, otherwise the {@link #DEFAULT}
 * ({@link #S3}) is used so existing behaviour stays byte-identical when the provider is ABSENT (null). A provider
 * that is present but blank or unrecognised is a misconfiguration and is refused.
 *
 * <p>Pure domain — no Spring, no cloud SDK.
 */
public enum StorageProvider {

    /** Amazon S3 (and the default for any S3-compatible store). */
    S3,
    /** MinIO — S3-compatible. */
    MINIO,
    /** Iron-Flow's storage gateway — S3-compatible. */
    IRONBUCKET,
    /** Google Cloud Storage. */
    GCS,
    /** Azure Blob Storage (ADLS Gen2). */
    AZURE_BLOB,
    /** OpenStack Swift (accessed S3-compatibly; raw blob via OpenDAL). */
    SWIFT;

    /** The default provider when none is configured — keeps the existing S3 path byte-identical. */
    public static final StorageProvider DEFAULT = S3;

    private static final String S3_FILE_IO = "org.apache.iceberg.aws.s3.S3FileIO";
    private static final String GCS_FILE_IO = "org.apache.iceberg.gcp.gcs.GCSFileIO";
    private static final String ADLS_FILE_IO = "org.apache.iceberg.azure.adlsv2.ADLSFileIO";

    /**
     * The native Iceberg {@code FileIO} implementation class for this provider, used as the catalog
     * {@code io-impl}. The S3 family (S3/MINIO/IRONBUCKET, and Swift via an S3-compatible gateway)
     * uses {@code S3FileIO}; GCS and Azure use their native FileIO.
     */
    public String icebergFileIoImpl() {
        return switch (this) {
            case S3, MINIO, IRONBUCKET, SWIFT -> S3_FILE_IO;
            case GCS -> GCS_FILE_IO;
            case AZURE_BLOB -> ADLS_FILE_IO;
        };
    }

    /**
     * Resolves a provider from a configured value (e.g. Vault {@code s3-storage/{id}/provider} or an
     * Iceberg target config). Matching is case-insensitive and accepts common aliases. A {@code null} (absent)
     * value resolves to {@link #DEFAULT} ({@link #S3}) — explicit value wins, else default. A blank or unrecognised
     * value is REFUSED: it used to fall back to S3, so a typo such as {@code gsc} sent a GCS target's data to an S3
     * endpoint with no error.
     *
     * @throws IllegalArgumentException when the value is present but blank or not a known provider
     */
    public static StorageProvider resolveProvider(String value) {
        if (value == null) {
            return DEFAULT;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException("storage provider is blank — leave it unset for the default ("
                    + DEFAULT + ") or name one of " + java.util.Arrays.toString(values()));
        }
        for (StorageProvider p : values()) {
            if (p.name().equalsIgnoreCase(v)) {
                return p;
            }
        }
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "gcp", "google", "google_cloud_storage" -> GCS;
            case "azure", "adls", "adls2", "azureblob", "azure_blob_storage" -> AZURE_BLOB;
            case "s3a", "aws" -> S3;
            default -> throw new IllegalArgumentException(OneLine.of("Unknown storage provider '" + v + "' (one of "
                    + java.util.Arrays.toString(values()) + ")"));
        };
    }
}
