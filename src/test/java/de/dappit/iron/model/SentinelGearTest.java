// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The refusal of a direct connection to a datasource reached through a gear, and what it must not repeat. */
class SentinelGearTest {

    @Test
    void anEntryWithoutAGearPasses_everyShapeBeforeTheFieldsIncluded() {
        DatasourceRegistryEntry direct = new DatasourceRegistryEntry("POSTGRESQL", "jdbc:postgresql://db/x", "u", "p");

        assertThat(direct.namesGear()).isFalse();
        assertThat(new DatasourceRegistryEntry("STARROCKS", "jdbc:mysql://sr:9030/x", "u", "p", null, null, null, null,
                List.of("be-1")).namesGear()).isFalse();
        assertThatCode(() -> {
            SentinelGear.requireDirect("x", direct);
            SentinelGear.requireDirect("x", (DatasourceRegistryEntry) null);
            SentinelGear.requireDirect("x", Map.of("url", "jdbc:postgresql://db/x"));
            SentinelGear.requireDirect("x", (Map<String, ?>) null);
        }).doesNotThrowAnyException();
    }

    @Test
    void aRawRecordNamingAGearOrARouteIsRefused_blankOnesToo_andAValueThatIsNoIdIsNotRepeated() {
        assertThatThrownBy(() -> SentinelGear.requireDirect("app-db", Map.of("via", "acme-gear", "route", "app")))
                .isInstanceOf(SentinelGear.Required.class)
                .hasMessageStartingWith("SENTINEL_GEAR_REQUIRED").hasMessageContaining("'app-db'")
                .hasMessageContaining("'acme-gear'");
        for (Map<String, String> data : List.of(Map.of("via", ""), Map.of("route", ""), Map.of("route", "app"),
                Map.of("via", "jdbc:postgresql://db/x?password=hunter2"))) {
            assertThatThrownBy(() -> SentinelGear.requireDirect("app-db", new HashMap<>(data))).as(data.keySet().toString())
                    .isInstanceOf(SentinelGear.Required.class).hasMessageContaining("'app-db'")
                    .message().doesNotContain("jdbc:").doesNotContain("hunter2");
        }
    }

    @Test
    void theRefusalIsFoundUnderItsWrappers_andNothingElseIs() {
        DatasourceRegistryEntry gear = new DatasourceRegistryEntry("POSTGRESQL", null, null, null, null, null, null, null,
                List.of(), "acme-gear", "orders");
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(() -> SentinelGear.requireDirect("x", gear));

        assertThat(SentinelGear.in(new IllegalStateException("load", new RuntimeException(refused)))).isSameAs(refused);
        assertThat(SentinelGear.in(new IllegalArgumentException("SENTINEL_GEAR_REQUIRED"))).isNull();
        assertThat(SentinelGear.in(null)).isNull();
    }
}
