// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * One-stop {@code SELECT COUNT(*) FROM <qualified>} helper. The qualified
 * table name MUST already be dialect-quoted by the caller (use
 * {@link SqlDialect#qualified(String, String)} or
 * {@link SqlIdentifiers#qualified(String, String)} — never interpolate raw
 * user input).
 */
public final class RowCounting {

    private RowCounting() {}

    /**
     * Runs {@code SELECT COUNT(*) FROM qualifiedTable} on the given connection.
     *
     * @param connection     open JDBC connection (caller closes)
     * @param qualifiedTable dialect-quoted, fully-qualified table reference
     * @return row count, or {@code 0L} if the result set is empty
     */
    public static long count(Connection connection, String qualifiedTable) throws SQLException {
        if (connection == null) {
            throw new IllegalArgumentException("connection is required");
        }
        if (qualifiedTable == null || qualifiedTable.isBlank()) {
            throw new IllegalArgumentException("qualifiedTable is required");
        }
        try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM " + qualifiedTable);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    /**
     * Statement-based variant — useful when a caller already holds a
     * {@link Statement} (e.g. inside a try-with-resources block that drives
     * other DDL on the same statement). Returns {@code 0L} on empty result.
     */
    public static long count(Statement statement, String qualifiedTable) throws SQLException {
        if (statement == null) {
            throw new IllegalArgumentException("statement is required");
        }
        if (qualifiedTable == null || qualifiedTable.isBlank()) {
            throw new IllegalArgumentException("qualifiedTable is required");
        }
        try (ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + qualifiedTable)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}
