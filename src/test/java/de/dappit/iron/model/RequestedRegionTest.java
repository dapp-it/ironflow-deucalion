// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * {@code DatasourceRegistryEntry.requestedRegion}, the ONE resolver every upsert door calls
 * (GraphQL and REST). Before it a region could only be pinned by writing the
 * Vault secret by hand; this is the product path, and its three-way answer is the residency guard's fail
 * direction, so each arm is pinned separately.
 */
class RequestedRegionTest {

    @Test
    void sayingNothingIsNull_soTheWriterKeepsAnExistingPin() {
        // The writer treats null as "no statement about residency" and preserves the stored pin — a
        // password rotation must not unpin an entry. Blank is the same statement typed differently.
        assertThat(DatasourceRegistryEntry.requestedRegion(null)).isNull();
        assertThat(DatasourceRegistryEntry.requestedRegion("")).isNull();
        assertThat(DatasourceRegistryEntry.requestedRegion("   ")).isNull();
    }

    @Test
    void unpinnedStaysLITERAL_becauseNullWouldQuietlyPreserveThePinBeingCleared() {
        // The deliberate-clear path. Normalised to null it would be indistinguishable from "said
        // nothing" at the writer, and the one way to unpin an entry through the product would silently
        // not work — while returning success.
        assertThat(DatasourceRegistryEntry.requestedRegion("unpinned"))
                .isEqualTo(DatasourceRegistryEntry.UNPINNED);
        assertThat(DatasourceRegistryEntry.requestedRegion("UNPINNED"))
                .isEqualTo(DatasourceRegistryEntry.UNPINNED);
    }

    @Test
    void aRegionIsLowerCasedToItsOneForm() {
        // One rule for whoever stores a region and whoever builds a name from it, so EU-Central-1 and eu-central-1 must not be two different pins.
        assertThat(DatasourceRegistryEntry.requestedRegion("EU-Central-1")).isEqualTo("eu-central-1");
        assertThat(DatasourceRegistryEntry.requestedRegion(" eu-central-1 ")).isEqualTo("eu-central-1");
    }

    @Test
    void anUnsafeValueIsRefusedAtTheDoorWithTheReason() {
        // At upsert time, where the caller can fix it, instead of where somebody first builds a name from it.
        for (String unsafe : new String[] {"eu/central#1", "eu central", "-eu", "eu-", "eu.central"}) {
            assertThatThrownBy(() -> DatasourceRegistryEntry.requestedRegion(unsafe)).as(unsafe)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("'" + unsafe + "' cannot be the name of a region");
        }
        // The reserved marks stay reserved: with one inside, a name built from a region could be read as ANOTHER region's.
        for (String marked : new String[] {"x-r-y", "a-t-b", "x-r", "x-t", "X-T"}) {
            assertThatThrownBy(() -> DatasourceRegistryEntry.requestedRegion(marked)).as(marked)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("region '" + marked + "' holds a reserved mark");
        }
    }
}
