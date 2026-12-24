// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.DatasourceRegistryEntry;
import de.dappit.iron.model.ExecutionPolicy;
import jakarta.validation.constraints.Pattern;
import java.util.List;

public record FilteredRerunRequest(
        List<@Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "table name is invalid") String> tables,
        @Pattern(regexp = DatasourceRegistryEntry.ID_PATTERN, message = "sourceId is invalid") String sourceId,
        @Pattern(regexp = DatasourceRegistryEntry.ID_PATTERN, message = "targetId is invalid") String targetId,
        @Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "database is invalid") String database,
        ExecutionPolicy executionPolicy,
        // true: rerun only what did not finish - the job's launch again without the tables that succeeded in it (or await an
        // approval), the ones that never started included, each with the policy it ran or was launched with. Exclusive with
        // {@code tables}, and the source, target, database and policy stay the job's. false (absent): the whole launch again, or the
        // named tables - what this request always meant.
        boolean unfinishedOnly
) {

    /** Back-compat constructor for callers predating {@code unfinishedOnly}: the whole launch, or the named tables. */
    public FilteredRerunRequest(List<String> tables, String sourceId, String targetId, String database,
            ExecutionPolicy executionPolicy) {
        this(tables, sourceId, targetId, database, executionPolicy, false);
    }
}
