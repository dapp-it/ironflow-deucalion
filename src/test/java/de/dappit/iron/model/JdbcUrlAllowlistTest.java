// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.JdbcUrlAllowlist.Driver;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The driver parameter allowlist, judged once here for every door that applies it: the urls the product
 * and the registry's other consumers write are admitted; every parameter off a driver's list is refused BY NAME,
 * whatever its value (the dangerous ones named below, the R2DBC drivers' own included); every form a driver reads
 * more into than the allowlist sees is refused; an unknown driver is refused. A refusal never quotes a value, a host
 * or the url. {@link JdbcUrlAllowlistDriverParseTest} holds the same corpus against the drivers' own parsers.
 */
class JdbcUrlAllowlistTest {

    /** Stands for a password, a path or a class name written into a url: no refusal may quote it. */
    static final String VALUE = "s3cret-V4LUE";

    /** The urls the product's seeds, its own rewrites and the registry's other consumers write. */
    static final List<String> ADMITTED = List.of(
            // the root compose's vault-init, scripts/start-app.sh, the Helm values (pgJDBC)
            "jdbc:postgresql://app-db:5432/app",
            "jdbc:postgresql://target-db-alt:5432/target_alt",
            "jdbc:postgresql://localhost:5433/source",
            // the root compose's vault-init (Connector/J): MySQL, and StarRocks's FE
            "jdbc:mysql://mysql-source:3306/sales?allowPublicKeyRetrieval=true&useSSL=false",
            "jdbc:mysql://starrocks:9030/source_sr",
            // a rewrite that lets the server coerce text parameters, alone and after a TLS mode
            "jdbc:postgresql://source-db:5432/source?stringtype=unspecified",
            "jdbc:postgresql://source-db:5432/source?sslmode=verify-full&stringtype=unspecified",
            // a transfer's target, the targets of a service that runs SQL, and its fail-fast probes
            "jdbc:postgresql://wq-x2c-target:5432/x2c_target?sslmode=verify-full",
            "jdbc:postgresql://127.0.0.1:1/wq_ledger?connectTimeout=1",
            "jdbc:mysql://127.0.0.1:1/?connectTimeout=500",
            "jdbc:mysql://wq-sql-mysql:3306/?connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=REQUIRED",
            "jdbc:mysql://wq-sql-starrocks:9030/gate?connectionTimeZone=UTC&sslMode=VERIFY_IDENTITY",
            "jdbc:mysql://fe:9030/x?connectionTimeZone=Europe/Berlin&useSSL=false",
            // no port, no database, an IPv6 host
            "jdbc:postgresql://db/x",
            "jdbc:postgresql://db/",
            "jdbc:mysql://sr:9030",
            "jdbc:postgresql://[::1]:5432/db",
            "jdbc:mysql://[fd00::12]:3306/db?useSSL=true");

    @Test
    void theUrlsTheProductAndTheRegistrysOtherConsumersWriteAreAdmitted() {
        for (String url : ADMITTED) {
            assertThatCode(() -> JdbcUrlAllowlist.require(url, "x")).as(url).doesNotThrowAnyException();
        }
    }

    /**
     * The values of every listed parameter: a parameter added to a list without its values here fails
     * {@link #everyListedSettingIsAdmitted}, and every one of them is held against the driver's effective properties
     * by {@link JdbcUrlAllowlistDriverParseTest}.
     */
    static final Map<String, List<String>> LISTED_VALUES = Map.of(
            "sslmode", List.of("disable", "allow", "prefer", "require", "verify-ca", "verify-full"),
            "stringtype", List.of("unspecified", "varchar"),
            "sslMode", List.of("DISABLED", "PREFERRED", "REQUIRED", "VERIFY_CA", "VERIFY_IDENTITY"),
            "useSSL", List.of("true", "false"),
            "allowPublicKeyRetrieval", List.of("true", "false"),
            "connectionTimeZone", List.of("LOCAL", "SERVER", "UTC", "Etc/GMT-1", "America/Argentina/Buenos_Aires"),
            "connectTimeout", List.of("0", "500", "999999999"));

    /** A url per listed value of every listed parameter of every driver. */
    static Stream<String> everyListedSetting() {
        return Stream.of(Driver.values()).flatMap(driver -> driver.parameters().stream().flatMap(parameter ->
                LISTED_VALUES.get(parameter.name()).stream()
                        .map(value -> driver.prefix() + "dbhost:1/x?" + parameter.name() + "=" + value)));
    }

    @Test
    void everyListedSettingIsAdmitted() {
        everyListedSetting().forEach(url ->
                assertThatCode(() -> JdbcUrlAllowlist.require(url, null)).as(url).doesNotThrowAnyException());
    }

    /**
     * The parameters a driver honours that read or send files of the service host, load a class by name, run code,
     * redirect the connection or undo the SQL rules — each refused by name, wherever it stands in the query.
     */
    static Stream<Arguments> refusedNames() {
        Stream<String> pg = Stream.of(
                // pgJDBC: classes loaded by name (CVE-2022-21724's socketFactory with socketFactoryArg among them)
                "socketFactory", "socketFactoryArg", "sslfactory", "sslfactoryarg", "sslhostnameverifier",
                "sslpasswordcallback", "authenticationPluginClassName", "xmlFactoryFactory", "sspiServiceClass",
                // pgJDBC: files read, or written (CVE-2022-26520's loggerFile, inert since 42.3.3: refused anyway)
                "sslrootcert", "sslcert", "sslkey", "sslpassword", "loggerFile", "loggerLevel", "service",
                "jaasApplicationName", "jaasLogin", "kerberosServerName", "gsslib",
                // pgJDBC: the simple protocol (several statements in one), server options, the network
                "preferQueryMode", "options", "currentSchema", "localSocketAddress", "targetServerType",
                "logServerErrorDetail", "assumeMinServerVersion",
                // credentials and the host belong to the entry's own members
                "user", "password", "PGHOST", "PGPORT", "PGDBNAME",
                // r2dbc-postgresql, which reads the same query string as its options
                "sslRootCert", "sslCert", "sslKey", "sslPassword", "sslHostnameVerifier",
                "sslContextBuilderCustomizer", "socket", "extensions", "loopResources", "schema",
                // a listed name in another case: the list is exact
                "SSLMODE", "sslMode", "StringType");
        Stream<String> mysql = Stream.of(
                // Connector/J: LOAD DATA LOCAL sends files of the service host to the server the url names
                "allowLoadLocalInfile", "allowLoadLocalInfileInPath", "allowUrlInLocalInfile",
                // Connector/J 8's BLOB deserialization (gone from 9, still refused: a downgrade must not re-open it)
                // and the interceptor that triggers it
                "autoDeserialize", "queryInterceptors",
                // Connector/J: classes loaded by name
                "socketFactory", "propertiesTransform", "authenticationPlugins", "defaultAuthenticationPlugin",
                "connectionLifecycleInterceptors", "exceptionInterceptors", "clientInfoProvider", "logger",
                "profilerEventHandler", "ha.loadBalanceStrategy", "authenticationOpenidConnectCallbackHandler",
                "authenticationWebAuthnCallbackHandler", "queryInfoCacheFactory", "serverConfigCacheFactory",
                "sslContextProvider", "trustManagerFactoryProvider", "KeyManagerFactoryProvider",
                // Connector/J: files and urls read
                "serverRSAPublicKeyFile", "trustCertificateKeyStoreUrl", "clientCertificateKeyStoreUrl",
                "idTokenFile", "ociConfigFile", "xdevapi.ssl-truststore", "useConfigs",
                // Connector/J: the network redirected
                "socksProxyHost", "socksProxyPort", "localSocketAddress", "ldapServerHostname",
                // the session rules of a service that runs SQL: several
                // statements in one, a reset made a no-op, the prepare protocol and session state the service pins
                "allowMultiQueries", "paranoid", "useServerPrepStmts", "emulateUnsupportedPstmts",
                "characterSetResults", "sessionVariables",
                // credentials and the host belong to the entry's own members
                "user", "password", "host", "port", "dbname",
                // r2dbc-mysql, which reads the same query string as its options
                "unixSocket", "sslCa", "sslKey", "sslCert", "sslKeyPassword", "sslContextBuilderCustomizer",
                "sslHostnameVerifier", "passwordPublisher", "resolver", "loopResources", "createDatabaseIfNotExist",
                "useServerPrepareStatement",
                // a listed name in another case: the list is exact
                "sslmode", "usessl", "ALLOWPUBLICKEYRETRIEVAL");
        return Stream.concat(pg.map(name -> Arguments.of(Driver.POSTGRESQL, name)),
                mysql.map(name -> Arguments.of(Driver.MYSQL, name)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("refusedNames")
    void aParameterOffItsDriversListIsRefusedByName_neverQuotingItsValue(Driver driver, String name) {
        String first = driver == Driver.POSTGRESQL ? "sslmode=disable" : "useSSL=false";
        for (String url : List.of(driver.prefix() + "dbhost:1/x?" + name + "=" + VALUE,
                driver.prefix() + "dbhost:1/x?" + first + "&" + name + "=true")) {
            assertThatThrownBy(() -> JdbcUrlAllowlist.require(url, "ds-1"))
                    .as(url)
                    .isInstanceOf(JdbcUrlAllowlist.Refused.class)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("Datasource url is refused for id ds-1: url parameter '" + name + "'")
                    .hasMessageEndingWith("allowlist (" + listed(driver) + "): anything unlisted is refused")
                    .message().doesNotContain(VALUE).doesNotContain("dbhost");
        }
    }

    /** The forms a driver reads more into than the allowlist sees, and the drivers the registry does not use. */
    static Stream<String> refusedForms() {
        return Stream.of(
                // Connector/J decodes and trims names, reads a bare name as set, and reads properties inside the
                // authority and the user info
                "jdbc:mysql://dbhost:3306/x?%61llowLoadLocalInfile=" + VALUE,
                "jdbc:mysql://dbhost:3306/x? allowLoadLocalInfile =" + VALUE,
                "jdbc:mysql://dbhost:3306/x?allowLoadLocalInfile",
                "jdbc:mysql://(host=dbhost,port=3306,allowLoadLocalInfile=true)/x",
                "jdbc:mysql://address=(host=dbhost)(port=3306)(allowLoadLocalInfile=true)/x",
                "jdbc:mysql://root:" + VALUE + "@dbhost:3306/x",
                "jdbc:mysql://dbhost:3306/x#allowLoadLocalInfile=true",
                "jdbc:mysql://dbhost:3306/x;allowLoadLocalInfile=true",
                // a host list: failover, and load balancing with its own strategy class
                "jdbc:mysql://dbhost:3306,dbhost2:3306/x",
                "jdbc:mysql://[dbhost:3306,dbhost2:3306]/x",
                // spellings Connector/J honours as true, a mode r2dbc-mysql adds, a '+' the driver decodes to a space
                "jdbc:mysql://dbhost:3306/x?useSSL=yes",
                "jdbc:mysql://dbhost:3306/x?allowPublicKeyRetrieval=TRUE",
                "jdbc:mysql://dbhost:3306/x?sslMode=required",
                "jdbc:mysql://dbhost:3306/x?sslMode=TUNNEL",
                "jdbc:mysql://dbhost:3306/x?connectionTimeZone=GMT+1",
                "jdbc:mysql://dbhost:3306/x?connectTimeout=-1",
                // the other connection types Connector/J answers
                "jdbc:mysql:loadbalance://dbhost:3306/x",
                "jdbc:mysql:replication://dbhost:3306/x",
                "jdbc:mysql+srv://dbhost/x",
                "mysqlx://dbhost:33060/x",
                // pgJDBC: a name given twice (it keeps the last), values and a database it decodes, a host list,
                // its host-less forms
                "jdbc:postgresql://dbhost:5432/x?sslmode=verify-full&sslmode=disable",
                "jdbc:postgresql://dbhost:5432/x?sslmode=VERIFY-FULL",
                "jdbc:postgresql://dbhost:5432/x?sslmode=verify%2Dfull",
                "jdbc:postgresql://dbhost:5432/x%3FsocketFactory%3D" + VALUE,
                "jdbc:postgresql://dbhost:5432/x?sslmode=disable?socketFactory=" + VALUE,
                "jdbc:postgresql://dbhost:5432,dbhost2:5432/x",
                "jdbc:postgresql:x",
                "jdbc:postgresql:///x",
                "jdbc:postgresql://:5432/x",
                "jdbc:postgresql://dbhost:/x",
                "jdbc:postgresql://dbhost:5432/x/y",
                "jdbc:postgresql://dbhost:5432/x y",
                // an empty query, an empty parameter, a parameter without a value (which could be anything)
                "jdbc:postgresql://dbhost:5432/x?",
                "jdbc:postgresql://dbhost:5432/x?&sslmode=disable",
                "jdbc:postgresql://dbhost:5432/x?sslmode=disable&",
                "jdbc:postgresql://dbhost:5432/x?" + VALUE,
                "jdbc:postgresql://dbhost:5432/x?=" + VALUE,
                // white space and control characters, anywhere
                " jdbc:postgresql://dbhost:5432/x",
                "jdbc:postgresql://dbhost:5432/x ",
                "jdbc:postgresql://dbhost:5432/x\n?socketFactory=" + VALUE,
                "jdbc:postgresql://dbhost:5432/x?sslmode=disable\t",
                // drivers the registry does not connect with (H2's INIT runs SQL: the classic url RCE), and casings
                // the drivers it does connect with do not answer
                "jdbc:h2:mem:x;INIT=RUNSCRIPT FROM 'http://" + VALUE + "/a.sql'",
                "jdbc:mariadb://dbhost:3306/x",
                "jdbc:oracle:thin:@dbhost:1521/x",
                "jdbc:sqlserver://dbhost;databaseName=x",
                "jdbc:derby:x;create=true",
                "jdbc:sqlite:/etc/passwd",
                "jdbc:hsqldb:file:/x",
                "jdbc:duckdb:/x",
                "jdbc:calcite:model=/x",
                "JDBC:POSTGRESQL://dbhost:5432/x",
                "jdbc:PostgreSQL://dbhost:5432/x",
                "r2dbc:postgresql://dbhost:5432/x",
                "postgresql://dbhost/x",
                "jdbc:",
                "",
                "   ",
                null);
    }

    @ParameterizedTest
    @MethodSource("refusedForms")
    void aFormADriverReadsMoreIntoIsRefused_neverQuotingTheUrl(String url) {
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(url, null))
                .as(String.valueOf(url))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class)
                .hasMessageStartingWith("JDBC url is refused: ")
                .message().doesNotContain(VALUE).doesNotContain("dbhost");
    }

    @Test
    void eachRefusalSaysWhatIsWrong() {
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(
                "jdbc:mysql://dbhost:3306/x?allowLoadLocalInfile=true", "mysql-x"))
                .hasMessage("Datasource url is refused for id mysql-x: url parameter 'allowLoadLocalInfile' is not on"
                        + " the MySQL Connector/J allowlist (sslMode, useSSL, allowPublicKeyRetrieval,"
                        + " connectionTimeZone, connectTimeout): anything unlisted is refused");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:postgresql://dbhost/x?socketFactory=a.B", null))
                .hasMessage("JDBC url is refused: url parameter 'socketFactory' is not on the pgJDBC allowlist"
                        + " (sslmode, stringtype, connectTimeout): anything unlisted is refused");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:mysql://dbhost/x?%61llowLoadLocalInfile=1", null))
                .hasMessage("JDBC url is refused: a url parameter whose name is not a plain identifier is not on the"
                        + " MySQL Connector/J allowlist (sslMode, useSSL, allowPublicKeyRetrieval, connectionTimeZone,"
                        + " connectTimeout): anything unlisted is refused");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:postgresql://dbhost/x?sslmode=" + VALUE, null))
                .hasMessage("JDBC url is refused: url parameter 'sslmode' has a value the pgJDBC allowlist does not"
                        + " accept");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(
                "jdbc:postgresql://dbhost/x?sslmode=disable&sslmode=disable", null))
                .hasMessage("JDBC url is refused: url parameter 'sslmode' is given more than once");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:postgresql://dbhost/x?" + VALUE, null))
                .hasMessage("JDBC url is refused: it has a url parameter without a value");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:postgresql://dbhost/x?", null))
                .hasMessage("JDBC url is refused: it has an empty url parameter");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:mysql://root:" + VALUE + "@dbhost/x", null))
                .hasMessage("JDBC url is refused: it is not jdbc:mysql://host[:port][/database] with one plain host"
                        + " (no user info, host list or host-level property; a database of letters, digits, '_'"
                        + " and '-')");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require("jdbc:h2:mem:x", "h2"))
                .hasMessage("Datasource url is refused for id h2: its driver is not one the registry connects with:"
                        + " only jdbc:postgresql:// (pgJDBC) and jdbc:mysql:// (MySQL Connector/J: MySQL, StarRocks)");
        assertThatThrownBy(() -> JdbcUrlAllowlist.require(" ", "x"))
                .hasMessage("Datasource url is refused for id x: it is blank");
    }

    // ── the order of the TLS modes ───────────────────────────────────────────────────────────────────

    /** A listed TLS value with no level is a defect: every value of both drivers' TLS parameters maps, weakest first. */
    @Test
    void everyListedTlsModeMapsToALevel_andTheListedOrderIsTheOrderOfStrength() {
        for (String parameter : List.of("sslmode", "sslMode")) {
            String prefix = parameter.equals("sslmode") ? Driver.POSTGRESQL.prefix() : Driver.MYSQL.prefix();
            JdbcUrlAllowlist.TlsLevel previous = null;
            for (String value : LISTED_VALUES.get(parameter)) {
                JdbcUrlAllowlist.TlsLevel level = JdbcUrlAllowlist.tlsLevel(prefix + "dbhost:1/x?" + parameter + "=" + value,
                        null);
                if (previous != null) {
                    assertThat(level).as("%s=%s is stronger than the value before it", parameter, value)
                            .isGreaterThan(previous);
                }
                previous = level;
            }
        }
        assertThat(Stream.of(JdbcUrlAllowlist.TlsLevel.values()).map(JdbcUrlAllowlist.TlsLevel::label))
                .containsExactly("disable", "allow", "prefer", "require", "verify-ca", "verify-full");
        // the names pgJDBC takes are the labels, so a refusal quotes what an operator would write
        assertThat(LISTED_VALUES.get("sslmode")).isEqualTo(
                Stream.of(JdbcUrlAllowlist.TlsLevel.values()).map(JdbcUrlAllowlist.TlsLevel::label).toList());
    }

    @Test
    void aUrlThatNamesNoTlsModeAsksForTheDriversDefault_prefer() {
        for (String url : List.of("jdbc:postgresql://db/x", "jdbc:postgresql://db:5432/x?connectTimeout=5",
                "jdbc:mysql://db:3306/x", "jdbc:mysql://db/x?connectTimeout=5&allowPublicKeyRetrieval=true")) {
            assertThat(JdbcUrlAllowlist.tlsLevel(url, null)).as(url).isEqualTo(JdbcUrlAllowlist.TlsLevel.PREFER);
        }
    }

    /** useSSL is Connector/J's older spelling; given with sslMode, the weaker of the two counts. */
    @Test
    void aMysqlUrlWithTheOlderUseSslSpelling_countsAsItsMode_andTheWeakerOfBothWhenBothAreGiven() {
        record Case(String query, JdbcUrlAllowlist.TlsLevel level) {
        }
        for (Case c : List.of(
                new Case("useSSL=false", JdbcUrlAllowlist.TlsLevel.DISABLE),
                new Case("useSSL=true", JdbcUrlAllowlist.TlsLevel.REQUIRE),
                new Case("sslMode=VERIFY_IDENTITY&useSSL=true", JdbcUrlAllowlist.TlsLevel.REQUIRE),
                new Case("useSSL=false&sslMode=VERIFY_IDENTITY", JdbcUrlAllowlist.TlsLevel.DISABLE),
                new Case("sslMode=DISABLED&useSSL=true", JdbcUrlAllowlist.TlsLevel.DISABLE),
                new Case("sslMode=PREFERRED&useSSL=true", JdbcUrlAllowlist.TlsLevel.PREFER),
                new Case("sslMode=REQUIRED&useSSL=true", JdbcUrlAllowlist.TlsLevel.REQUIRE))) {
            assertThat(JdbcUrlAllowlist.tlsLevel("jdbc:mysql://db:3306/x?" + c.query(), null)).as(c.query())
                    .isEqualTo(c.level());
        }
    }

    // ── the sslMode r2dbc-mysql connects with ────────────────────────────────────────────────────────

    /** r2dbc-mysql reads only sslMode: useSSL and an omitted mode must reach it spelled as sslMode. */
    @Test
    void aMysqlUrlsR2dbcSslMode_isItsExplicitSslMode_elseWhatUseSslStandsFor_elseTheDefaultPreferred() {
        record Case(String query, String sslMode) {
        }
        for (Case c : List.of(
                new Case("", "PREFERRED"),
                new Case("?connectTimeout=5", "PREFERRED"),
                new Case("?useSSL=true", "REQUIRED"),
                new Case("?useSSL=false", "DISABLED"),
                new Case("?allowPublicKeyRetrieval=true&useSSL=false", "DISABLED"),
                new Case("?sslMode=DISABLED", "DISABLED"),
                new Case("?sslMode=PREFERRED", "PREFERRED"),
                new Case("?sslMode=REQUIRED", "REQUIRED"),
                new Case("?sslMode=VERIFY_CA", "VERIFY_CA"),
                new Case("?sslMode=VERIFY_IDENTITY", "VERIFY_IDENTITY"),
                // both names: the explicit sslMode, as r2dbc-mysql's own option order has it
                new Case("?sslMode=REQUIRED&useSSL=false", "REQUIRED"),
                new Case("?useSSL=true&sslMode=DISABLED", "DISABLED"))) {
            assertThat(JdbcUrlAllowlist.mysqlSslMode("jdbc:mysql://db:3306/x" + c.query(), null)).as(c.query())
                    .isEqualTo(c.sslMode());
        }
    }

    /** The connection is never weaker than the judgement; they differ only when both names are given. */
    @Test
    void aMysqlUrlsR2dbcSslMode_isNeverWeakerThanItsTlsLevel_andEqualToItUnlessBothNamesAreGiven() {
        List<String> modes = new java.util.ArrayList<>(LISTED_VALUES.get("sslMode"));
        modes.add(null);
        for (String mode : modes) {
            for (String useSsl : java.util.Arrays.asList(null, "true", "false")) {
                String query = Stream.of(mode == null ? null : "sslMode=" + mode,
                                useSsl == null ? null : "useSSL=" + useSsl)
                        .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining("&", "?", ""));
                String url = "jdbc:mysql://db:3306/x" + (query.equals("?") ? "" : query);

                JdbcUrlAllowlist.TlsLevel judged = JdbcUrlAllowlist.tlsLevel(url, null);
                JdbcUrlAllowlist.TlsLevel connects = JdbcUrlAllowlist.tlsLevel(
                        "jdbc:mysql://db:3306/x?sslMode=" + JdbcUrlAllowlist.mysqlSslMode(url, null), null);

                assertThat(connects).as(url).isGreaterThanOrEqualTo(judged);
                if (mode == null || useSsl == null) {
                    assertThat(connects).as("%s names one spelling at most", url).isEqualTo(judged);
                }
            }
        }
    }

    @Test
    void onlyAMysqlUrlHasAMysqlSslMode_aUrlTheAllowlistRefusesIsRefused() {
        assertThatThrownBy(() -> JdbcUrlAllowlist.mysqlSslMode("jdbc:postgresql://db/x?sslmode=require", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("jdbc:mysql://");
        assertThatThrownBy(() -> JdbcUrlAllowlist.mysqlSslMode("jdbc:mysql://db/x?sslMode=" + VALUE, "orders"))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class)
                .hasMessageStartingWith("Datasource url is refused for id orders: ")
                .hasMessageNotContaining(VALUE);
    }

    @Test
    void aUrlTheAllowlistRefusesHasNoTlsLevel_itIsRefusedNamingTheId() {
        assertThatThrownBy(() -> JdbcUrlAllowlist.tlsLevel("jdbc:postgresql://db/x?sslmode=" + VALUE, "orders"))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class)
                .hasMessageStartingWith("Datasource url is refused for id orders: ")
                .hasMessageNotContaining(VALUE);
        assertThatThrownBy(() -> JdbcUrlAllowlist.tlsLevel("jdbc:h2:mem:x", null))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class);
    }

    private static String listed(Driver driver) {
        return String.join(", ", driver.parameters().stream().map(JdbcUrlAllowlist.Parameter::name).toList());
    }
}
