// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.List;

/**
 * The ONE slice of a list into an offset page, for every list connection (REST and GraphQL): the page of
 * {@code all} that {@code first} and a decoded {@link OffsetCursor} offset name, with the flags and cursors of its page info.
 * Each caller maps it to its own DTO; none cuts a page by hand (the cut was written five times and only one copy kept a
 * huge {@code first} from overflowing).
 *
 * <p>{@code first} of zero, negative or absent is {@code defaultSize} (all of the list unless the caller names a default page);
 * {@code hasPrevious} is whether the DECODED offset is past the start, so a cursor past the end is an empty last page that still
 * has a page before it; an empty page has no cursors (a cursor that resolves to nothing is worse than none: a client follows it).
 * {@code nodes} is the slice of {@code all} (a view, as the copies returned it).
 */
public record OffsetPage<T>(List<T> nodes, boolean hasNext, boolean hasPrevious, String startCursor, String endCursor, int total) {

    /** The page of a list whose caller names no {@code first}: the datasource lists (GraphQL and REST) answer 200. */
    public static final int DEFAULT_LIST_PAGE = 200;

    /** The page of {@code all} that {@code first} names from {@code offset}; an absent {@code first} is all of the list. */
    public static <T> OffsetPage<T> of(List<T> all, Integer first, int offset) {
        return of(all, first, offset, all.size());
    }

    /** The page of {@code all} that {@code first} names from {@code offset}; an absent {@code first} is {@code defaultSize} names. */
    public static <T> OffsetPage<T> of(List<T> all, Integer first, int offset, int defaultSize) {
        if (offset < 0) {
            throw new IllegalArgumentException("the page offset must not be negative: it comes from OffsetCursor.decode");
        }
        int total = all.size();
        int size = first != null && first > 0 ? first : defaultSize;
        int fromIndex = Math.min(offset, total);
        int toIndex = fromIndex + Math.min(size, total - fromIndex);
        List<T> page = all.subList(fromIndex, toIndex);
        return new OffsetPage<>(
                page,
                toIndex < total,
                offset > 0,
                page.isEmpty() ? null : OffsetCursor.encode(fromIndex),
                page.isEmpty() ? null : OffsetCursor.encode(toIndex),
                total);
    }
}
