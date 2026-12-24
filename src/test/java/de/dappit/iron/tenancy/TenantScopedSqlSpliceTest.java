// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Positional splicing for the blocking JDBC stores.
 *
 * <p>The R2DBC repositories bind the tenant by NAME, so order is irrelevant there. These stores use
 * positional {@code ?}, where the predicate and its value must be inserted at the SAME index — appending the
 * predicate to the SQL and the value to the end of the argument list is how every argument after the
 * insertion point silently shifts by one, which is a wrong-data bug rather than an error.
 */
class TenantScopedSqlSpliceTest {

    @Test
    void aStatementWithNoMarkerIsREFUSED() {
        // The fail-closed property the whole scheme rests on: forgetting the tenant kills the statement the
        // first time it runs, instead of returning every tenant's rows.
        assertThatThrownBy(() -> TenantScopedSql.splice("SELECT body FROM documents WHERE id = ?", "acme", "d1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must contain {tenant}")
                .hasMessageContaining("refusing to run unscoped");
    }

    @Test
    void theTenantValueLandsAtTheMarkersOwnIndex_notAtTheEnd() {
        // marker FIRST → tenant is argument 0
        var first = TenantScopedSql.splice(
                "SELECT body FROM documents WHERE {tenant} AND id = ?", "acme", "d1");
        assertThat(first.sql()).isEqualTo("SELECT body FROM documents WHERE tenant_id = ? AND id = ?");
        assertThat(first.args()).containsExactly("acme", "d1");

        // marker LAST → tenant is the final argument; this is the case a naive append gets right by accident
        var last = TenantScopedSql.splice(
                "SELECT body FROM documents WHERE id = ? AND {tenant}", "acme", "d1");
        assertThat(last.sql()).isEqualTo("SELECT body FROM documents WHERE id = ? AND tenant_id = ?");
        assertThat(last.args()).containsExactly("d1", "acme");

        // marker in the MIDDLE → the case a naive append gets WRONG
        var middle = TenantScopedSql.splice(
                "SELECT body FROM documents WHERE owner = ? AND {tenant} AND version = ?", "acme", "u1", 7);
        assertThat(middle.args()).containsExactly("u1", "acme", 7);
    }

    @Test
    void twoMarkersEachGetTheirOwnValueInOrder() {
        // The shape that forced positional splicing: a MAX(version) sub-select must be scoped too, or the
        // outer query filters by tenant while the inner one picks another tenant's latest version.
        var s = TenantScopedSql.splice(
                "SELECT body FROM documents d WHERE {tenant} AND d.id = ? AND d.version = "
                        + "(SELECT MAX(version) FROM documents i WHERE {tenant} AND i.id = ?)",
                "acme", "d1", "d1");
        assertThat(s.sql()).doesNotContain("{tenant}");
        assertThat(s.args()).containsExactly("acme", "d1", "acme", "d1");
    }

    @Test
    void aStatementWithNoOwnArgumentsStillWorks() {
        var s = TenantScopedSql.splice("DELETE FROM documents WHERE {tenant}", "acme");
        assertThat(s.sql()).isEqualTo("DELETE FROM documents WHERE tenant_id = ?");
        assertThat(s.args()).containsExactly("acme");
    }

    @Test
    void aMarkerInsideAStringLiteralIsDataAndNotAPredicate() {
        // If this consumed an argument slot, every later argument would land one position to the left — the
        // silent-shift bug, arriving via a value that merely MENTIONS the marker.
        var s = TenantScopedSql.splice(
                "SELECT id FROM documents WHERE {tenant} AND note <> '{tenant}' AND id = ?", "acme", "d1");
        assertThat(s.sql()).contains("note <> '{tenant}'");
        assertThat(s.args()).containsExactly("acme", "d1");
    }

    @Test
    void aMarkerInsideACommentIsIgnored() {
        var line = TenantScopedSql.splice(
                "SELECT id FROM documents -- {tenant} explains why\nWHERE {tenant} AND id = ?", "acme", "d1");
        assertThat(line.args()).containsExactly("acme", "d1");

        var block = TenantScopedSql.splice(
                "SELECT id FROM documents /* {tenant} */ WHERE {tenant} AND id = ?", "acme", "d1");
        assertThat(block.args()).containsExactly("acme", "d1");
    }

    @Test
    void anEscapedQuoteDoesNotEndTheLiteralEarly() {
        // 'it''s' is one literal. Treating the doubled quote as a close would resume scanning inside data.
        var s = TenantScopedSql.splice(
                "SELECT id FROM documents WHERE {tenant} AND note <> 'it''s {tenant}' AND id = ?", "acme", "d1");
        assertThat(s.args()).containsExactly("acme", "d1");
    }

    @Test
    void anArgumentCountMismatchIsRefusedRatherThanMisaligned() {
        assertThatThrownBy(() -> TenantScopedSql.splice(
                "SELECT id FROM documents WHERE {tenant} AND id = ? AND v = ?", "acme", "d1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more ? placeholders than arguments");

        assertThatThrownBy(() -> TenantScopedSql.splice(
                "SELECT id FROM documents WHERE {tenant} AND id = ?", "acme", "d1", "extra"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("? placeholders");
    }

    @Test
    void aBlankTenantOrBlankSqlIsRefused() {
        assertThatThrownBy(() -> TenantScopedSql.splice("SELECT 1 WHERE {tenant}", " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TenantScopedSql.splice("  ", "acme"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anInsertStampsTheTenantAsAVALUE() {
        // An INSERT has no WHERE, so a predicate has nowhere to go. The value marker expands to a bare ?
        // bound to the tenant, so the write STAMPS its tenant instead of filtering by one.
        var s = TenantScopedSql.splice(
                "INSERT INTO documents (id, name, tenant_id) VALUES (?, ?, {tenantId})", "acme", "d1", "Report");
        assertThat(s.sql()).isEqualTo("INSERT INTO documents (id, name, tenant_id) VALUES (?, ?, ?)");
        assertThat(s.args()).containsExactly("d1", "Report", "acme");
    }

    @Test
    void theValueMarkerIsNotSWALLOWEDByThePredicateMarkersPrefix() {
        // "{tenantId}" starts with "{tenant". Testing the predicate marker first would match its prefix and
        // leave a stray "Id}" in the SQL — a syntax error at the database, on the write path only.
        var s = TenantScopedSql.splice("INSERT INTO t (a, tenant_id) VALUES (?, {tenantId})", "acme", 1);
        assertThat(s.sql()).doesNotContain("Id}").doesNotContain("tenant_id = ?");
        assertThat(s.args()).containsExactly(1, "acme");
    }

    @Test
    void bothMarkerKindsCanAppearTogether() {
        // An upsert filters AND stamps.
        var s = TenantScopedSql.splice(
                "INSERT INTO t (a, tenant_id) SELECT ?, {tenantId} FROM dual WHERE NOT EXISTS "
                        + "(SELECT 1 FROM t WHERE {tenant} AND a = ?)", "acme", 1, 1);
        assertThat(s.args()).containsExactly(1, "acme", "acme", 1);
    }

    @Test
    void anInsertNAMINGNoMarkerIsStillREFUSED() {
        // The whole point of counting the value marker: a write that never mentions the tenant must not
        // quietly land in whatever tenant the column DEFAULT names.
        assertThatThrownBy(() -> TenantScopedSql.splice(
                "INSERT INTO documents (id, name) VALUES (?, ?)", "acme", "d1", "Report"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("refusing to run unscoped");
    }
}
