// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Time-dimension selection on a named aggregation picks FACT TABLES, not GROUP BY columns.
 *
 * <p>The grain is encoded in the result name ({@code tbl_<t>_<identifier>_<grain>}). If deselecting a
 * grain merely dropped {@code id_<grain>} from the GROUP BY, the run would roll the result up ACROSS
 * that grain and still name the table after it — a {@code …_halfyear} table holding one row per
 * identifier, summed over every half-year. Selecting fact tables keeps name ≡ grain by construction.
 */
class DimensionAggregationGrainScopeTest {

    private static DimensionAggregation agg(Set<String> timeDimensions) {
        return new DimensionAggregation("country", Set.of("country"), Map.of(), Set.of(), Map.of(), timeDimensions);
    }

    @Test
    void noSelectionRunsAgainstEveryGrain() {
        DimensionAggregation a = agg(Set.of());
        assertThat(a.runsAgainstGrain("halfyear")).isTrue();
        assertThat(a.runsAgainstGrain("year")).isTrue();
        assertThat(a.runsAgainstGrain("quarter")).isTrue();
    }

    @Test
    void aSelectionRestrictsToTheChosenGrains() {
        DimensionAggregation a = agg(Set.of("halfyear", "quarter"));
        assertThat(a.runsAgainstGrain("halfyear")).isTrue();
        assertThat(a.runsAgainstGrain("quarter")).isTrue();
        assertThat(a.runsAgainstGrain("year")).isFalse();
    }

    @Test
    void theUngrainedBaseFactIsAlwaysInScope() {
        // The base fact carries no grain suffix, so a grain selection cannot exclude it — otherwise a
        // config scoped to "halfyear" would stop aggregating the plain fact table entirely.
        DimensionAggregation a = agg(Set.of("halfyear"));
        assertThat(a.runsAgainstGrain(null)).isTrue();
        assertThat(a.runsAgainstGrain("")).isTrue();
    }

    @Test
    void grainMatchingIsCaseInsensitive() {
        assertThat(agg(Set.of("HalfYear")).runsAgainstGrain("halfyear")).isTrue();
        assertThat(agg(Set.of("halfyear")).runsAgainstGrain("HALFYEAR")).isTrue();
    }

    @Test
    void backCompatConstructorLeavesEveryGrainInScope() {
        DimensionAggregation legacy = new DimensionAggregation("country", Set.of("country"), Map.of());
        assertThat(legacy.timeDimensions()).isEmpty();
        assertThat(legacy.runsAgainstGrain("halfyear")).isTrue();
    }

    @Test
    void factTablePatternDefaultsToEveryDiscoveredFact() {
        DimensionAggConfig legacy = new DimensionAggConfig(
                "ref", "places", "id", "place_id", Set.of("country"), java.util.List.of(), java.util.List.of());
        assertThat(legacy.factTablePattern()).isNull();
    }
}
