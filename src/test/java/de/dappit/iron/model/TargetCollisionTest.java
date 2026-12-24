// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Two projects with the schema {@code sales} must never write one hub target. The rule is pure; the SQL that
 * feeds it is proved on a real app-db where the jobs are stored.
 */
class TargetCollisionTest {

    @Test
    void aTargetNobodyElseWritesIsFree() {
        assertThatCode(() -> TargetCollision.require("project-a", "hub", "sales", null)).doesNotThrowAnyException();
        assertThatCode(() -> TargetCollision.require("project-a", "hub", "sales", List.of())).doesNotThrowAnyException();
    }

    @Test
    void theAskingSourceIsNeverItsOwnCollision() {
        // A re-run, a schedule's next occurrence and a rerun-filtered all come from the SAME source.
        assertThatCode(() -> TargetCollision.require("project-a", "hub", "sales", Set.of("project-a")))
                .doesNotThrowAnyException();
    }

    @Test
    void anotherSourceOnTheSameSchemaIsRefusedNamingBothSourcesAndTheTarget() {
        assertThatThrownBy(() -> TargetCollision.require("project-b", "hub", "sales", List.of("project-a")))
                .isInstanceOf(TargetCollision.Refused.class)
                // the controllers answer IllegalArgumentException as the caller's refusal (4xx)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'project-a'")
                .hasMessageContaining("'project-b'")
                .hasMessageContaining("schema 'sales'")
                .hasMessageContaining("target 'hub'")
                .hasMessageContaining("delete it from the target");
    }

    @Test
    void everySourceInvolvedIsNamedInAStableOrder() {
        assertThatThrownBy(() -> TargetCollision.require("zeta", "hub", "sales", List.of("mid", "alpha")))
                .hasMessageContaining("'alpha', 'mid', 'zeta'");
    }

    @Test
    void theBootReportNamesTheCollisionAndWhatHappensToItsQueuedJobs() {
        var collided = new TargetCollision.Collided("iron-flow", "", "hub", "sales", List.of("a", "b"));
        assertThat(collided.message())
                .contains("'a', 'b'").contains("schema 'sales'").contains("target 'hub'")
                .contains("queued jobs are refused");
    }

    @Test
    void theSqlIsScopedToTheTenantAndOrgAndReleasedByADeletion() {
        // The two statements are the definition of "who owns a target schema"; a missing tenant predicate would leak one
        // tenant's source ids to another, and a missing org match would refuse across two orgs' distinct targets.
        assertThat(TargetCollision.OTHER_SOURCES_SQL)
                .contains("j.tenant_id = :__tenant")
                .contains("COALESCE(j.org_id, '') = :orgId")
                .contains("j.source_id <> :sourceId");
        for (String sql : List.of(TargetCollision.OTHER_SOURCES_SQL, TargetCollision.COLLIDED_TARGETS_SQL)) {
            assertThat(sql)
                    .contains("j.job_kind = 'INGESTION'")
                    .contains("d.job_kind = 'DELETE_SCHEMA' AND d.status = 'SUCCEEDED'")
                    .contains("d.tenant_id = j.tenant_id")
                    .contains("d.created_at > j.created_at");
        }
        assertThat(TargetCollision.COLLIDED_TARGETS_SQL).contains("HAVING COUNT(DISTINCT j.source_id) > 1");
    }

    /**
     * The advisory lock key has the scope of a claim. The default org is one key whether it arrives as null
     * or empty (the claim SQL says COALESCE(org, '')); a different tenant, org, target or schema is a different key, so
     * unrelated enqueues never take turns; and the key is stable across calls and JVMs (String.hashCode is specified).
     */
    @Test
    void theLockKeyHasTheScopeOfAClaim() {
        int key = TargetCollision.lockKey("iron-flow", null, "hub", "sales");
        assertThat(TargetCollision.lockKey("iron-flow", "", "hub", "sales")).isEqualTo(key);
        assertThat(TargetCollision.lockKey("iron-flow", null, "hub", "sales")).isEqualTo(key);
        assertThat(TargetCollision.lockKey("acme", null, "hub", "sales")).isNotEqualTo(key);
        assertThat(TargetCollision.lockKey("iron-flow", "org-1", "hub", "sales")).isNotEqualTo(key);
        assertThat(TargetCollision.lockKey("iron-flow", null, "other-hub", "sales")).isNotEqualTo(key);
        assertThat(TargetCollision.lockKey("iron-flow", null, "hub", "finance")).isNotEqualTo(key);
        // the fields are separated: "ab"+"c" is not "a"+"bc"
        assertThat(TargetCollision.lockKey("iron-flow", null, "ab", "c"))
                .isNotEqualTo(TargetCollision.lockKey("iron-flow", null, "a", "bc"));
        // pinned: a changed key function would let a rolling upgrade run two lock keys for one schema
        assertThat(key).isEqualTo(89923759);
    }

    @Test
    void theLockStatementIsTransactionScopedSoACrashCannotLeaveATargetLocked() {
        assertThat(TargetCollision.LOCK_SQL).contains("pg_advisory_xact_lock")
                .doesNotContain("pg_advisory_lock").doesNotContain("pg_try_advisory");
    }
}
