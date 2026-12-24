// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.DatasourceRegistryEntry;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.RetiredIcebergOptions;
import de.dappit.iron.model.TablePartitioning;
import de.dappit.iron.model.TargetTableOptions;
import de.dappit.iron.util.OneLine;
import de.dappit.iron.util.SqlIdentifiers;
import de.dappit.iron.util.TableFilterRegex;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public record IngestionStartRequest(
        @Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "database is invalid") String database,
        // a plain size bound at the most Settings accepts; the SAVED "Regex max length" is applied by the launching service
        @Size(max = TableFilterRegex.SETTINGS_CEILING,
                message = "The table filter is longer than " + TableFilterRegex.SETTINGS_CEILING + " characters.") String regex,
        @Pattern(regexp = DatasourceRegistryEntry.ID_PATTERN, message = "sourceId is invalid") String sourceId,
        @Pattern(regexp = DatasourceRegistryEntry.ID_PATTERN, message = "targetId is invalid") String targetId,
        ExecutionPolicy executionPolicy,
        @Pattern(regexp = "^[A-Za-z0-9]{8,64}$", message = "rerunOfJobId is invalid") String rerunOfJobId,
        Integer runAttempt,
        @Valid List<@Valid TablePolicyOverride> tablePolicies,
        @Valid TargetOptions target,
        @Size(max = 64, message = "schemas is too large")
        List<@Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "schema is invalid") String> schemas,
        Boolean useSink
) {

    private static final Logger LOG = LoggerFactory.getLogger(IngestionStartRequest.class);

    /** Back-compat constructor for callers predating {@code useSink} (the streaming-sink toggle, 1.03). */
    public IngestionStartRequest(String database, String regex, String sourceId, String targetId,
            ExecutionPolicy executionPolicy, String rerunOfJobId, Integer runAttempt,
            List<TablePolicyOverride> tablePolicies, TargetOptions target, List<String> schemas) {
        this(database, regex, sourceId, targetId, executionPolicy, rerunOfJobId, runAttempt,
                tablePolicies, target, schemas, null);
    }

    public record TablePolicyOverride(
            @Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "tablePolicy.schema is invalid") String schema,
            @Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "tablePolicy.table is invalid") String table,
            ExecutionPolicy executionPolicy
    ) {
    }

    /**
     * A job's target options, the ONE shape every start carries them in: the REST body, the GraphQL starts (through
     * {@code IngestionStartInputDto.TargetOptionsDto#toRequest()}) and a job handed on to another process.
     * {@link #toTableOptions} is the one mapping to what a table is written with.
     */
    public record TargetOptions(
            Boolean createTableIfMissing,
            Boolean addMissingColumns,
            @Valid PartitioningOptions partitioning,
            Boolean mirrorPrimaryKey,
            Boolean mirrorForeignKeys,
            Boolean strictConstraintMirroring,
            @Valid IcebergOptions iceberg
    ) {

        /** The table options of a job launched with {@code options}: {@link TargetTableOptions#defaults()} when it named none. */
        public static TargetTableOptions tableOptions(TargetOptions options, boolean partitioningEnabled) {
            return options == null ? TargetTableOptions.defaults() : options.toTableOptions(partitioningEnabled);
        }

        /**
         * Refuses, by name, what bean validation refuses on the REST body and nothing guards on the other ways in (a GraphQL
         * start, a dispatch read off the topic): the partitioning's strategy is written into the target's DDL as given.
         */
        public void requireValid() {
            if (partitioning != null) {
                partitioning.requireValid();
            }
        }

        /**
         * What a table of this job is written with. An unset flag takes its default (create the table, add missing columns,
         * mirror the keys; strict mirroring off); the execution policy is the job's or the table's, applied by the caller.
         * With explicit partitioning switched off in the settings, the requested partitioning and Iceberg partition column are
         * dropped with a WARN naming them (the writers apply the same switch when they write). Validated first.
         */
        public TargetTableOptions toTableOptions(boolean partitioningEnabled) {
            requireValid();
            TablePartitioning tablePartitioning = null;
            if (partitioning != null) {
                if (!partitioningEnabled) {
                    LOG.warn("Stripping explicit partitioning from ingestion request: partitioningEnabled=false (strategy={}, columns={})",
                            OneLine.of(partitioning.strategy()), OneLine.of(partitioning.columns()));
                } else {
                    tablePartitioning = new TablePartitioning(partitioning.strategy(), partitioning.columns());
                }
            }
            TargetTableOptions.IcebergRunOptions icebergRunOptions = null;
            if (iceberg != null) {
                String effectivePartitionBy = iceberg.partitionBy();
                if (!partitioningEnabled && effectivePartitionBy != null && !effectivePartitionBy.isBlank()) {
                    LOG.warn("Stripping iceberg.partitionBy from ingestion request: partitioningEnabled=false (was={})", OneLine.of(effectivePartitionBy));
                    effectivePartitionBy = null;
                }
                icebergRunOptions = new TargetTableOptions.IcebergRunOptions(
                        iceberg.createTableIfNotExists() != null ? String.valueOf(iceberg.createTableIfNotExists()) : null,
                        effectivePartitionBy,
                        iceberg.autoSchemaChange() != null ? String.valueOf(iceberg.autoSchemaChange()) : null);
            }
            return new TargetTableOptions(
                    createTableIfMissing == null || createTableIfMissing,
                    addMissingColumns == null || addMissingColumns,
                    tablePartitioning,
                    ExecutionPolicy.TRUNCATE_THEN_INSERT,
                    mirrorPrimaryKey == null || mirrorPrimaryKey,
                    mirrorForeignKeys == null || mirrorForeignKeys,
                    strictConstraintMirroring != null && strictConstraintMirroring,
                    icebergRunOptions);
        }
    }

    /**
     * {@code writeMode}, {@code forceAppendOnly}, {@code primaryKey}, {@code sinkWriteMode}, {@code isExactlyOnce},
     * {@code commitCheckpointInterval}, {@code commitCheckpointSizeThresholdMb} and {@code commitRetryNum} are RETIRED ({@link RetiredIcebergOptions}): the components stay only so a body that still sends one is refused by name
     * instead of the field being dropped unread - Jackson ignores an unknown property. Nothing reads any of them; the GraphQL
     * path passes null.
     */
    public record IcebergOptions(
            @Null(message = RetiredIcebergOptions.WRITE_MODE_RETIRED) String writeMode,
            @Null(message = RetiredIcebergOptions.PRIMARY_KEY_RETIRED) String primaryKey,
            @Null(message = RetiredIcebergOptions.SINK_WRITE_MODE_RETIRED) String sinkWriteMode,
            @Null(message = RetiredIcebergOptions.FORCE_APPEND_ONLY_RETIRED) Boolean forceAppendOnly,
            @Null(message = RetiredIcebergOptions.IS_EXACTLY_ONCE_RETIRED) Boolean isExactlyOnce,
            @Null(message = RetiredIcebergOptions.COMMIT_CHECKPOINT_INTERVAL_RETIRED) Integer commitCheckpointInterval,
            @Null(message = RetiredIcebergOptions.COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB_RETIRED) Integer commitCheckpointSizeThresholdMb,
            @Null(message = RetiredIcebergOptions.COMMIT_RETRY_NUM_RETIRED) Integer commitRetryNum,
            Boolean createTableIfNotExists,
            String partitionBy,
            Boolean autoSchemaChange
    ) {
        /** The options a GraphQL start carries: its schema has no field for a retired one, so every retired component is null. */
        public static IcebergOptions of(Boolean createTableIfNotExists, String partitionBy, Boolean autoSchemaChange) {
            return new IcebergOptions(null, null, null, null, null, null, null, null,
                    createTableIfNotExists, partitionBy, autoSchemaChange);
        }
    }

    public record PartitioningOptions(
            @Pattern(regexp = PartitioningOptions.STRATEGY_PATTERN, message = PartitioningOptions.STRATEGY_INVALID) String strategy,
            @NotEmpty(message = PartitioningOptions.COLUMNS_EMPTY)
            List<@Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,62}$", message = "partitioning column is invalid") String> columns
    ) {
        /** The strategies a PARTITION BY clause takes; the strategy is written into the DDL as given. */
        public static final String STRATEGY_PATTERN = "^(RANGE|LIST|HASH)$";
        public static final String STRATEGY_INVALID = "partitioning.strategy is invalid";
        public static final String COLUMNS_EMPTY = "partitioning.columns must not be empty";

        /** The bean-validation rules above, for a way in that bean validation does not guard; a null strategy is refused too. */
        public void requireValid() {
            if (strategy == null || !strategy.matches(STRATEGY_PATTERN)) {
                throw new RequestRefusedException(STRATEGY_INVALID + ": it must be RANGE, LIST or HASH");
            }
            if (columns == null || columns.isEmpty()) {
                throw new RequestRefusedException(COLUMNS_EMPTY);
            }
            for (String column : columns) {
                try {
                    SqlIdentifiers.requireValidIdentifier(column, "partitioning column");
                } catch (IllegalArgumentException invalid) {
                    throw new RequestRefusedException(OneLine.of("partitioning column '" + column
                            + "' is invalid: a column is named by letters, digits and underscores"));
                }
            }
        }
    }
}
