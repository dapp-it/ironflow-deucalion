// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The ONE offset cursor of every list connection (REST and GraphQL): {@code base64("offset:<n>")}.
 *
 * <p>An absent cursor is the start. A cursor nobody can read is REFUSED ({@link IllegalArgumentException}, which the REST
 * handler answers 400 and GraphQL answers as an error) — it used to restart the list at offset 0, so a client following a
 * stale or hand-edited cursor was served page one again, with HTTP 200, forever. Four copies of this codec, each
 * swallowing the failure, are one now. The refusal names the problem, never the value.
 */
public final class OffsetCursor {

    private static final String PREFIX = "offset:";

    private OffsetCursor() {
    }

    public static String encode(int offset) {
        return Base64.getEncoder().encodeToString((PREFIX + offset).getBytes(StandardCharsets.UTF_8));
    }

    /** The offset the cursor names; 0 for an absent or blank cursor; {@link IllegalArgumentException} for a malformed one. */
    public static int decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (decoded.startsWith(PREFIX)) {
                int offset = Integer.parseInt(decoded.substring(PREFIX.length()));
                if (offset >= 0) {
                    return offset;
                }
            }
        } catch (IllegalArgumentException malformed) {
            // fall through to the one refusal below (a bad base64 and a bad number alike)
        }
        throw new IllegalArgumentException("the paging cursor is not one this service issued — start again without a cursor");
    }
}
