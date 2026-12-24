// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** An unknown aggregator is refused on a new write; only an absent one means "auto". */
class MeasureAggTypeRequireTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void absentMeansAutoAndKnownNamesParseCaseInsensitively() {
        assertThat(MeasureAggType.require(null)).isEqualTo(Optional.empty());
        assertThat(MeasureAggType.require("  ")).isEqualTo(Optional.empty());
        assertThat(MeasureAggType.require(" sum ")).contains(MeasureAggType.SUM);
        for (MeasureAggType t : MeasureAggType.values()) {
            assertThat(MeasureAggType.require(t.name())).contains(t);
        }
    }

    @Test
    void anUnknownNameIsRefusedAndTheMessageListsTheAllowedOnes() {
        assertThatThrownBy(() -> MeasureAggType.require("SUMM"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SUMM").hasMessageContaining("COUNT_DISTINCT");
    }

    @Test
    void theColumnFactoryRefusesAnUnknownAggType() {
        assertThatThrownBy(() -> MeasureAggColumn.of(Set.of("d"), "SUMM"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("SUMM");
        assertThat(MeasureAggColumn.of(Set.of("d"), "avg").aggType()).isEqualTo(MeasureAggType.AVG);
        assertThat(MeasureAggColumn.of(Set.of("d"), null).aggType()).isNull();
    }

    @Test
    void theJsonFormRefusesAnUnknownAggTypeAndKeepsTheLegacyForms() throws Exception {
        assertThatThrownBy(() -> MAPPER.readValue("{\"dimensions\":[\"d\"],\"aggType\":\"SUMM\"}", MeasureAggColumn.class))
                .hasMessageContaining("SUMM");
        assertThat(MAPPER.readValue("{\"dimensions\":[\"d\"],\"aggType\":\"MAX\"}", MeasureAggColumn.class).aggType())
                .isEqualTo(MeasureAggType.MAX);
        assertThat(MAPPER.readValue("{\"dimensions\":[\"d\"],\"aggType\":null}", MeasureAggColumn.class).aggType()).isNull();
        assertThat(MAPPER.readValue("[\"d\"]", MeasureAggColumn.class).aggType()).isNull();
    }
}
