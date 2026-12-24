// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import de.dappit.iron.model.S3StorageConfig;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The port's tenant-scoped object-store reads ({@code readS3StorageValue} and
 * {@code readS3Storage}). A provider that does not override one cannot resolve under a tenant's own scope, so it REFUSES a
 * non-blank tenant by name; delegating to the scope-less read (the pattern the port's other tenant defaults use) would
 * answer a tenant from the platform's base path.
 */
class SecretsProviderObjectStoreScopeTest {

    private static SecretsProvider provider() {
        SecretsProvider p = mock(SecretsProvider.class, CALLS_REAL_METHODS);
        doReturn("platform-value").when(p).readS3StorageValue(anyString(), any(), anyString());
        return p;
    }

    @Test
    void aNonBlankTenantIsRefusedByName_neverAnsweredFromTheScopeLessRead() {
        SecretsProvider p = provider();

        assertThatThrownBy(() -> p.readS3StorageValue("acme", "endpointInternal", null, "lake"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("tenant scope 'acme'")
                .hasMessageContaining("'lake'")
                .hasMessageContaining("platform scope");
        verify(p, never()).readS3StorageValue(anyString(), any(), anyString());
    }

    @Test
    void aNullOrBlankTenantIsTheSingleTenantDefault_exactlyTheScopeLessRead() {
        SecretsProvider p = provider();

        assertThat(p.readS3StorageValue(null, "endpointInternal", null, "lake")).isEqualTo("platform-value");
        assertThat(p.readS3StorageValue("  ", "endpointInternal", null, "lake")).isEqualTo("platform-value");
        verify(p, times(2)).readS3StorageValue("endpointInternal", null, "lake");
    }

    // ── readS3Storage(tenant, s3Id) ──────────────────────────────────────────────────────────────────────

    private static final S3StorageConfig PLATFORM_ENTRY = mock(S3StorageConfig.class);

    private static SecretsProvider entryProvider() {
        SecretsProvider p = mock(SecretsProvider.class, CALLS_REAL_METHODS);
        doReturn(Optional.of(PLATFORM_ENTRY)).when(p).readS3Storage(anyString());
        return p;
    }

    @Test
    void aNonBlankTenantIsRefusedByName_neverAnsweredFromThePlatformsObjectStoreEntry() {
        SecretsProvider p = entryProvider();

        assertThatThrownBy(() -> p.readS3Storage("acme", "minio"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("tenant scope 'acme'")
                .hasMessageContaining("'minio'")
                .hasMessageContaining("platform scope");
        assertThatThrownBy(() -> p.readS3Storage("acme/prod", "minio")).isInstanceOf(UnsupportedOperationException.class);
        verify(p, never()).readS3Storage(anyString());
    }

    @Test
    void theRefusalNamesNoSecret() {
        SecretsProvider p = entryProvider();

        assertThatThrownBy(() -> p.readS3Storage("acme", "minio"))
                .hasMessageNotContaining("accessKey")
                .hasMessageNotContaining("secretKey");
    }

    @Test
    void aNullOrBlankTenantIsTheSingleTenantDefault_exactlyTheScopeLessEntryRead() {
        SecretsProvider p = entryProvider();

        assertThat(p.readS3Storage(null, "minio")).containsSame(PLATFORM_ENTRY);
        assertThat(p.readS3Storage("", "minio")).containsSame(PLATFORM_ENTRY);
        assertThat(p.readS3Storage("  ", "minio")).containsSame(PLATFORM_ENTRY);
        verify(p, times(3)).readS3Storage("minio");
    }

    @Test
    void aProviderThatOverridesTheScopedReadIsNotRefused() {
        SecretsProvider p = mock(SecretsProvider.class, CALLS_REAL_METHODS);
        doReturn(Optional.of(PLATFORM_ENTRY)).when(p).readS3Storage("acme", "minio");

        assertThat(p.readS3Storage("acme", "minio")).containsSame(PLATFORM_ENTRY);
        verify(p, never()).readS3Storage(anyString());
    }
}
