// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

/**
 * The caller's table filter (a regular expression over table names) is refused: too long, not a regular expression, or one the
 * source database itself rejects. It is the CALLER's error, an {@link IllegalArgumentException} like every other refusal of
 * input (the GraphQL layer types it BAD_REQUEST with this message), and a distinct type so the explorer's soft-fail - an unreachable
 * source shows an empty tree and a warning - can tell it from an outage: a tree that is empty because the filter was refused reads as
 * "this schema has no such tables", which is false.
 */
public class InvalidTableFilterException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public InvalidTableFilterException(String message) {
        super(message);
    }

    public InvalidTableFilterException(String message, Throwable cause) {
        super(message, cause);
    }
}
