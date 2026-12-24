// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The JDBC urls a registered datasource may connect with: ONE parameter ALLOWLIST per driver — a parameter
 * that is not on its driver's list is refused, never passed through — and one strict url form that leaves the
 * drivers' own lenient syntax no room to carry a parameter past the list.
 *
 * <p><b>Why.</b> The registry checked only the {@code jdbc:} prefix, so whoever may register a datasource (a
 * {@code catalog:manage} holder, a tenant later) could hand the service's drivers any parameter they honour:
 * Connector/J's {@code allowLoadLocalInfile}, {@code allowLoadLocalInfileInPath} and {@code allowUrlInLocalInfile}
 * send files of the service host to a server the url names, {@code autoDeserialize} with {@code queryInterceptors}
 * runs code; pgJDBC's {@code socketFactory}, {@code sslfactory}, {@code sslhostnameverifier} and
 * {@code authenticationPluginClassName} load classes, {@code sslrootcert}, {@code sslkey} and {@code service} read
 * files. A denylist would have to know every such parameter of every driver version; this list knows only what the
 * product's own entries use.
 *
 * <p><b>The form.</b> {@code jdbc:postgresql://} or {@code jdbc:mysql://}, ONE host (a name, an IPv4 address or a
 * bracketed IPv6 one), an optional port, an optional {@code /database} of letters, digits, {@code _} and {@code -},
 * then optionally {@code ?name=value&name=value} with allowlisted names and values, each name once. Everything else
 * is refused, because each driver reads more than this: Connector/J decodes and trims parameter names
 * ({@code %61llowLoadLocalInfile}, {@code " allowLoadLocalInfile "}), reads properties inside the authority
 * ({@code (host=h,key=value)}, {@code address=(host=h)(key=value)}) and user info ({@code user:password@}), and turns
 * a host list or a {@code jdbc:mysql:<type>:} scheme into failover or load balancing; pgJDBC decodes values and the
 * database name and reads the service file a {@code service} parameter names while it parses. So a url is judged by
 * this form and never handed to a driver's parser to be judged.
 *
 * <p><b>The same query string reaches the R2DBC drivers</b>: {@code R2dbcConnectionFactoryFactory} and the app-db
 * connection turn {@code jdbc:} into {@code r2dbc:} verbatim. Every name here is harmless to r2dbc-postgresql and
 * r2dbc-mysql too, and their own file- and class-naming options ({@code sslRootCert}, {@code sslKey},
 * {@code sslContextBuilderCustomizer}, {@code unixSocket}, ...) are unlisted, so refused. The TLS mode is the one name
 * the two sides do not share: r2dbc-postgresql reads {@code sslmode}, but r2dbc-mysql reads only {@code sslMode} and has
 * no {@code useSSL}, so {@link #mysqlSslMode} spells what a MySQL url asks for in the one name r2dbc-mysql reads
 * (before it, {@code ?useSSL=true} and an omitted mode connected without TLS on that path).
 *
 * <p><b>Where it is judged</b>: where an entry is WRITTEN ({@code DatasourceRegistry.validateEntry}, which
 * every REST and GraphQL door applies) and where a connection OPENS
 * ({@code DatasourceRegistry.jdbcEndpoint}, {@code JdbcConnections},
 * {@code R2dbcConnectionFactoryFactory}, the app-db R2DBC connection) — so an entry written before the rule, or
 * straight into Vault, is refused at use. A refusal names the parameter (when its name is a plain identifier), never
 * a value or the url.
 *
 * <p>Which HOSTS a url may name is {@link JdbcHostAllowlist}, judged at the same doors on the host and port
 * this class reads ({@link #endpoint}).
 */
public final class JdbcUrlAllowlist {

    /** A parameter an entry may give its driver: its exact name (case and all), and the whole values it may take. */
    record Parameter(String name, Pattern values) {

        Parameter(String name, String values) {
            this(name, Pattern.compile(values));
        }

        boolean admits(String value) {
            return values.matcher(value).matches();
        }
    }

    /** A driver the registry connects with: the url prefix that selects it, and its allowlist. */
    enum Driver {

        /** pgJDBC, and r2dbc-postgresql from the same url. */
        POSTGRESQL("jdbc:postgresql://", "pgJDBC", 5432, List.of(
                // the TLS mode; the trust material is the service's, never a path from the entry (no sslrootcert)
                new Parameter("sslmode", "disable|allow|prefer|require|verify-ca|verify-full"),
                // a setString parameter is coerced by the server to its column's type
                new Parameter("stringtype", "unspecified|varchar"),
                // seconds (for an entry that has to fail fast)
                new Parameter("connectTimeout", "[0-9]{1,9}"))),

        /** MySQL Connector/J — MySQL and StarRocks's FE — and r2dbc-mysql from the same url. */
        MYSQL("jdbc:mysql://", "MySQL Connector/J", 3306, List.of(
                // the TLS mode; trust and client keys are the service's (no trustCertificateKeyStoreUrl)
                new Parameter("sslMode", "DISABLED|PREFERRED|REQUIRED|VERIFY_CA|VERIFY_IDENTITY"),
                // the TLS mode's older spelling (the root compose's mysql-source seed)
                new Parameter("useSSL", "true|false"),
                // caching_sha2_password over plain TCP: the server's RSA key (the mysql-source seed)
                new Parameter("allowPublicKeyRetrieval", "true|false"),
                // LOCAL, SERVER or a zone id; no '+', which the driver decodes to a space
                new Parameter("connectionTimeZone", "[A-Za-z0-9_/:-]{1,64}"),
                // milliseconds
                new Parameter("connectTimeout", "[0-9]{1,9}")));

        private final String prefix;
        private final String label;
        /** The port the driver (and its R2DBC twin) connects to when the url names none. */
        private final int defaultPort;
        private final List<Parameter> parameters;

        Driver(String prefix, String label, int defaultPort, List<Parameter> parameters) {
            this.prefix = prefix;
            this.label = label;
            this.defaultPort = defaultPort;
            this.parameters = parameters;
        }

        String prefix() {
            return prefix;
        }

        List<Parameter> parameters() {
            return parameters;
        }

        private Parameter parameter(String name) {
            return parameters.stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
        }

        private String names() {
            return parameters.stream().map(Parameter::name).collect(Collectors.joining(", "));
        }
    }

    /** A url the allowlist refuses: an {@link IllegalArgumentException}, which every door answers as a 400. */
    public static final class Refused extends IllegalArgumentException {

        private static final long serialVersionUID = 1L;

        private Refused(String message) {
            super(message);
        }
    }

    /**
     * How much of the server a url's TLS mode verifies before the driver sends the login, weakest first:
     * the order of the declared names is the order of the strength, so {@code compareTo} judges a change of mode.
     * PostgreSQL's {@code sslmode} names them; Connector/J's {@code sslMode} maps onto them
     * ({@code DISABLED}, {@code PREFERRED}, {@code REQUIRED}, {@code VERIFY_CA}, {@code VERIFY_IDENTITY}), and has no
     * {@link #ALLOW}.
     */
    public enum TlsLevel {

        /** No TLS: the login travels in clear. */
        DISABLE("disable"),
        /** Plaintext first, TLS only when the server insists. */
        ALLOW("allow"),
        /** TLS when the server offers it, plaintext otherwise: a man-in-the-middle strips it. */
        PREFER("prefer"),
        /** TLS, whoever answers: encrypted, but the server is not verified. */
        REQUIRE("require"),
        /** TLS with the server's certificate chained to a trusted CA. */
        VERIFY_CA("verify-ca"),
        /** TLS with the chain and the server's host name verified. */
        VERIFY_FULL("verify-full");

        private final String label;

        TlsLevel(String label) {
            this.label = label;
        }

        /** The mode's name as pgJDBC spells it, which a refusal quotes. */
        public String label() {
            return label;
        }
    }

    /** One host, an optional port and an optional database: everything between the prefix and the {@code ?}. */
    private static final Pattern HOST_PORT_DATABASE = Pattern.compile(
            "(?<host>" + JdbcHostAllowlist.HOST + ")(?::(?<port>[0-9]{1,5}))?(?:/[A-Za-z0-9_-]{0,64})?");

    /** A parameter name a refusal may quote: anything else could be a value written in the wrong place. */
    private static final Pattern QUOTABLE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");

    private JdbcUrlAllowlist() {
    }

    /**
     * @param datasourceId the registry id the url belongs to, named in the refusal; null for a url reaching a
     *                     connection without one
     * @throws Refused unless the url has the form above and every parameter is on its driver's allowlist with a value
     *                 it admits, each name once
     */
    public static void require(String url, String datasourceId) {
        String reason = refusal(url);
        if (reason != null) {
            throw new Refused(OneLine.of(datasourceId == null ? "JDBC url is refused: " + reason
                    : "Datasource url is refused for id " + datasourceId + ": " + reason));
        }
    }

    /**
     * Where {@code url} connects: its ONE host, lower-cased, and its port — the url's own, or the port its
     * driver connects to without one ({@code 5432} for pgJDBC, {@code 3306} for Connector/J; their R2DBC twins alike).
     *
     * @throws Refused when {@link #require} refuses the url, or its port is not a TCP port (1–65535)
     */
    static JdbcHostAllowlist.HostPort endpoint(String url, String datasourceId) {
        require(url, datasourceId);
        Driver driver = Stream.of(Driver.values()).filter(d -> url.startsWith(d.prefix)).findFirst().orElseThrow();
        String rest = url.substring(driver.prefix.length());
        int query = rest.indexOf('?');
        Matcher authority = HOST_PORT_DATABASE.matcher(query < 0 ? rest : rest.substring(0, query));
        if (!authority.matches()) {
            throw new IllegalStateException("a url the allowlist admitted has no host");   // require() matched it
        }
        String port = authority.group("port");
        int number = port == null ? driver.defaultPort : Integer.parseInt(port);
        if (number < 1 || number > 65_535) {
            throw new Refused(OneLine.of((datasourceId == null ? "JDBC url is refused: " : "Datasource url is refused for id "
                    + datasourceId + ": ") + "its port is not a TCP port (1-65535)"));
        }
        return new JdbcHostAllowlist.HostPort(authority.group("host").toLowerCase(Locale.ROOT), number);
    }

    /** What each value of pgJDBC's {@code sslmode} asks for; a value of the allowlist missing here is refused. */
    private static final Map<String, TlsLevel> POSTGRESQL_SSLMODE = Map.of(
            "disable", TlsLevel.DISABLE, "allow", TlsLevel.ALLOW, "prefer", TlsLevel.PREFER,
            "require", TlsLevel.REQUIRE, "verify-ca", TlsLevel.VERIFY_CA, "verify-full", TlsLevel.VERIFY_FULL);

    /** Connector/J's and r2dbc-mysql's TLS mode for a url that names none (what {@link #tlsLevel} reads as PREFER). */
    private static final String MYSQL_DEFAULT_SSLMODE = "PREFERRED";

    /** What each value of Connector/J's {@code sslMode} asks for. */
    private static final Map<String, TlsLevel> MYSQL_SSLMODE = Map.of(
            "DISABLED", TlsLevel.DISABLE, "PREFERRED", TlsLevel.PREFER, "REQUIRED", TlsLevel.REQUIRE,
            "VERIFY_CA", TlsLevel.VERIFY_CA, "VERIFY_IDENTITY", TlsLevel.VERIFY_FULL);

    /**
     * The TLS level {@code url} asks of the server it connects to: its driver's mode, or the driver's
     * default when the url names none — {@code prefer} for pgJDBC, {@code PREFERRED} for Connector/J. A Connector/J url
     * that gives both {@code sslMode} and its older spelling {@code useSSL} ({@code false} is {@code DISABLED},
     * {@code true} is {@code REQUIRED}) counts as the WEAKER of the two, because the drivers disagree on which wins and
     * a judgement must not rest on that.
     *
     * @param datasourceId the registry id the url belongs to, named in a refusal; null for a url reaching a connection
     *                     without one
     * @throws Refused when {@link #require} refuses the url
     */
    public static TlsLevel tlsLevel(String url, String datasourceId) {
        require(url, datasourceId);
        Driver driver = Stream.of(Driver.values()).filter(d -> url.startsWith(d.prefix)).findFirst().orElseThrow();
        Map<String, String> parameters = parameters(url);
        if (driver == Driver.POSTGRESQL) {
            return level(POSTGRESQL_SSLMODE, parameters.get("sslmode"), "sslmode");
        }
        TlsLevel mode = level(MYSQL_SSLMODE, parameters.get("sslMode"), "sslMode");
        String useSsl = parameters.get("useSSL");
        if (useSsl == null) {
            return mode;
        }
        TlsLevel legacy = useSsl.equals("true") ? TlsLevel.REQUIRE : TlsLevel.DISABLE;
        if (!parameters.containsKey("sslMode")) {
            return legacy;
        }
        return mode.compareTo(legacy) < 0 ? mode : legacy;
    }

    /**
     * Whether {@code url} NAMES a TLS mode at all ({@code sslmode}, or Connector/J's {@code sslMode} / {@code useSSL}), as
     * against leaving it to its driver's default, which {@link #tlsLevel} reads as {@code PREFER} either way. A deployment
     * that declared its hop plain needs the difference: an absent mode is plain, an explicit
     * {@code prefer} is not.
     *
     * @param datasourceId the registry id the url belongs to, named in a refusal; null for a url reaching a connection
     *                     without one
     * @throws Refused when {@link #require} refuses the url
     */
    public static boolean namesTlsMode(String url, String datasourceId) {
        require(url, datasourceId);
        Map<String, String> parameters = parameters(url);
        return parameters.containsKey("sslmode") || parameters.containsKey("sslMode") || parameters.containsKey("useSSL");
    }

    /**
     * The {@code sslMode} a MySQL url's R2DBC connection is opened with: the name r2dbc-mysql reads, which
     * is the only TLS option it has. r2dbc-mysql ignores {@code useSSL}, and without an {@code sslMode} the factory
     * forced TLS off, so a url the registry judged {@code require} ({@code ?useSSL=true}) or {@code prefer} (no mode)
     * sent its login in clear text — to a server that offers TLS too. The mode is the url's explicit {@code sslMode}
     * (as in r2dbc-mysql's own option order, and as before), else the one {@code useSSL} stands for ({@code true} is
     * {@code REQUIRED}, {@code false} is {@code DISABLED}), else Connector/J's default {@code PREFERRED}: TLS with a
     * server that offers it, the plaintext login with one that does not.
     *
     * <p>The connection is never weaker than {@link #tlsLevel} judges the url: the two differ only for a url that gives
     * both names, where the judgement takes the weaker (the drivers disagree on which wins) and the connection takes
     * the explicit {@code sslMode}, which is at least as strong.
     *
     * @param datasourceId the registry id the url belongs to, named in a refusal; null for a url reaching a connection
     *                     without one
     * @throws Refused                  when {@link #require} refuses the url
     * @throws IllegalArgumentException when the url is not a {@code jdbc:mysql://} one (pgJDBC's {@code sslmode} is read
     *                                  by r2dbc-postgresql as it stands)
     */
    public static String mysqlSslMode(String url, String datasourceId) {
        require(url, datasourceId);
        if (!url.startsWith(Driver.MYSQL.prefix)) {
            throw new IllegalArgumentException("only a " + Driver.MYSQL.prefix + " url has a MySQL sslMode");
        }
        Map<String, String> parameters = parameters(url);
        String mode = parameters.get("sslMode");
        if (mode != null) {
            return mode;
        }
        String useSsl = parameters.get("useSSL");
        if (useSsl != null) {
            return useSsl.equals("true") ? "REQUIRED" : "DISABLED";
        }
        return MYSQL_DEFAULT_SSLMODE;
    }

    /** The level {@code value} maps to, the driver's default (PREFER) when absent; a value no mapping names is a defect. */
    private static TlsLevel level(Map<String, TlsLevel> modes, String value, String name) {
        if (value == null) {
            return TlsLevel.PREFER;
        }
        TlsLevel level = modes.get(value);
        if (level == null) {
            throw new IllegalStateException("the allowlist admits " + name + " but no TLS level is declared for it");
        }
        return level;
    }

    /** The name and value of every parameter of a url {@link #require} admitted (each name once). */
    private static Map<String, String> parameters(String url) {
        int query = url.indexOf('?');
        Map<String, String> parameters = new HashMap<>();
        if (query >= 0) {
            for (String token : url.substring(query + 1).split("&")) {
                int equals = token.indexOf('=');
                parameters.put(token.substring(0, equals), token.substring(equals + 1));
            }
        }
        return parameters;
    }

    /** Why {@code url} is refused, or null when it is admitted. Never quotes a value, a host or the url. */
    static String refusal(String url) {
        if (url == null || url.isBlank()) {
            return "it is blank";
        }
        Driver driver = Stream.of(Driver.values()).filter(d -> url.startsWith(d.prefix)).findFirst().orElse(null);
        if (driver == null) {
            return "its driver is not one the registry connects with: only "
                    + Driver.POSTGRESQL.prefix + " (" + Driver.POSTGRESQL.label + ") and "
                    + Driver.MYSQL.prefix + " (" + Driver.MYSQL.label + ": MySQL, StarRocks)";
        }
        String rest = url.substring(driver.prefix.length());
        int query = rest.indexOf('?');
        String address = query < 0 ? rest : rest.substring(0, query);
        if (!HOST_PORT_DATABASE.matcher(address).matches()) {
            return "it is not " + driver.prefix + "host[:port][/database] with one plain host (no user info, host list"
                    + " or host-level property; a database of letters, digits, '_' and '-')"
                    + JdbcHostAllowlist.underscoreNote(address);
        }
        if (query < 0) {
            return null;
        }
        Set<String> seen = new HashSet<>();
        for (String token : rest.substring(query + 1).split("&", -1)) {
            if (token.isEmpty()) {
                return "it has an empty url parameter";
            }
            int equals = token.indexOf('=');
            if (equals < 0) {
                return "it has a url parameter without a value";
            }
            String name = token.substring(0, equals);
            Parameter parameter = driver.parameter(name);
            if (parameter == null) {
                return (QUOTABLE_NAME.matcher(name).matches() ? "url parameter '" + name + "'"
                        : "a url parameter whose name is not a plain identifier")
                        + " is not on the " + driver.label + " allowlist (" + driver.names()
                        + "): anything unlisted is refused";
            }
            if (!seen.add(name)) {
                return "url parameter '" + name + "' is given more than once";
            }
            if (!parameter.admits(token.substring(equals + 1))) {
                return "url parameter '" + name + "' has a value the " + driver.label + " allowlist does not accept";
            }
        }
        return null;
    }
}
