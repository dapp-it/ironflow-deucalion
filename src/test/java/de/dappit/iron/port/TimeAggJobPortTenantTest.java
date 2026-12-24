// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.JobKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The job port's tenant-explicit {@code create}. A single-tenant store implements only the original one, and the
 * default must neither drop the tenant nor write a tenant's job under the default one: it takes the default tenant and
 * refuses any other; and the same for the organisation.
 */
class TimeAggJobPortTenantTest {

    /** A single-tenant store: only the original create, which records what it was asked to write. */
    private static final class SingleTenantStore implements TimeAggJobPort {
        final List<String> created = new ArrayList<>();

        @Override
        public void create(String jobId, String databaseName, String schemaName, String regexFilter, String sourceId,
                           String targetId, String rerunOfJobId, int runAttempt, ExecutionPolicy executionPolicy,
                           JobKind jobKind) {
            created.add(jobId);
        }

        @Override
        public int markRunning(String jobId, String message, String tableName) {
            return 1;
        }

        @Override
        public int markSucceeded(String jobId, String message, boolean usedCatalogFallback, int totalTables,
                                  int succeededTables, int evidenceVerifiedTables, boolean writeEvidenceVerified) {
            return 1;
        }

        @Override
        public int markFailed(String jobId, String message) {
            return 1;
        }
    }

    @Test
    void aSingleTenantStoreTakesTheDefaultTenantsJob_andRefusesAnyOtherTenantsRatherThanDropTheTenant() {
        SingleTenantStore store = new SingleTenantStore();

        store.create(OrgContextPort.DEFAULT_ORG, TenantContextPort.DEFAULT_TENANT, "job-1", "db", "s", null, "src", "tgt", null, 1,
                ExecutionPolicy.DROP_AND_RECREATE, JobKind.DIMENSION_AGGREGATION);
        assertThat(store.created).containsExactly("job-1");

        assertThatThrownBy(() -> store.create(OrgContextPort.DEFAULT_ORG, "acme", "job-2", "db", "s", null, "src", "tgt", null, 1,
                ExecutionPolicy.DROP_AND_RECREATE, JobKind.DIMENSION_AGGREGATION))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("single-tenant")
                .hasMessageContaining("acme");
        assertThatThrownBy(() -> store.create("org-a", TenantContextPort.DEFAULT_TENANT, "job-3", "db", "s", null, "src", "tgt", null, 1,
                ExecutionPolicy.DROP_AND_RECREATE, JobKind.DIMENSION_AGGREGATION))
                .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("one organisation")
                .hasMessageContaining("org-a");
        assertThat(store.created).as("nothing was written for the refused ones").containsExactly("job-1");
    }

    @Test
    void aRequestScopeBecomesTheTenantARowIsStampedWith() {
        assertThat(TenantContextPort.orDefault("acme")).isEqualTo("acme");
        assertThat(TenantContextPort.orDefault("globex/acme")).isEqualTo("globex/acme");
        for (String single : new String[] {null, "", "  "}) {
            assertThat(TenantContextPort.orDefault(single)).as("scope '%s'", single)
                    .isEqualTo(TenantContextPort.DEFAULT_TENANT);
        }
    }
}
