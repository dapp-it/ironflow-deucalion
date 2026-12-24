// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import de.dappit.iron.model.JdbcEndpoint;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/**
 * SQL dialect detection + identifier quoting in one place.
 *
 * <p>Supersedes the hand-rolled {@code isMySqlFamily(...)} + {@code quoteIdentifier(...)} pairs that lived in the classes
 * that read a source, write a target and aggregate.
 */
public enum SqlDialect {

    /** PostgreSQL — ANSI double-quoted identifiers. */
    POSTGRES,
    /** MySQL / MariaDB — backtick-quoted identifiers. */
    MYSQL_FAMILY,
    /**
     * StarRocks — speaks the MySQL wire (backticks, catalog-as-schema; {@link #isMySqlFamily()} is true) but
     * REFUSES several MySQL DDL types ({@code DATETIME(6)}, {@code TEXT}, {@code LONGBLOB}, {@code TIME}), so
     * DDL generators must be able to tell it apart. It CANNOT be told apart by metadata: the server
     * impersonates MySQL completely — {@code getDatabaseProductName()} = "MySQL", {@code version()} =
     * "8.0.33", and even {@code @@version_comment} is a bare build number (measured live 2026-08-24:
     * "4.1.0-4ee68c0"). {@link #of(Connection)} therefore probes {@code SELECT current_version()}, a
     * StarRocks-only function, once per connection (cached).
     */
    STARROCKS,
    /** Unknown product; default to ANSI double quoting. */
    UNKNOWN;

    /** Backtick or double-quote the supplied identifier per dialect. */
    public String quoteIdentifier(String identifier) {
        String validated = SqlIdentifiers.requireValidIdentifier(identifier, "identifier");
        return isMySqlFamily() ? '`' + validated + '`' : '"' + validated + '"';
    }

    /** {@code "schema"."table"} (or backticked equivalent). */
    public String qualified(String schema, String table) {
        if (schema == null || schema.isBlank()) {
            return quoteIdentifier(table);
        }
        return quoteIdentifier(schema) + "." + quoteIdentifier(table);
    }

    /** {@code "catalog"."schema"."table"} (or backticked equivalent). */
    public String qualified(String catalog, String schema, String table) {
        if (catalog == null || catalog.isBlank()) {
            return qualified(schema, table);
        }
        return quoteIdentifier(catalog) + "." + qualified(schema, table);
    }

    public boolean isMySqlFamily() {
        return this == MYSQL_FAMILY || this == STARROCKS;
    }

    public boolean isStarRocks() {
        return this == STARROCKS;
    }

    /**
     * The list-valued aggregate over {@code inner}. PostgreSQL, StarRocks and the ANSI-ish engines take
     * {@code ARRAY_AGG}; genuine MySQL/MariaDB has no such function (error 1305) and no array type, so it gets a
     * JSON array - the one column type MySQL has that holds a list (the CTAS infers it). DISTINCT cannot go into
     * {@code JSON_ARRAYAGG}, so the distinct form aggregates each value's JSON text with
     * {@code GROUP_CONCAT(DISTINCT ...)} and parses the result back: a result longer than
     * {@code group_concat_max_len} is truncated, which makes the {@code CAST} fail loudly rather than yield a
     * short list.
     */
    public String arrayAggregate(String inner, boolean distinct) {
        if (this != MYSQL_FAMILY) {
            return "ARRAY_AGG(" + (distinct ? "DISTINCT " : "") + inner + ")";
        }
        if (!distinct) {
            return "JSON_ARRAYAGG(" + inner + ")";
        }
        return "CAST(CONCAT('[', GROUP_CONCAT(DISTINCT JSON_EXTRACT(JSON_ARRAY(" + inner + "), '$[0]')), ']') AS JSON)";
    }

    public boolean isPostgres() {
        return this == POSTGRES;
    }

    /**
     * Per-connection dialect cache. The StarRocks probe is one extra round trip, and {@code of(...)} is
     * called per column in DDL generation — uncached, a 20-column table would probe 20 times. Weak keys:
     * the entry dies with the connection.
     */
    private static final java.util.Map<Connection, SqlDialect> DETECTED =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * Detect dialect from JDBC connection metadata. A MySQL-compatible product name is then probed with
     * {@code SELECT current_version()} — a StarRocks-only function — because StarRocks impersonates MySQL
     * completely (see {@link #STARROCKS}); without the probe its DDL was generated MySQL-flavoured and
     * refused ({@code DATETIME(6)}: "Unexpected input '6'", live 2026-08-24).
     *
     * @throws SQLException when the probe got no answer, a timeout or a lost connection say: which of the two the server is, is not known
     *         then. Nothing is kept, so the next call asks again
     */
    public static SqlDialect of(Connection connection) throws SQLException {
        if (connection == null) {
            return UNKNOWN;
        }
        SqlDialect cached = DETECTED.get(connection);
        if (cached != null) {
            return cached;
        }
        SqlDialect detected = detect(connection);
        DETECTED.put(connection, detected);
        return detected;
    }

    /**
     * How MySQL and MariaDB say that {@code current_version()} is not there: no such function (1305); no database selected, so nowhere to look
     * for it (1046, a url without a database); no right to run the function they take it for (1370). Measured on both, see the tests.
     */
    private static final java.util.Set<Integer> NO_SUCH_FUNCTION = java.util.Set.of(1305, 1046, 1370);

    private static final String NOT_KNOWN = "whether this server is StarRocks or MySQL is not known, SELECT current_version() got no answer";

    private static SqlDialect detect(Connection connection) throws SQLException {
        String name = connection.getMetaData().getDatabaseProductName();
        if (name == null) {
            return UNKNOWN;
        }
        String lowered = name.toLowerCase(Locale.ROOT);
        if (lowered.contains("starrocks")) {
            return STARROCKS; // future-proofing: should the server ever say its own name, believe it
        }
        if (lowered.contains("mysql") || lowered.contains("mariadb")) {
            try (var st = connection.createStatement(); var rs = st.executeQuery("SELECT current_version()")) {
                if (rs.next()) {
                    return STARROCKS;
                }
            } catch (SQLException refused) {
                if (NO_SUCH_FUNCTION.contains(refused.getErrorCode())) {
                    return MYSQL_FAMILY;
                }
                throw new SQLException(NOT_KNOWN + ": " + refused.getMessage(), refused.getSQLState(), refused.getErrorCode(), refused);
            }
            throw new SQLException(NOT_KNOWN);
        }
        if (lowered.contains("postgresql")) {
            return POSTGRES;
        }
        return UNKNOWN;
    }

    /** Detect dialect from a JDBC URL — used when no {@link Connection} is open yet. */
    public static SqlDialect ofUrl(String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return UNKNOWN;
        }
        String url = jdbcUrl.toLowerCase(Locale.ROOT);
        if (url.startsWith("jdbc:mysql:") || url.startsWith("jdbc:mariadb:")) {
            // StarRocks speaks MySQL wire protocol → its JDBC URL is jdbc:mysql://...
            return MYSQL_FAMILY;
        }
        if (url.startsWith("jdbc:postgresql:")) {
            return POSTGRES;
        }
        return UNKNOWN;
    }

    /** Convenience for endpoints — delegates to {@link #ofUrl(String)}. */
    public static SqlDialect ofEndpoint(JdbcEndpoint endpoint) {
        return endpoint == null ? UNKNOWN : ofUrl(endpoint.url());
    }
}
