// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import de.dappit.iron.model.TargetType;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * How a time limit on one statement is told to a database, and how a statement ended for it is recognised: the one place for the
 * dashboards' queries, the builds of a person's job and the discovery of a source.
 */
public final class StatementLimit {

    /**
     * How much later than the session's own limit the client ends a statement, for a server that did not apply it: two cancels at
     * the same moment could reach the connection's next statement.
     */
    public static final int CLIENT_GRACE_SECONDS = 2;

    private StatementLimit() {
    }

    /**
     * What tells the session of {@code jdbcUrl} to end each of its reads after {@code seconds}; empty for no limit
     * ({@code seconds} 0), and on MySQL, whose variable is another one on MariaDB and would refuse the connection there: the client
     * ends the statement there. StarRocks applies its variable to a SELECT only: {@link #onWrites} is its other half.
     */
    public static Optional<String> onReads(String jdbcUrl, TargetType type, int seconds) {
        if (seconds <= 0) {
            return Optional.empty();
        }
        if (jdbcUrl.startsWith("jdbc:postgresql:")) {
            return Optional.of("SET statement_timeout = " + seconds * 1_000L);
        }
        return type == TargetType.STARROCKS ? Optional.of("SET query_timeout = " + seconds) : Optional.empty();
    }

    /** As {@link #onReads}, for the writes of an engine that bounds them apart: StarRocks. Empty where {@link #onReads} covers them. */
    public static Optional<String> onWrites(TargetType type, int seconds) {
        return seconds > 0 && type == TargetType.STARROCKS ? Optional.of("SET insert_timeout = " + seconds) : Optional.empty();
    }

    /**
     * Whether a statement that failed was ended for its limit: every engine reports that with another code and text (57014, 5024, a
     * driver's timeout without a SQLSTATE), so the clock decides. A little less than the limit counts as the limit, for the
     * server's clock is another one.
     *
     * @param startedNanos {@link System#nanoTime} when the statement was sent
     */
    public static boolean reached(long startedNanos, int seconds) {
        return seconds > 0 && System.nanoTime() - startedNanos >= TimeUnit.SECONDS.toNanos(seconds) * 95 / 100;
    }

    /** The sentence for whoever asked: {@code what} ran longer than the limit, and it was stopped. No word of the database's. */
    public static String sentence(String what, int seconds) {
        return what + " ran longer than the limit of " + seconds + (seconds == 1 ? " second" : " seconds")
                + " and was stopped at the database";
    }
}
