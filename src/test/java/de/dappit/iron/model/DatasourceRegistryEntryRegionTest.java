// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Region awareness — the DECLARATIVE step, and the promise that comes with it.
 *
 * <p>Region is additive: an entry written before the field existed carries none, and every such entry must
 * behave exactly as it did before. That is the whole safety argument for shipping this ahead of the
 * fail-closed tenant→region guard, so it is pinned here rather than assumed.
 */
class DatasourceRegistryEntryRegionTest {

    @Test
    void anEntryWithNoRegionIsUNPINNED_neverNullToTheCaller() {
        // callers get a word, not a null — a null region is exactly how a residency check silently passes
        DatasourceRegistryEntry legacy = new DatasourceRegistryEntry("POSTGRESQL", "jdbc:...", "u", "p");
        assertThat(legacy.region()).isNull();
        assertThat(legacy.regionOrUnpinned()).isEqualTo(DatasourceRegistryEntry.UNPINNED);

        // blank is the same as absent — an operator who clears the field has unpinned it, not pinned it to ""
        assertThat(new DatasourceRegistryEntry("POSTGRESQL", "u", "n", "p", null, null, null, "  ")
                .regionOrUnpinned()).isEqualTo(DatasourceRegistryEntry.UNPINNED);
    }

    @Test
    void aPinnedRegionIsCarriedVerbatim() {
        DatasourceRegistryEntry pinned =
                new DatasourceRegistryEntry("POSTGRESQL", "jdbc:...", "u", "p", null, null, null, "eu-central-1");
        assertThat(pinned.region()).isEqualTo("eu-central-1");
        assertThat(pinned.regionOrUnpinned()).isEqualTo("eu-central-1");
    }

    @Test
    void aCatalogCarriesTheSameRegionSemantics() {
        // The rule covers BOTH registry entry kinds; a catalog's metadata location is as residency-relevant
        // as the data it points at, and the unpinned default must behave identically
        CatalogConfig unpinned = new CatalogConfig("rest", "https://polaris", "cat", "s3://w",
                null, null, null, null, null, null, null, null, null, null, null, "s3-1");
        assertThat(unpinned.region()).isNull();
        assertThat(unpinned.regionOrUnpinned()).isEqualTo(DatasourceRegistryEntry.UNPINNED);

        CatalogConfig pinned = new CatalogConfig("rest", "https://polaris", "cat", "s3://w",
                null, null, null, null, null, null, null, null, null, null, null, "s3-1", "eu-central-1");
        assertThat(pinned.regionOrUnpinned()).isEqualTo("eu-central-1");
    }

    @Test
    void everyPreRegionConstructorStillCompilesAndLeavesTheEntryUNPINNED() {
        // the 4-, 6- and 7-arg shapes are what ~35 call sites across the repo use; region must not have
        // become a required argument for any of them
        assertThat(new DatasourceRegistryEntry("POSTGRESQL", "u", "n", "p").region()).isNull();
        assertThat(new DatasourceRegistryEntry("POSTGRESQL", "u", "n", "p", "cat", "iceberg").region()).isNull();
        assertThat(new DatasourceRegistryEntry("POSTGRESQL", "u", "n", "p", "cat", "iceberg", null).region())
                .isNull();
    }
}
