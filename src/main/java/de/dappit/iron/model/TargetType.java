// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Arrays;
import java.util.Locale;

/**
 * Represents the storage technology type of a datasource (source or target).
 *
 * <p>This enum drives engine selection independently of {@link ExecutionPolicy}.
 * The ingestion engine (Iceberg, JDBC, R2DBC) is chosen based on the target type,
 * while the policy only controls what happens to the target table
 * (DROP, TRUNCATE, APPEND, etc.).</p>
 *
 * <ul>
 *   <li>{@link #ICEBERG}    → the native engine (Arrow → Parquet → Iceberg)</li>
 *   <li>{@link #POSTGRESQL} → the classic engine, over JDBC or R2DBC</li>
 *   <li>{@link #MYSQL}      → the classic engine, over JDBC</li>
 *   <li>{@link #STARROCKS}  → the classic engine, over JDBC (MySQL protocol, port 9030)</li>
 * </ul>
 */
public enum TargetType {
    POSTGRESQL,
    MYSQL,
    ICEBERG,
    STARROCKS;

    /**
     * Infers a {@code TargetType} from a JDBC URL prefix.
     * Falls back to {@link #POSTGRESQL} for unknown or null URLs.
     *
     * @param url JDBC URL, e.g. {@code jdbc:postgresql://host:5432/db}
     * @return the matching TargetType
     */
    public static TargetType fromJdbcUrl(String url) {
        if (url == null || url.isBlank()) {
            return POSTGRESQL;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("jdbc:postgresql://")) {
            return POSTGRESQL;
        }
        if (lower.startsWith("jdbc:mysql://")) {
            if (isStarRocksMysqlUrl(lower)) {
                return STARROCKS;
            }
            return MYSQL;
        }
        return POSTGRESQL;
    }

    /**
     * Parses an explicit {@code databaseType} value (case-insensitive, accepts
     * common aliases such as {@code "postgres"}). Returns {@code null} when the
     * value is missing or unrecognised; {@link #resolveType} tells the two apart.
     */
    public static TargetType fromDatabaseType(String databaseType) {
        if (databaseType == null || databaseType.isBlank()) {
            return null;
        }
        String normalised = databaseType.trim().toUpperCase(Locale.ROOT);
        if (normalised.equals("POSTGRES") || normalised.equals("POSTGRESQL")) {
            return POSTGRESQL;
        }
        if (normalised.equals("MYSQL")) {
            return MYSQL;
        }
        if (normalised.equals("STARROCKS")) {
            return STARROCKS;
        }
        if (normalised.equals("ICEBERG")) {
            return ICEBERG;
        }
        return null;
    }

    /**
     * Single chokepoint for type resolution: prefers the explicit
     * {@code databaseType} from the Vault entry, falls back to JDBC URL prefix
     * sniffing for legacy secrets written without that field.
     *
     * @throws IllegalArgumentException when the entry names a type nobody knows: what its url looks like is no answer then
     */
    public static TargetType resolveType(DatasourceRegistryEntry entry) {
        if (entry == null) {
            return POSTGRESQL;
        }
        TargetType explicit = fromDatabaseType(entry.databaseType());
        if (explicit != null) {
            return explicit;
        }
        if (entry.databaseType() != null && !entry.databaseType().isBlank()) {
            throw new IllegalArgumentException(OneLine.of("unknown database type '" + entry.databaseType() + "' (one of "
                    + Arrays.toString(values()) + ")"));
        }
        return fromJdbcUrl(entry.url());
    }

    private static boolean isStarRocksMysqlUrl(String lowerUrl) {
        String remainder = lowerUrl.substring("jdbc:mysql://".length());
        int separator = remainder.length();
        int slashIndex = remainder.indexOf('/');
        if (slashIndex >= 0) {
            separator = Math.min(separator, slashIndex);
        }
        int questionIndex = remainder.indexOf('?');
        if (questionIndex >= 0) {
            separator = Math.min(separator, questionIndex);
        }
        String authority = remainder.substring(0, separator);
        return authority.contains("starrocks") || authority.endsWith(":9030");
    }

    /**
     * Returns {@code true} if this type uses a JDBC connection (not Iceberg catalog).
     */
    public boolean isJdbc() {
        return this != ICEBERG;
    }

    /**
     * Depth of the namespace hierarchy for catalog navigation.
     *
     * <ul>
     *   <li>{@link #POSTGRESQL} → {@code 3} (database → schema → table)</li>
     *   <li>{@link #MYSQL}, {@link #STARROCKS} → {@code 2} (database → table; no SQL "schema" layer)</li>
     *   <li>{@link #ICEBERG} → {@code -1} (variable; namespaces can be nested arbitrarily)</li>
     * </ul>
     */
    public int namespaceDepth() {
        return switch (this) {
            case POSTGRESQL -> 3;
            case MYSQL, STARROCKS -> 2;
            case ICEBERG -> -1;
        };
    }

    /**
     * Whether this type supports nested namespaces (children of children).
     * Only Iceberg today.
     */
    public boolean nestedNamespaces() {
        return this == ICEBERG;
    }
}
