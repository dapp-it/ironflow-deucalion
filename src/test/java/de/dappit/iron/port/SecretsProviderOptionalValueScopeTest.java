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

import org.junit.jupiter.api.Test;

/**
 * The port's tenant-scoped optional-value read, the sibling of the object-store one. A provider that does
 * not override it cannot resolve under a tenant's own scope, so it REFUSES a non-blank tenant by name; delegating to the
 * scope-less read would answer a tenant's catalog record from the platform's base path.
 */
class SecretsProviderOptionalValueScopeTest {

    private static SecretsProvider provider() {
        SecretsProvider p = mock(SecretsProvider.class, CALLS_REAL_METHODS);
        doReturn("platform-value").when(p).readOptionalValue(anyString(), anyString(), any());
        return p;
    }

    @Test
    void aNonBlankTenantIsRefusedByName_neverAnsweredFromTheScopeLessRead() {
        SecretsProvider p = provider();

        assertThatThrownBy(() -> p.readOptionalValue("acme", "catalogs/cat-acme", "starrocksClientId", null))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("tenant scope 'acme'")
                .hasMessageContaining("'starrocksClientId'")
                .hasMessageContaining("'catalogs/cat-acme'")
                .hasMessageContaining("platform scope");
        verify(p, never()).readOptionalValue(anyString(), anyString(), any());
    }

    @Test
    void aNullOrBlankTenantIsTheSingleTenantDefault_exactlyTheScopeLessRead() {
        SecretsProvider p = provider();

        assertThat(p.readOptionalValue(null, "catalogs/c", "starrocksClientId", null)).isEqualTo("platform-value");
        assertThat(p.readOptionalValue("  ", "catalogs/c", "starrocksClientId", null)).isEqualTo("platform-value");
        verify(p, times(2)).readOptionalValue("catalogs/c", "starrocksClientId", null);
    }
}
