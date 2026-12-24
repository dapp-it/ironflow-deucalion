// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** V5 — the "use as partition" flag on the global time-dimension config + back-compat construction. */
class TimeDimensionConfigTest {

    @Test
    void partitionDimensionFlagIsHonoured() {
        TimeDimensionConfig c = new TimeDimensionConfig("public", "time_dimension", "id",
                Set.of("month", "halfyear", "year"), Set.of("month"), Set.of("halfyear"));
        assertTrue(c.isPartitionDimension("halfyear"));
        assertFalse(c.isPartitionDimension("month"));
        assertFalse(c.isPartitionDimension(null));
    }

    @Test
    void backCompatCtorHasNoPartitionDimensions() {
        TimeDimensionConfig c = new TimeDimensionConfig("public", "time_dimension", "id",
                Set.of("month"), Set.of("month"));
        assertEquals(Set.of(), c.partitionDimensionColumns());
        assertFalse(c.isPartitionDimension("month"));
    }
}
