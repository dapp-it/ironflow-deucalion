// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.JdbcUrlAllowlist.Driver;
import com.mysql.cj.conf.ConnectionUrl;
import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.jdbc.JdbcPropertySetImpl;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.postgresql.PGProperty;

/**
 * The allowlist held against the drivers the product ships (pgJDBC 42.7, Connector/J 9), each url read by the
 * DRIVER's own parser — the method of a service that runs SQL from such an entry: a repeated key, a case
 * variant, an encoding or a host-level property means exactly what it means to the driver.
 * <ul>
 *   <li>every url the allowlist admits hands its driver the url's structure and allowlisted parameters, nothing
 *       else;</li>
 *   <li>on every url it admits, the driver's EFFECTIVE properties hold the session rules such a
 *       service relies on: LOCAL
 *       INFILE off in all three of its forms, one statement per call, the reset never a no-op, no class or file
 *       named;</li>
 *   <li>the smuggling forms the allowlist refuses are REAL for these drivers: each one enables what its name says.</li>
 * </ul>
 */
class JdbcUrlAllowlistDriverParseTest {

    /** What pgJDBC's parser makes of the url's own structure. */
    private static final Set<String> PG_STRUCTURE = Set.of("PGHOST", "PGPORT", "PGDBNAME");

    /** What Connector/J's parser makes of the url's own structure. */
    private static final Set<String> MYSQL_STRUCTURE = Set.of("host", "port", "dbname");

    @Test
    void everyAdmittedUrlHandsItsDriverItsStructureAndAllowlistedParametersOnly() throws Exception {
        for (String url : admitted()) {
            if (url.startsWith(Driver.POSTGRESQL.prefix())) {
                Properties read = org.postgresql.Driver.parseURL(url, null);
                assertThat(read).as(url).isNotNull();
                assertThat(allowed(PG_STRUCTURE, Driver.POSTGRESQL)).as(url).containsAll(read.stringPropertyNames());
            } else {
                ConnectionUrl read = ConnectionUrl.getConnectionUrlInstance(url, null);
                assertThat(read.getType()).as(url).isEqualTo(ConnectionUrl.Type.SINGLE_CONNECTION);
                assertThat(read.getHostsList()).as(url).hasSize(1);
                assertThat(allowed(MYSQL_STRUCTURE, Driver.MYSQL)).as(url)
                        .containsAll(read.getMainHost().exposeAsProperties().stringPropertyNames());
            }
        }
    }

    @Test
    void onEveryAdmittedUrlTheDriversEffectivePropertiesHoldTheExecutorsSessionRules() throws Exception {
        for (String url : admitted()) {
            if (url.startsWith(Driver.POSTGRESQL.prefix())) {
                Properties p = org.postgresql.Driver.parseURL(url, null);
                assertThat(PGProperty.PREFER_QUERY_MODE.getOrDefault(p)).as(url).isEqualTo("extended");
                assertThat(PGProperty.SSL_FACTORY.getOrDefault(p)).as(url).isEqualTo("org.postgresql.ssl.LibPQFactory");
                for (PGProperty named : List.of(PGProperty.SOCKET_FACTORY, PGProperty.SOCKET_FACTORY_ARG,
                        PGProperty.SSL_FACTORY_ARG, PGProperty.SSL_HOSTNAME_VERIFIER, PGProperty.SSL_PASSWORD_CALLBACK,
                        PGProperty.AUTHENTICATION_PLUGIN_CLASS_NAME, PGProperty.SSL_ROOT_CERT, PGProperty.SSL_CERT,
                        PGProperty.SSL_KEY, PGProperty.SERVICE, PGProperty.OPTIONS)) {
                    assertThat(named.getOrDefault(p)).as("%s %s", url, named.getName()).isNull();
                }
            } else {
                JdbcPropertySetImpl p = effective(url);
                assertThat(p.getBooleanProperty(PropertyKey.allowLoadLocalInfile).getValue()).as(url).isFalse();
                assertThat(p.getBooleanProperty(PropertyKey.allowUrlInLocalInfile).getValue()).as(url).isFalse();
                assertThat(p.getStringProperty(PropertyKey.allowLoadLocalInfileInPath).getValue()).as(url).isNull();
                assertThat(p.getBooleanProperty(PropertyKey.allowMultiQueries).getValue()).as(url).isFalse();
                assertThat(p.getBooleanProperty(PropertyKey.paranoid).getValue()).as(url).isFalse();
                for (PropertyKey named : List.of(PropertyKey.queryInterceptors, PropertyKey.propertiesTransform,
                        PropertyKey.connectionLifecycleInterceptors, PropertyKey.exceptionInterceptors,
                        PropertyKey.serverRSAPublicKeyFile, PropertyKey.trustCertificateKeyStoreUrl,
                        PropertyKey.clientCertificateKeyStoreUrl, PropertyKey.sessionVariables)) {
                    assertThat(p.getStringProperty(named).getValue()).as("%s %s", url, named.getKeyName()).isNull();
                }
                assertThat(p.getStringProperty(PropertyKey.socketFactory).getValue()).as(url)
                        .isEqualTo(new JdbcPropertySetImpl().getStringProperty(PropertyKey.socketFactory).getValue());
            }
        }
    }

