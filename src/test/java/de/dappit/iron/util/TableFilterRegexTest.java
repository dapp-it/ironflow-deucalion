// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** The one rule for a table filter, and the refusal's wording (it names the limit and the reason, it never says "empty"). */
class TableFilterRegexTest {

    @Test
    void aFilterAtTheLimitPasses_oneCharacterMoreIsRefusedByName() {
        String atLimit = "a".repeat(TableFilterRegex.DEFAULT_MAX_LENGTH);
        assertThat(TableFilterRegex.require(atLimit, TableFilterRegex.DEFAULT_MAX_LENGTH)).isEqualTo(atLimit);

        assertThatThrownBy(() -> TableFilterRegex.require(atLimit + "a", TableFilterRegex.DEFAULT_MAX_LENGTH))
                .isInstanceOf(InvalidTableFilterException.class)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The table filter is longer than 120 characters (it has 121).");
    }

    @Test
    void theLimitIsTheCallersSetting_notAConstantOfThisClass() {
        assertThat(TableFilterRegex.require("a".repeat(500), 500)).hasSize(500);
        assertThatThrownBy(() -> TableFilterRegex.require("a".repeat(501), 500))
                .hasMessage("The table filter is longer than 500 characters (it has 501).");
    }

    /**
     * The REST start doors bound a filter by the largest value Settings' "Regex max length" accepts, not by the default 120:
     * the ceiling is above the default, and a filter that long passes the rule when the saved limit is the ceiling.
     */
    @Test
    void theSettingsCeilingIsAboveTheDefault_andAFilterAtItPassesWhenThatIsTheSavedLimit() {
        assertThat(TableFilterRegex.SETTINGS_CEILING).isGreaterThan(TableFilterRegex.DEFAULT_MAX_LENGTH);
        String atCeiling = "a".repeat(TableFilterRegex.SETTINGS_CEILING);
        assertThat(TableFilterRegex.require(atCeiling, TableFilterRegex.SETTINGS_CEILING)).isEqualTo(atCeiling);
        assertThatThrownBy(() -> TableFilterRegex.require(atCeiling + "a", TableFilterRegex.SETTINGS_CEILING))
                .hasMessage("The table filter is longer than " + TableFilterRegex.SETTINGS_CEILING + " characters (it has "
                        + (TableFilterRegex.SETTINGS_CEILING + 1) + ").");
    }

    @Test
    void aStringThatIsNotARegularExpressionIsRefusedWithTheReasonAndThePosition() {
        assertThatThrownBy(() -> TableFilterRegex.require("sales_(", 120))
                .isInstanceOf(InvalidTableFilterException.class)
                .hasMessageStartingWith("The table filter is not a valid regular expression: Unclosed group")
                .hasMessageContaining("(at position 7)")
                .hasCauseInstanceOf(java.util.regex.PatternSyntaxException.class);
    }

    /** {@code require} accepts this filter, and without a limit one match of it never comes back. */
    @Test
    void aFilterThatNeverEndsIsStopped_andItsTimeIsSharedByAllNames() {
        Predicate<String> filter = TableFilterRegex.matching(TableFilterRegex.require("(.*a){20}", 120));
        String name = "a".repeat(62) + "b";
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            assertThatThrownBy(() -> filter.test(name)).isInstanceOf(InvalidTableFilterException.class)
                    .hasMessageStartingWith("The table filter takes too long to match (more than 1000 ms)");
            long start = System.nanoTime();
            for (int i = 0; i < 50; i++) {
                assertThatThrownBy(() -> filter.test(name)).isInstanceOf(InvalidTableFilterException.class);
            }
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(TableFilterRegex.MATCH_LIMIT);
        });
    }

    @Test
    void aFilterThatNestsTooDeepForANameIsARefusal_notAnError() {
        assertThatThrownBy(() -> TableFilterRegex.matching("(?:a|b)*").test("ab".repeat(200_000)))
                .isInstanceOf(InvalidTableFilterException.class).hasMessageContaining("nests too deep").hasMessageContaining("400000");
    }

    @Test
    void matchingTakesWholeNames_andNoFilterTakesEveryName() {
        assertThat(TableFilterRegex.matching("orders_\\d+")).accepts("orders_1").rejects("orders_", "old_orders_1", null);
        assertThat(TableFilterRegex.matching("(o)rders_\\1")).accepts("orders_o").rejects("orders_r");
        assertThat(TableFilterRegex.matching(" ")).accepts("orders", "a b");
        assertThat(TableFilterRegex.matching(null)).accepts("orders");
        assertThatThrownBy(() -> TableFilterRegex.matching("sales_(")).isInstanceOf(java.util.regex.PatternSyntaxException.class);
    }

    @Test
    void noFilterMeansNoFilter() {
        assertThat(TableFilterRegex.require(null, 120)).isNull();
        assertThat(TableFilterRegex.require("", 120)).isEmpty();
        assertThat(TableFilterRegex.require("   ", 120)).isEqualTo("   ");
    }

    @Test
    void ordinaryFiltersPass() {
        for (String ok : new String[] {"^orders_\\d+$", ".*[sS]hop.*", "^(a|b)_c$", "t_0001[0-9]{1}$"}) {
            assertThat(TableFilterRegex.require(ok, 120)).isEqualTo(ok);
        }
    }

    /** A job that matched no table says which schema and which filter, and never calls the outcome a success. */
    @Test
    void theNoMatchSentenceNamesTheSchemaAndTheFilter() {
        assertThat(TableFilterRegex.noTablesMessage("sales", "^customers$", 0))
                .isEqualTo("No table of schema 'sales' matches the table filter '^customers$'. Nothing was transferred.");
    }

    @Test
    void theNoMatchSentenceSaysWhenTheJobHadNoFilter() {
        assertThat(TableFilterRegex.noTablesMessage("sales", null, 0))
                .isEqualTo("No table of schema 'sales' was found (the job had no table filter). Nothing was transferred.");
        assertThat(TableFilterRegex.noTablesMessage("sales", "  ", 0)).contains("the job had no table filter");
    }

    @Test
    void theNoMatchSentenceNamesTheExcludeSettingWhenItEmptiedTheMatch() {
        assertThat(TableFilterRegex.noTablesMessage("sales", "^customers$", 1)).isEqualTo(
                "No table of schema 'sales' matches the table filter '^customers$'; the 1 table that matched is left out by the exclude-tables setting. Nothing was transferred.");
        assertThat(TableFilterRegex.noTablesMessage("sales", null, 3))
                .contains("the 3 tables that matched are left out by the exclude-tables setting");
    }
}
