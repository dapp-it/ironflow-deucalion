// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.dappit.iron.port.TableRunHistoryPort.HistoryScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

/**
 * A table-weight history lookup always names its tenant, source and schema. A lookup
 * that cannot is refused, never answered from every tenant's history; and the one-table lookup asks the batch statement, so
 * both answer by the same rule.
 */
class TableRunHistoryPortScopeTest {

    @Test
    void aLookupWithoutATenantASourceOrASchemaIsRefused_byName() {
        for (String missing : new String[] {null, "", "  "}) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> new HistoryScope("org-a", missing, "src", "sales"))
                    .getMessage().contains("tenantId"));
            assertTrue(assertThrows(IllegalArgumentException.class, () -> new HistoryScope("org-a", "acme", missing, "sales"))
                    .getMessage().contains("sourceId"));
            assertTrue(assertThrows(IllegalArgumentException.class, () -> new HistoryScope("org-a", "acme", "src", missing))
                    .getMessage().contains("schemaName"));
        }
    }

    /** An organisation is told apart from the default one, and the default one has one form, however it was said. */
    @Test
    void theDefaultOrganisationHasOneForm() {
        assertEquals("org-a", new HistoryScope("org-a", "acme", "src", "sales").orgId());
        for (String none : new String[] {null, "", OrgContextPort.DEFAULT_ORG}) {
            assertEquals(new HistoryScope(null, "acme", "src", "sales"), new HistoryScope(none, "acme", "src", "sales"));
        }
    }

    @Test
    void theOneTableLookupAsksTheBatchStatement_inTheSameScope() {
        List<Object> asked = new ArrayList<>();
        TableRunHistoryPort port = (scope, names, limit) -> {
            asked.add(scope);
            asked.add(names);
            asked.add(limit);
            return Map.of("orders", 250.0);
        };
        HistoryScope scope = new HistoryScope("org-a", "acme", "src", "sales");

        assertEquals(OptionalDouble.of(250.0), port.findAvgCopiedRows(scope, "orders", 10));
        assertEquals(List.of(scope, List.of("orders"), 10), asked);
        assertEquals(OptionalDouble.empty(), port.findAvgCopiedRows(scope, "never-run", 10));
    }
}