    @Test
    void theFormsTheAllowlistRefusesAreRealForConnectorJ() {
        for (String url : List.of(
                "jdbc:mysql://dbhost:3306/x?%61llowLoadLocalInfile=true",
                "jdbc:mysql://dbhost:3306/x? allowLoadLocalInfile =true",
                "jdbc:mysql://dbhost:3306/x?allowLoadLocalInfile=yes",
                "jdbc:mysql://dbhost:3306/x?allowLoadLocalInfile=TRUE",
                "jdbc:mysql://(host=dbhost,port=3306,allowLoadLocalInfile=true)/x",
                "jdbc:mysql://address=(host=dbhost)(port=3306)(allowLoadLocalInfile=true)/x")) {
            assertThat(effective(url).getBooleanProperty(PropertyKey.allowLoadLocalInfile).getValue())
                    .as("Connector/J honours %s", url).isTrue();
            assertThatThrownBy(() -> JdbcUrlAllowlist.require(url, null)).as(url)
                    .isInstanceOf(JdbcUrlAllowlist.Refused.class);
        }
        String userInfo = "jdbc:mysql://root:secret@dbhost:3306/x";
        assertThat(ConnectionUrl.getConnectionUrlInstance(userInfo, null).getMainHost().getPassword())
                .isEqualTo("secret");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(userInfo, null)).isInstanceOf(JdbcUrlAllowlist.Refused.class);
        String hostList = "jdbc:mysql://dbhost:3306,dbhost2:3306/x";
        assertThat(ConnectionUrl.getConnectionUrlInstance(hostList, null).getType())
                .isEqualTo(ConnectionUrl.Type.FAILOVER_CONNECTION);
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(hostList, null)).isInstanceOf(JdbcUrlAllowlist.Refused.class);
    }

    @Test
    void theFormsTheAllowlistRefusesAreRealForPgJdbc() throws Exception {
        String classes = "jdbc:postgresql://dbhost:5432/x?socketFactory=a.B&sslfactory=c.D";
        Properties read = org.postgresql.Driver.parseURL(classes, null);
        assertThat(PGProperty.SOCKET_FACTORY.getOrDefault(read)).isEqualTo("a.B");
        assertThat(PGProperty.SSL_FACTORY.getOrDefault(read)).isEqualTo("c.D");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(classes, null)).isInstanceOf(JdbcUrlAllowlist.Refused.class);

        String twice = "jdbc:postgresql://dbhost:5432/x?sslmode=verify-full&sslmode=disable";
        assertThat(PGProperty.SSL_MODE.getOrDefault(org.postgresql.Driver.parseURL(twice, null)))
                .as("pgJDBC keeps the last: a reader of the first would judge another url").isEqualTo("disable");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(twice, null)).isInstanceOf(JdbcUrlAllowlist.Refused.class);

        String decoded = "jdbc:postgresql://dbhost:5432/x%3Fy";
        assertThat(PGProperty.PG_DBNAME.getOrDefault(org.postgresql.Driver.parseURL(decoded, null))).isEqualTo("x?y");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(decoded, null)).isInstanceOf(JdbcUrlAllowlist.Refused.class);
    }

    /** The product's urls, and one per listed value of every listed parameter: what the allowlist admits. */
    private static List<String> admitted() {
        return Stream.concat(JdbcUrlAllowlistTest.ADMITTED.stream(), JdbcUrlAllowlistTest.everyListedSetting())
                .toList();
    }

    /** Connector/J's effective properties for a url, as a connection would hold them. */
    private static JdbcPropertySetImpl effective(String url) {
        JdbcPropertySetImpl p = new JdbcPropertySetImpl();
        p.initializeProperties(ConnectionUrl.getConnectionUrlInstance(url, null).getMainHost().exposeAsProperties());
        return p;
    }

    private static Set<String> allowed(Set<String> structure, Driver driver) {
        Set<String> out = new HashSet<>(structure);
        driver.parameters().forEach(parameter -> out.add(parameter.name()));
        return out;
    }
}
