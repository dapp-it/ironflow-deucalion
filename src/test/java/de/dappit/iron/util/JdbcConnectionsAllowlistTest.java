// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.JdbcEndpoint;
import de.dappit.iron.model.JdbcHostAllowlist;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Where a blocking connection opens: {@link JdbcConnections} judges the url it is handed by the driver parameter
 * allowlist before {@code DriverManager} sees it. The registry already judged the entry, but the url reaching here
 * may have been rewritten since (a request's database spliced into the path), and a parameter that arrives that way
 * must not reach the driver either.
 */
class JdbcConnectionsAllowlistTest {

    @Test
    void anEndpointWhoseUrlCarriesAParameterOffTheAllowlistNeverReachesTheDriver() {
        JdbcEndpoint injected = new JdbcEndpoint(
                "jdbc:mysql://127.0.0.1:1/x?allowLoadLocalInfile=true&useSSL=false", "u", "p");

        assertThatThrownBy(() -> JdbcConnections.open(injected))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("JDBC url is refused: ")
                .hasMessageContaining("'allowLoadLocalInfile'");
        assertThatThrownBy(() -> JdbcConnections.open(
                "jdbc:postgresql://127.0.0.1:1/x?sslfactory=org.example.Evil&sslfactoryarg=http://x.example/a",
                "u", "p"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'sslfactory'")
                .message().doesNotContain("org.example.Evil").doesNotContain("x.example");
    }

    /**
     * The url's host and port are judged against the JDBC host allowlist this process installed, before the driver
     * sees the url — off the list, with no list declared, and with no list installed at all, nothing is opened.
     */
    @Test
    void anEndpointOffTheInstalledHostAllowlistNeverReachesTheDriver() {
        JdbcEndpoint elsewhere = new JdbcEndpoint("jdbc:postgresql://127.0.0.1:1/x", "u", "p");

        assertThatThrownBy(() -> JdbcConnections.open(elsewhere))
                .as("this process installed no allowlist: could not be checked, nothing admitted")
                .isInstanceOf(JdbcHostAllowlist.Unverifiable.class);
        try (JdbcHostAllowlist.Installation declared = JdbcHostAllowlist.install(
                JdbcHostAllowlist.declared(List.of(JdbcHostAllowlist.HostPort.parse("source-db:5432"))))) {
            assertThatThrownBy(() -> JdbcConnections.open(elsewhere))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class)
                    .hasMessage("JDBC host is refused: '127.0.0.1:1' is not on the JDBC host allowlist (an admin adds it"
                            + " with egress:jdbc-hosts:manage)");
            assertThatThrownBy(() -> JdbcConnections.open("jdbc:mysql://127.0.0.1:1/x", "u", "p"))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("'127.0.0.1:1'");
        }
        try (JdbcHostAllowlist.Installation unset = JdbcHostAllowlist.install(Optional::empty)) {
            assertThatThrownBy(() -> JdbcConnections.open(elsewhere))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("allowlist is not set");
        }
    }

    @Test
    void anEndpointOnTheInstalledHostAllowlistReachesTheDriver() {
        try (JdbcHostAllowlist.Installation declared = JdbcHostAllowlist.install(
                JdbcHostAllowlist.declared(List.of(JdbcHostAllowlist.HostPort.parse("127.0.0.1:1"))))) {
            assertThatThrownBy(() -> JdbcConnections.open(new JdbcEndpoint("jdbc:postgresql://127.0.0.1:1/x", "u", "p")))
                    .as("admitted: pgJDBC itself tries port 1 and fails to connect")
                    .isInstanceOf(SQLException.class);
        }
    }

    /**
     * An opening handed its registry's source is judged against THAT source, never the installed one —
     * which an opening during startup may precede. Each case installs a list that answers the other way.
     */
    @Test
    void anOpeningHandedItsSource_isJudgedAgainstThatSource_neverTheInstalledOne() {
        String url = "jdbc:postgresql://127.0.0.1:1/x";
        JdbcHostAllowlist.Source admits =
                JdbcHostAllowlist.declared(List.of(JdbcHostAllowlist.HostPort.parse("127.0.0.1:1")));
        try (JdbcHostAllowlist.Installation unset = JdbcHostAllowlist.install(Optional::empty)) {
            assertThatThrownBy(() -> JdbcConnections.open(url, "u", "p", admits))
                    .as("admitted by its source although the installed list is unset: pgJDBC itself tries port 1")
                    .isInstanceOf(SQLException.class);
        }
        try (JdbcHostAllowlist.Installation admitting = JdbcHostAllowlist.install(admits)) {
            assertThatThrownBy(() -> JdbcConnections.open(url, "u", "p",
                    JdbcHostAllowlist.declared(List.of(JdbcHostAllowlist.HostPort.parse("source-db:5432")))))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class)
                    .hasMessageContaining("'127.0.0.1:1' is not on the JDBC host allowlist");
            assertThatThrownBy(() -> JdbcConnections.open(url, "u", "p", Optional::empty))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("allowlist is not set");
            assertThatThrownBy(() -> JdbcConnections.open(url, "u", "p", () -> {
                throw new IllegalStateException("vault: connection refused");
            })).isInstanceOf(JdbcHostAllowlist.Unverifiable.class).hasMessageContaining("could not be checked");
            assertThatThrownBy(() -> JdbcConnections.open(url, "u", "p", null))
                    .isInstanceOf(JdbcHostAllowlist.Unverifiable.class);
            assertThatThrownBy(() -> JdbcConnections.open(url + "?socketFactory=org.example.Evil", "u", "p", admits))
                    .as("the driver parameter allowlist still judges first")
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'socketFactory'");
        }
    }
}
