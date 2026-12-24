// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.api.IngestionStartRequest.IcebergOptions;
import de.dappit.iron.api.IngestionStartRequest.PartitioningOptions;
import de.dappit.iron.api.IngestionStartRequest.TargetOptions;
import de.dappit.iron.api.dto.IngestionStartInputDto.IcebergOptionsDto;
import de.dappit.iron.api.dto.IngestionStartInputDto.PartitioningOptionsDto;
import de.dappit.iron.api.dto.IngestionStartInputDto.TargetOptionsDto;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.TablePartitioning;
import de.dappit.iron.model.TargetTableOptions;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The one mapping from a job's target options to what its tables are written with, the checks it makes before it
 * maps, and the one shape the options travel in, to which the GraphQL input is mapped.
 */
class TargetOptionsMappingTest {

    private static final IcebergOptions ICEBERG =
            IcebergOptions.of(true, "created_at", false);

    private static TargetOptions options(PartitioningOptions partitioning) {
        return new TargetOptions(false, false, partitioning, false, false, true, ICEBERG);
    }

    @Test
    void noOptionsAreTheDefaults() {
        assertThat(TargetOptions.tableOptions(null, true)).isEqualTo(TargetTableOptions.defaults());
        assertThat(TargetOptions.tableOptions(new TargetOptions(null, null, null, null, null, null, null), true))
                .as("an unset flag takes its default").isEqualTo(TargetTableOptions.defaults());
    }

    @Test
    void everyOptionGivenIsWhatTheTableIsWrittenWith() {
        TargetTableOptions written = options(new PartitioningOptions("RANGE", List.of("created_at"))).toTableOptions(true);

        assertThat(written.createTableIfMissing()).isFalse();
        assertThat(written.addMissingColumns()).isFalse();
        assertThat(written.partitioning()).isEqualTo(new TablePartitioning("RANGE", List.of("created_at")));
        assertThat(written.mirrorPrimaryKey()).isFalse();
        assertThat(written.mirrorForeignKeys()).isFalse();
        assertThat(written.strictConstraintMirroring()).isTrue();
        assertThat(written.icebergPartitionBy()).isEqualTo("created_at");
        assertThat(written.icebergOptions().createTableIfNotExists()).isEqualTo("true");
        assertThat(written.icebergOptions().autoSchemaChange()).isEqualTo("false");
        assertThat(written.executionPolicy()).as("the caller applies the job's or the table's").isEqualTo(
                ExecutionPolicy.TRUNCATE_THEN_INSERT);
    }

    @Test
    void withPartitioningSwitchedOffBothPartitionRequestsAreDropped_theRestIsKept() {
        TargetTableOptions written = options(new PartitioningOptions("HASH", List.of("id"))).toTableOptions(false);

        assertThat(written.partitioning()).isNull();
        assertThat(written.icebergPartitionBy()).isNull();
        assertThat(written.icebergOptions().createTableIfNotExists()).isEqualTo("true");
        assertThat(written.icebergOptions().autoSchemaChange()).isEqualTo("false");
        assertThat(written.createTableIfMissing()).isFalse();
    }

    @Test
    void aStrategyNoPartitionByTakesIsRefusedByName_whateverTheSetting() {
        for (String strategy : new String[] {"RANGE (id); DROP TABLE sales.orders; --", "range", "", null}) {
            TargetOptions injected = options(new PartitioningOptions(strategy, List.of("id")));
            assertThatThrownBy(injected::requireValid).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith(PartitioningOptions.STRATEGY_INVALID);
            assertThatThrownBy(() -> injected.toTableOptions(false)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith(PartitioningOptions.STRATEGY_INVALID);
        }
    }

    @Test
    void aPartitioningWithNoColumnOrAnInvalidOneIsRefusedByName() {
        assertThatThrownBy(() -> options(new PartitioningOptions("LIST", List.of())).requireValid())
                .isInstanceOf(IllegalArgumentException.class).hasMessage(PartitioningOptions.COLUMNS_EMPTY);
        assertThatThrownBy(() -> options(new PartitioningOptions("LIST", null)).requireValid())
                .isInstanceOf(IllegalArgumentException.class).hasMessage(PartitioningOptions.COLUMNS_EMPTY);
        assertThatThrownBy(() -> options(new PartitioningOptions("LIST", List.of("id\"); --"))).requireValid())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("partitioning column");
    }

    @Test
    void theGraphqlInputMapsToTheOneShape() {
        TargetOptionsDto input = new TargetOptionsDto(false, false, new PartitioningOptionsDto("RANGE", List.of("created_at")),
                false, false, true, new IcebergOptionsDto(true, "created_at", false));

        assertThat(input.toRequest()).isEqualTo(options(new PartitioningOptions("RANGE", List.of("created_at"))));
    }
}
