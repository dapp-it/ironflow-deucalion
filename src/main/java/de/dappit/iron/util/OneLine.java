// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.util.regex.Pattern;

/**
 * A text somebody else wrote, fit for one line of a log or one message. A line break in it would begin a line of its own, and whoever wrote
 * the text could write a log line that never happened; every control character can. Each is replaced by {@code ?}, and so are the two
 * separators U+2028 and U+2029, which end a line in some viewers. Everything else stays as it is.
 */
public final class OneLine {

    /** The category Cc holds U+0000 to U+001F and U+007F to U+009F, so the line break U+0085 too; {@code \p{Cntrl}} ends at U+007F. */
    private static final Pattern BREAKS = Pattern.compile("[\\p{Cc}\\u2028\\u2029]");

    private OneLine() {
    }

    /** {@code text} on one line; null stays null, as a logger and a message print it. */
    public static String of(Object text) {
        return text == null ? null : BREAKS.matcher(text.toString()).replaceAll("?");
    }

    /** Whether {@code text} holds a character {@link #of} replaces. */
    public static boolean breaks(String text) {
        return BREAKS.matcher(text).find();
    }
}
