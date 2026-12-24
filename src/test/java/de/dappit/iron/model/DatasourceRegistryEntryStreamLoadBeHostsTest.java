// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The StarRocks BE hosts a Stream Load may follow the FE's redirect to are DECLARED on the datasource's
 * registry entry ({@code streamLoadBeHosts}) and carried to its JDBC endpoint, never guessed: absent is none (the FE's
 * host only), and a member that is no host is refused, never dropped or repaired.
 */
class DatasourceRegistryEntryStreamLoadBeHostsTest {

    @Test
    void anEntryOrEndpointThatDeclaresNoBeHostHasNone_neverNull() {
        assertThat(new DatasourceRegistryEntry("STARROCKS", "jdbc:mysql://fe:9030/x", "u", "p").streamLoadBeHosts())
                .isEmpty();
        assertThat(new DatasourceRegistryEntry("STARROCKS", "jdbc:mysql://fe:9030/x", "u", "p", null, null, null, null,
                null).streamLoadBeHosts()).isEmpty();
        assertThat(new JdbcEndpoint("jdbc:mysql://fe:9030/x", "u", "p").streamLoadBeHosts()).isEmpty();
        assertThat(new JdbcEndpoint("jdbc:mysql://fe:9030/x", "u", "p", null).streamLoadBeHosts()).isEmpty();
        assertThat(DatasourceRegistryEntry.streamLoadBeHosts(null)).isEmpty();
        assertThat(DatasourceRegistryEntry.streamLoadBeHosts("  ")).isEmpty();
    }

    @Test
    void theDeclaredValueIsACommaSeparatedListOfHosts_inItsOrder_eachTrimmed() {
        assertThat(DatasourceRegistryEntry.streamLoadBeHosts("be-2.example, 10.0.0.7 ,[2001:db8::9]"))
                .containsExactly("be-2.example", "10.0.0.7", "[2001:db8::9]");
        assertThat(DatasourceRegistryEntry.STREAM_LOAD_BE_HOSTS_KEY).isEqualTo("streamLoadBeHosts");
    }

    @Test
    void aMemberThatIsNoHostIsRefusedNamingTheKey_neverEchoingTheValue() {
        for (String declared : new String[] {"be-2.example,,be-3.example", "be-2.example,", "be-2.example:8040",
                "https://be-2.example", "be 2", "2001:db8::9", "be-2.example/x"}) {
            assertThatThrownBy(() -> DatasourceRegistryEntry.streamLoadBeHosts(declared)).as(declared)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("streamLoadBeHosts")
                    .hasMessageNotContaining(declared);
        }
        assertThatThrownBy(() -> new DatasourceRegistryEntry("STARROCKS", "jdbc:mysql://fe:9030/x", "u", "p", null,
                null, null, null, List.of("be-2.example:8040")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("streamLoadBeHosts");
    }

    /** Java's HTTP client cannot dial a name with an underscore, so it is refused here, not at the first load. */
    @Test
    void aBeHostWithAnUnderscoreIsRefusedNamingTheUnderscore_neverEchoingTheValue() {
        assertThatThrownBy(() -> DatasourceRegistryEntry.streamLoadBeHosts("be-2.example,starrocks_be_1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("streamLoadBeHosts").hasMessageContaining("underscore")
                .hasMessageNotContaining("starrocks_be_1");
        assertThatThrownBy(() -> new DatasourceRegistryEntry("STARROCKS", "jdbc:mysql://fe:9030/x", "u", "p", null,
                null, null, null, List.of("starrocks_be_1")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("underscore")
                .hasMessageNotContaining("starrocks_be_1");
        assertThatThrownBy(() -> DatasourceRegistryEntry.streamLoadBeHosts("be-2:8040")).as("a port is its own mistake")
                .hasMessageNotContaining("underscore");
    }
}
