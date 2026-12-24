// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

/**
 * One table's aggregability inside a PAGE of a schema's tables: the rows of one names page ask
 * once instead of once per table — one gateway hop and ONE metadata query over that page's tables.
 */
public record SchemaTableAggregability(String table, TableAggregability aggregability) {

    /**
     * The most tables one page carries. The op used to answer every table of the schema and read a full column record for
     * every column of it: 475,000 columns, ~160 MB, for a schema of 25,000 tables of 19 columns. A page of 500 such tables is 9,500
     * columns. The web client asks for exactly its names page ({@code PAGE_SIZE.SOURCE_TABLES}); a build guard holds the two together.
     * The bound is HARD: a request over it is refused by name, never clamped, because a clamped page that is shorter than the caller
     * asked for reads as the last page and drops the rest silently.
     */
    public static final int MAX_PAGE = 500;

    /** The size of the page a request names: an absent {@code first} is the largest page; one outside {@code 1..MAX_PAGE} is refused. */
    public static int pageSize(Integer first) {
        int size = first == null ? MAX_PAGE : first;
        if (size < 1 || size > MAX_PAGE) {
            throw new IllegalArgumentException("first must be between 1 and " + MAX_PAGE + ", not " + size
                    + ": a schema's aggregability is read one page of its tables at a time");
        }
        return size;
    }
}
