// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

import de.dappit.iron.api.IngestionStartRequest;
import java.util.List;

public record IngestionStartInputDto(
        String database,
        String regex,
        String sourceId,
        String targetId,
        String executionPolicy,
        String rerunOfJobId,
        Integer runAttempt,
        List<TablePolicyOverrideDto> tablePolicies,
        TargetOptionsDto target,
        List<String> schemas,
        Boolean useSink) {

    // NB: keep a SINGLE (canonical) constructor — DGS's input-object mapper binds GraphQL fields to the
    // canonical record constructor and does not handle a second constructor (unlike Jackson). Callers
    // construct with all components.

    /** The start's target options in the one shape every start carries them in, or null when it named none. */
    public IngestionStartRequest.TargetOptions targetOptions() {
        return target == null ? null : target.toRequest();
    }

    public record TablePolicyOverrideDto(String schema, String table, String executionPolicy) {}

    public record TargetOptionsDto(
            Boolean createTableIfMissing,
            Boolean addMissingColumns,
            PartitioningOptionsDto partitioning,
            Boolean mirrorPrimaryKey,
            Boolean mirrorForeignKeys,
            Boolean strictConstraintMirroring,
            IcebergOptionsDto iceberg) {

        /** These options in the one shape every start carries them in: what the REST body binds to. */
        public IngestionStartRequest.TargetOptions toRequest() {
            return new IngestionStartRequest.TargetOptions(
                    createTableIfMissing,
                    addMissingColumns,
                    partitioning == null ? null
                            : new IngestionStartRequest.PartitioningOptions(partitioning.strategy(), partitioning.columns()),
                    mirrorPrimaryKey,
                    mirrorForeignKeys,
                    strictConstraintMirroring,
                    iceberg == null ? null : IngestionStartRequest.IcebergOptions.of(
                            iceberg.createTableIfNotExists(), iceberg.partitionBy(), iceberg.autoSchemaChange()));
        }
    }

    public record PartitioningOptionsDto(String strategy, List<String> columns) {}

    public record IcebergOptionsDto(
            Boolean createTableIfNotExists,
            String partitionBy,
            Boolean autoSchemaChange) {}
}
