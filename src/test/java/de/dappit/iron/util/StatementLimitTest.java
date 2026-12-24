// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;

import de.dappit.iron.model.TargetType;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class StatementLimitTest {

    private static final String PG = "jdbc:postgresql://db:5432/shop";
    private static final String MYSQL_WIRE = "jdbc:mysql://db:3306/shop";

    @Test
    void eachEngineIsToldInItsOwnWords_andNothingWhereItsWordIsNotKnown() {
        assertThat(StatementLimit.onReads(PG, TargetType.POSTGRESQL, 30)).contains("SET statement_timeout = 30000");
        assertThat(StatementLimit.onReads(MYSQL_WIRE, TargetType.STARROCKS, 30)).contains("SET query_timeout = 30");
        assertThat(StatementLimit.onReads(MYSQL_WIRE, TargetType.MYSQL, 30)).isEmpty();
        // a url no type is known for falls to POSTGRESQL (TargetType.fromJdbcUrl): it is not told a PostgreSQL word
        assertThat(StatementLimit.onReads("jdbc:mariadb://db:3306/shop", TargetType.POSTGRESQL, 30)).isEmpty();
        assertThat(StatementLimit.onReads(PG, TargetType.POSTGRESQL, 0)).isEmpty();
        assertThat(StatementLimit.onWrites(TargetType.STARROCKS, 30)).contains("SET insert_timeout = 30");
        assertThat(StatementLimit.onWrites(TargetType.POSTGRESQL, 30)).isEmpty();
        assertThat(StatementLimit.onWrites(TargetType.STARROCKS, 0)).isEmpty();
    }

    /** The longest limit any setting takes is still a number of milliseconds PostgreSQL takes (a 32-bit one). */
    @Test
    void threeDaysFitPostgres() {
        assertThat(StatementLimit.onReads(PG, TargetType.POSTGRESQL, 259_200)).contains("SET statement_timeout = 259200000");
    }

    @Test
    void aLittleLessThanTheLimitCountsAsTheLimit_andNoLimitIsNeverReached() {
        long tenSecondsAgo = System.nanoTime() - TimeUnit.SECONDS.toNanos(10);
        assertThat(StatementLimit.reached(tenSecondsAgo, 10)).isTrue();
        assertThat(StatementLimit.reached(tenSecondsAgo + TimeUnit.MILLISECONDS.toNanos(300), 10)).isTrue();
        assertThat(StatementLimit.reached(tenSecondsAgo, 20)).isFalse();
        assertThat(StatementLimit.reached(tenSecondsAgo, 0)).isFalse();
    }
}
