// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

public record TargetTableOptions(
        boolean createTableIfMissing,
        boolean addMissingColumns,
        TablePartitioning partitioning,
        ExecutionPolicy executionPolicy,
        boolean mirrorPrimaryKey,
        boolean mirrorForeignKeys,
        boolean strictConstraintMirroring,
        IcebergRunOptions icebergOptions) {

    public static TargetTableOptions defaults() {
        // The default is TRUNCATE_THEN_INSERT; the alternative for repeatable transfers is DROP_IF_EXISTS.
        return new TargetTableOptions(true, true, null, ExecutionPolicy.TRUNCATE_THEN_INSERT, true, true, false, null);
    }

    /** The Iceberg partition column the job asked for, or null: what the native writer partitions a new table by. */
    public String icebergPartitionBy() {
        return icebergOptions == null ? null : icebergOptions.partitionBy();
    }

    public TargetTableOptions withExecutionPolicy(ExecutionPolicy policy) {
        return new TargetTableOptions(
                createTableIfMissing,
                addMissingColumns,
                partitioning,
                ExecutionPolicy.orDefault(policy),
                mirrorPrimaryKey,
                mirrorForeignKeys,
                strictConstraintMirroring,
                icebergOptions);
    }

    /**
     * Per-request Iceberg sink overrides. Any non-null field overrides the
     * corresponding value from the resolved {@link IcebergTargetConfig}.
     */
    public record IcebergRunOptions(
            String createTableIfNotExists,
            String partitionBy,
            String autoSchemaChange) {
    }
}