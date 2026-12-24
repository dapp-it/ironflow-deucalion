// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The one rule for a table filter: a regular expression over table names, at most {@code maxLength} characters
 * (the setting {@code app.ingestion.regex-max-length}, default {@value #DEFAULT_MAX_LENGTH}) and one {@link Pattern} accepts. The ingestion
 * job form, the source explorer's table listing and every other caller ask this class, so a refusal reads the same wherever it
 * comes from and is never answered with an empty list.
 * <p>{@link #require} judges the form and the length, not the time: {@code (.*a){20}} passes it, and one name of sixty characters keeps it
 * busy for years. Whoever matches names with a filter in Java does it with {@link #matching}, which has a time limit, or sets a limit of its
 * own. A filter handed to a database is matched there, under the limits of that database.
 */
public final class TableFilterRegex {

    /** The default of {@code app.ingestion.regex-max-length}. */
    public static final int DEFAULT_MAX_LENGTH = 120;

    /**
     * The largest value Settings' "Regex max length" accepts (AppSettingsService validates 1..this). The REST start doors bound a table
     * filter by it as a plain size bound against an absurd body, never by {@link #DEFAULT_MAX_LENGTH}: the limit that decides is the SAVED
     * value, which the launching service applies through {@link #require}.
     */
    public static final int SETTINGS_CEILING = 4096;

    /** What one filter of {@link #matching} may take, over all the names it is asked about. */
    public static final Duration MATCH_LIMIT = Duration.ofSeconds(1);

    private static final int READS_BETWEEN_LOOKS = 1024;

    private TableFilterRegex() {
    }

    /**
     * Returns {@code regex} unchanged when it is a usable filter. A null or blank filter means "no filter" and passes.
     *
     * @throws InvalidTableFilterException when the filter is longer than {@code maxLength} or is not a regular expression
     */
    public static String require(String regex, int maxLength) {
        if (regex == null || regex.isBlank()) {
            return regex;
        }
        if (regex.length() > maxLength) {
            throw new InvalidTableFilterException(
                    "The table filter is longer than " + maxLength + " characters (it has " + regex.length() + ").");
        }
        try {
            Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            throw new InvalidTableFilterException("The table filter is not a valid regular expression: " + e.getDescription()
                    + (e.getIndex() >= 0 ? " (at position " + e.getIndex() + ")" : "") + ".", e);
        }
        return regex;
    }

    /**
     * The filter as a test over whole names; a null or blank filter lets every name pass, and a null name passes no filter. All its
     * answers together may take {@link #MATCH_LIMIT}: the time a pattern spends is measured while it reads the name, so one that goes back over
     * the same characters without end is stopped. A pattern built of many groups that read no character at all is not measured.
     *
     * @throws PatternSyntaxException      at once, when the filter is not a regular expression ({@link #require} says so in a sentence)
     * @throws InvalidTableFilterException from the test, when the time is used up or the pattern nests too deep for the name
     */
    public static Predicate<String> matching(String regex) {
        if (regex == null || regex.isBlank()) {
            return name -> true;
        }
        Pattern pattern = Pattern.compile(regex);
        AtomicLong spent = new AtomicLong();
        return name -> {
            if (name == null) {
                return false;
            }
            long start = System.nanoTime();
            try {
                return pattern.matcher(new Timed(name, start, MATCH_LIMIT.toNanos() - spent.get())).matches();
            } catch (StackOverflowError tooDeep) {
                throw new InvalidTableFilterException("The table filter nests too deep to be matched against a name of " + name.length()
                        + " characters: use a simpler one.", tooDeep);
            } finally {
                spent.addAndGet(System.nanoTime() - start);
            }
        };
    }

    /** A name that looks at the clock while a pattern reads it: the one place a running match can be stopped from. */
    private static final class Timed implements CharSequence {

        private final String name;
        private final long start;
        private final long left;
        private int reads;

        Timed(String name, long start, long left) {
            this.name = name;
            this.start = start;
            this.left = left;
        }

        @Override
        public char charAt(int index) {
            if (++reads % READS_BETWEEN_LOOKS == 0 && System.nanoTime() - start > left) {
                throw new InvalidTableFilterException("The table filter takes too long to match (more than " + MATCH_LIMIT.toMillis()
                        + " ms): a repetition inside a repetition does that. Use a simpler one.");
            }
            return name.charAt(index);
        }

        @Override
        public int length() {
            return name.length();
        }

        @Override
        public CharSequence subSequence(int from, int to) {
            return name.subSequence(from, to);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * What a job says when discovery left it no table: it names the schema and the filter, so an operator can tell which of the two
     * matched nothing, and, when tables did match but the exclude-tables setting removed every one, that setting. A job that moved no table is
     * FAILED with this sentence, never SUCCEEDED with "0 of 0".
     *
     * @param schema        the schema the job was started for
     * @param regex         the job's table filter; null or blank means it had none
     * @param excludedCount how many of the matching tables the exclude-tables setting removed (0 when none)
     */
    public static String noTablesMessage(String schema, String regex, int excludedCount) {
        boolean filtered = regex != null && !regex.isBlank();
        StringBuilder message = new StringBuilder("No table of schema '").append(OneLine.of(schema)).append("' ")
                .append(filtered ? "matches the table filter '" + OneLine.of(regex) + "'" : "was found (the job had no table filter)");
        if (excludedCount > 0) {
            message.append("; the ").append(excludedCount).append(excludedCount == 1 ? " table" : " tables")
                    .append(" that matched ").append(excludedCount == 1 ? "is" : "are")
                    .append(" left out by the exclude-tables setting");
        }
        return message.append(". Nothing was transferred.").toString();
    }
}
