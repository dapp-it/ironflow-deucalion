// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.api.IngestionStartRequest.IcebergOptions;
import de.dappit.iron.api.IngestionStartRequest.PartitioningOptions;
import de.dappit.iron.api.IngestionStartRequest.TargetOptions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What a job's row keeps of its target options is what a relaunch gets back, or a named error. */
class StoredTargetOptionsTest {

    @Test
    void everyOptionComesBackAsItWasSent() {
        TargetOptions all = new TargetOptions(false, true, new PartitioningOptions("RANGE", List.of("created_at", "region")),
                false, true, true, IcebergOptions.of(true, "created_at", false));

        assertThat(StoredTargetOptions.fromJson(StoredTargetOptions.toJson(all))).isEqualTo(all);
    }

    /** An option the start left out stays "not said": it is the default's to answer at every run, never a stored false. */
    @Test
    void anOptionNotSaidIsNotStored() {
        TargetOptions one = new TargetOptions(null, false, null, null, null, null, null);

        assertThat(StoredTargetOptions.toJson(one)).isEqualTo("{\"addMissingColumns\":false}");
        assertThat(StoredTargetOptions.fromJson("{\"addMissingColumns\":false}")).isEqualTo(one);
    }

    @Test
    void aLaunchWithoutOptions_andARowOlderThanTheColumn_areNull() {
        assertThat(StoredTargetOptions.toJson(null)).isNull();
        assertThat(StoredTargetOptions.fromJson(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "null", "[]", "{\"partitioning\":", "{} {}",
            "{\"optionOfANewerVersion\":true}",
            "{\"createTableIfMissing\":\"\"}", "{\"createTableIfMissing\":0}",
            "{\"partitioning\":{\"strategy\":\"RANGE (a); DROP TABLE x\",\"columns\":[\"a\"]}}",
            "{\"partitioning\":{\"strategy\":\"RANGE\",\"columns\":[]}}"})
    void whatCannotBeReadIsAnErrorWithAName_neverTheDefaults(String stored) {
        assertThatThrownBy(() -> StoredTargetOptions.fromJson(stored)).isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("the stored target options cannot be read: ");
    }
}
