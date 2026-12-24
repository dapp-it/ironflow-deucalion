// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.List;

/**
 * One page of a table-status list: which rows of a schema's per-table status an answer carries.
 *
 * <p>The status lists ({@code tableStatuses}, {@code tableTargetStatuses}) are as long as the SOURCE has tables, whatever
 * the runs per job: one measured install held 121,281 distinct (schema, table) pairs, and one answer over all of them
 * ran the service out of heap while Jackson encoded it. So a list is never read whole: it is scoped to a schema, and read
 * {@link #MAX_LIMIT} rows at most at a time. The bound is HARD: a request over it is refused by name, never clamped,
 * because a clamped page that is shorter than the caller asked for reads as "the last page" and drops the rest silently.
 *
 * @param limit  rows in this page, {@code 1..MAX_LIMIT}
 * @param offset rows skipped before it, {@code >= 0}
 */
public record StatusPage(int limit, int offset) {

    /**
     * The most rows one answer carries: a schema of 7,000 tables (a usual scale) is one page, and an answer
     * of this size is about 2 MB of JSON (1.6 MB at 7,000 rows), against the 121,281-row answer that did not fit. The web client asks for exactly this
     * ({@code PAGE_SIZE.TABLE_STATUSES}); a unit spec holds the two together.
     */
    public static final int MAX_LIMIT = 10_000;

    public StatusPage {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT + ", not " + limit
                    + ": a table-status list is read one bounded page at a time");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be 0 or more, not " + offset);
        }
    }

    /** The page a request names; an absent limit is the largest page, an absent offset the first row. */
    public static StatusPage of(Integer limit, Integer offset) {
        return new StatusPage(limit == null ? MAX_LIMIT : limit, offset == null ? 0 : offset);
    }

    /**
     * The names a status read is narrowed to: the table names of the page a tree shows, or the schemas whose summaries
     * it shows. Absent ({@code null}) narrows nothing; an empty list names nothing, so its answer is empty. Like a page, the list is
     * bounded by {@link #MAX_LIMIT} and a longer one is refused by name, never cut; a blank name is refused too.
     *
     * @param argument the argument's name, for the refusal
     */
    public static List<String> names(String argument, List<String> names) {
        if (names == null) {
            return null;
        }
        if (names.size() > MAX_LIMIT) {
            throw new IllegalArgumentException(argument + " names at most " + MAX_LIMIT + " entries, not " + names.size()
                    + ": a status read is narrowed to the names of one page");
        }
        for (String name : names) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException(argument + " holds a blank name");
            }
        }
        return List.copyOf(names);
    }
}
