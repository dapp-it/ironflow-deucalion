// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * The NAMED half of the marker grammar, for R2DBC statements that bind by name. {@link TenantScopedSql#andTenant}
 * can only APPEND its predicate, so it cannot scope a statement that continues after its WHERE ({@code ORDER BY},
 * {@code FOR UPDATE}, {@code RETURNING}) nor stamp an INSERT; the markers can, and the expansion keeps the one
 * fail-closed rule: a statement that names no marker is refused, never run unscoped.
 */
class TenantScopedSqlNamedTest {

    @Test
    void aStatementWithNoMarkerIsREFUSED() {
        assertThatThrownBy(() -> TenantScopedSql.named("SELECT 1 FROM t WHERE id = :id"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must contain {tenant}")
                .hasMessageContaining("refusing to run unscoped");
    }

    @Test
    void thePredicateMarkerBecomesTheNamedPredicateWhereverItStands() {
        assertThat(TenantScopedSql.named("SELECT a FROM t WHERE {tenant} AND k = :k ORDER BY a FOR UPDATE"))
                .isEqualTo("SELECT a FROM t WHERE tenant_id = :__tenant AND k = :k ORDER BY a FOR UPDATE");
    }

    @Test
    void theValueMarkerStampsAnInsertAndIsNotSwallowedByThePredicatePrefix() {
        assertThat(TenantScopedSql.named("INSERT INTO t (tenant_id, k) VALUES ({tenantId}, :k) RETURNING k"))
                .isEqualTo("INSERT INTO t (tenant_id, k) VALUES (:__tenant, :k) RETURNING k");
    }

    @Test
    void literalsAndCommentsAreDataAndDoNotCountAsMarkers() {
        assertThatThrownBy(() -> TenantScopedSql.named("SELECT '{tenant}' FROM t -- {tenant}\nWHERE /* {tenantId} */ 1=1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(TenantScopedSql.named("SELECT '{tenant}' FROM t WHERE {tenant} -- {tenant}"))
                .isEqualTo("SELECT '{tenant}' FROM t WHERE tenant_id = :__tenant -- {tenant}");
    }

    @Test
    void aBlankStatementIsRefused() {
        assertThatThrownBy(() -> TenantScopedSql.named(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void thePositionalHalfIsUnchangedByTheSharedScan() {
        var s = TenantScopedSql.splice("SELECT '?' FROM t WHERE {tenant} AND id = ? -- ?", "acme", "d1");
        assertThat(s.sql()).isEqualTo("SELECT '?' FROM t WHERE tenant_id = ? AND id = ? -- ?");
        assertThat(s.args()).containsExactly("acme", "d1");
    }
}
