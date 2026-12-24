// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

public interface TableRunHistoryPort {

    /**
     * Whose history a lookup reads: always ONE organisation's of ONE tenant, so nobody's copied-row
     * counts steer another's scheduler; within it the job's source and schema first, and the same organisation's bare-name
     * history only for a table that has none there. Each part is required: a lookup that cannot say whose history it reads is
     * refused, never answered from every tenant's.
     *
     * @param orgId the organisation the job was started for, in its storage form ({@link OrgContextPort#nullIfDefault}): null is the
     *              default organisation, not every one
     */
    record HistoryScope(String orgId, String tenantId, String sourceId, String schemaName) {
        public HistoryScope {
            orgId = OrgContextPort.nullIfDefault(orgId);
            require(tenantId, "tenantId");
            require(sourceId, "sourceId");
            require(schemaName, "schemaName");
        }

        private static void require(String value, String what) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("a table-run history lookup names its " + what + "; it is refused rather"
                        + " than read across every tenant, source or schema");
            }
        }
    }

    Map<String, Double> findAvgCopiedRowsBatch(HistoryScope scope, List<String> tableNames, int historyLimit);

    /** One table's average, by the batch statement for a single name, so both answer by the same rule. */
    default OptionalDouble findAvgCopiedRows(HistoryScope scope, String tableName, int historyLimit) {
        Double avg = findAvgCopiedRowsBatch(scope, List.of(tableName), historyLimit).get(tableName);
        return avg == null ? OptionalDouble.empty() : OptionalDouble.of(avg);
    }
}
