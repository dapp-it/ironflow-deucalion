// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageProviderTest {

    @Test
    void absentValueResolvesToS3Default() {
        assertEquals(StorageProvider.S3, StorageProvider.resolveProvider(null));
        assertEquals(StorageProvider.S3, StorageProvider.DEFAULT);
    }

    @Test
    void explicitValuesResolveCaseInsensitively() {
        assertEquals(StorageProvider.S3, StorageProvider.resolveProvider("S3"));
        assertEquals(StorageProvider.MINIO, StorageProvider.resolveProvider("minio"));
        assertEquals(StorageProvider.IRONBUCKET, StorageProvider.resolveProvider("IronBucket"));
        assertEquals(StorageProvider.GCS, StorageProvider.resolveProvider("gcs"));
        assertEquals(StorageProvider.AZURE_BLOB, StorageProvider.resolveProvider("azure_blob"));
        assertEquals(StorageProvider.SWIFT, StorageProvider.resolveProvider(" swift "));
    }

    @Test
    void commonAliasesResolve() {
        assertEquals(StorageProvider.GCS, StorageProvider.resolveProvider("gcp"));
        assertEquals(StorageProvider.GCS, StorageProvider.resolveProvider("google"));
        assertEquals(StorageProvider.AZURE_BLOB, StorageProvider.resolveProvider("azure"));
        assertEquals(StorageProvider.AZURE_BLOB, StorageProvider.resolveProvider("adls"));
        assertEquals(StorageProvider.S3, StorageProvider.resolveProvider("aws"));
    }

    /** A typo used to send a GCS target's data to an S3 endpoint with no error. */
    @Test
    void unrecognisedValueIsRefused() {
        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> StorageProvider.resolveProvider("gsc"));
        assertTrue(ex.getMessage().contains("gsc") && ex.getMessage().contains("GCS"), ex.getMessage());
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> StorageProvider.resolveProvider("nonsense"));
    }

    @Test
    void aPresentButBlankValueIsRefusedWhileAnAbsentOneDefaults() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> StorageProvider.resolveProvider(""));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> StorageProvider.resolveProvider("   "));
        assertEquals(StorageProvider.S3, StorageProvider.resolveProvider(null));
    }

    @Test
    void everyProviderMapsToAFileIoClass() {
        for (StorageProvider p : StorageProvider.values()) {
            assertNotNull(p.icebergFileIoImpl());
            assertFalse(p.icebergFileIoImpl().isBlank(), p + " must map to a FileIO class");
        }
    }

    @Test
    void s3FamilyUsesS3FileIoAndCloudProvidersUseNativeFileIo() {
        String s3FileIo = "org.apache.iceberg.aws.s3.S3FileIO";
        assertEquals(s3FileIo, StorageProvider.S3.icebergFileIoImpl());
        assertEquals(s3FileIo, StorageProvider.MINIO.icebergFileIoImpl());
        assertEquals(s3FileIo, StorageProvider.IRONBUCKET.icebergFileIoImpl());
        assertEquals(s3FileIo, StorageProvider.SWIFT.icebergFileIoImpl());
        assertEquals("org.apache.iceberg.gcp.gcs.GCSFileIO", StorageProvider.GCS.icebergFileIoImpl());
        assertEquals("org.apache.iceberg.azure.adlsv2.ADLSFileIO", StorageProvider.AZURE_BLOB.icebergFileIoImpl());
    }
}
