// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.util.regex.Pattern;

public final class SqlIdentifiers {

    private static final Pattern VALID_IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,62}$");

    private SqlIdentifiers() {
    }

    public static String requireValidIdentifier(String input, String fieldName) {
        if (input == null || !VALID_IDENTIFIER.matcher(input).matches()) {
            throw new IllegalArgumentException(fieldName + " must be a valid SQL identifier");
        }
        return input;
    }

    public static String quoteIdentifier(String identifier) {
        String validated = requireValidIdentifier(identifier, "identifier");
        return '"' + validated + '"';
    }

    public static String qualified(String schema, String table) {
        return quoteIdentifier(schema) + "." + quoteIdentifier(table);
    }
}
