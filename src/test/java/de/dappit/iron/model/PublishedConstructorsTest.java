// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;

import de.dappit.iron.api.TimeAggregationRequest;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * A constructor that is released cannot be taken back within a major version, so the large records offer the one that takes every component
 * and a shorter one only where a program uses it. A component that is added brings a new longest form, and the one before it stays.
 */
class PublishedConstructorsTest {

    @Test
    void theLargeRecordsOfferTheseConstructorsAndNoOther() {
        assertThat(parameters(AppSettings.class)).containsExactly(50);
        assertThat(parameters(S3StorageConfig.class)).containsExactly(7, 14);
        assertThat(parameters(TimeAggregationRequest.class)).containsExactly(9, 11);
    }

    @Test
    void theShortFormOfAStoreIsOneWithAStaticKeyPairOnTheMeshTrust() {
        S3StorageConfig store = new S3StorageConfig("https://store.example.test", "eu-central-1", "key", "secret", "true", "s3", null);

        assertThat(store).isEqualTo(new S3StorageConfig("https://store.example.test", "eu-central-1", "key", "secret", "true", "s3", null,
                null, null, null, null, null, null, HopTrust.MESH));
        assertThat(store.stsMode()).isFalse();
    }

    private static int[] parameters(Class<?> record) {
        return Arrays.stream(record.getConstructors()).mapToInt(Constructor::getParameterCount).sorted().toArray();
    }
}
