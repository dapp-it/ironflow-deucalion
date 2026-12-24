// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * ONE slice of a list into an offset page, for every list connection (GraphQL and REST). The
 * codec was one ({@link OffsetCursor}); the cut around it - size from {@code first}, from and to, {@code hasNext}, the start and
 * end cursors - was written five times, and only one copy guarded a huge {@code first}.
 */
class OffsetPageTest {

    private static final List<String> NAMES = IntStream.range(0, 1234).mapToObj(i -> "table_" + i).toList();

    @Test
    void threePagesOfAThousandTwoHundredThirtyFourNamesFollowTheirOwnCursors() {
        OffsetPage<String> first = OffsetPage.of(NAMES, 500, OffsetCursor.decode(null));
        assertThat(first.nodes()).hasSize(500).startsWith("table_0").endsWith("table_499");
        assertThat(first.total()).isEqualTo(1234);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.hasPrevious()).isFalse();
        assertThat(first.startCursor()).isEqualTo(OffsetCursor.encode(0));
        assertThat(first.endCursor()).isEqualTo(OffsetCursor.encode(500));

        OffsetPage<String> second = OffsetPage.of(NAMES, 500, OffsetCursor.decode(first.endCursor()));
        assertThat(second.nodes()).hasSize(500).startsWith("table_500").endsWith("table_999");
        assertThat(second.hasNext()).isTrue();
        assertThat(second.hasPrevious()).isTrue();
        assertThat(second.startCursor()).isEqualTo(OffsetCursor.encode(500));
        assertThat(second.endCursor()).isEqualTo(OffsetCursor.encode(1000));

        OffsetPage<String> third = OffsetPage.of(NAMES, 500, OffsetCursor.decode(second.endCursor()));
        assertThat(third.nodes()).hasSize(234).startsWith("table_1000").endsWith("table_1233");
        assertThat(third.hasNext()).isFalse();
        assertThat(third.hasPrevious()).isTrue();
        assertThat(third.endCursor()).isEqualTo(OffsetCursor.encode(1234));
        assertThat(third.total()).isEqualTo(1234);
    }

    @Test
    void aCursorPastTheEndIsAnEmptyLastPageWithNoCursorsAndTheTotal() {
        OffsetPage<String> past = OffsetPage.of(NAMES, 500, 5000);
        assertThat(past.nodes()).isEmpty();
        assertThat(past.startCursor()).as("no cursor is invented for an empty page").isNull();
        assertThat(past.endCursor()).isNull();
        assertThat(past.hasNext()).isFalse();
        assertThat(past.hasPrevious()).as("the decoded offset says there was a page before").isTrue();
        assertThat(past.total()).isEqualTo(1234);
    }

    @Test
    void aFirstLargerThanTheListIsTheWholeListAndNoNextPage() {
        OffsetPage<String> all = OffsetPage.of(NAMES, 100_000, 0);
        assertThat(all.nodes()).isEqualTo(NAMES);
        assertThat(all.hasNext()).isFalse();
        assertThat(all.endCursor()).isEqualTo(OffsetCursor.encode(1234));
    }

    @Test
    void aFirstOfZeroNegativeOrNoneIsAllOfItUnlessTheCallerNamesADefaultPage() {
        for (Integer first : new Integer[] {null, 0, -3}) {
            OffsetPage<String> all = OffsetPage.of(NAMES, first, 0);
            assertThat(all.nodes()).as("first=" + first).hasSize(1234);
            assertThat(all.hasNext()).isFalse();
            OffsetPage<String> defaulted = OffsetPage.of(NAMES, first, 0, OffsetPage.DEFAULT_LIST_PAGE);
            assertThat(defaulted.nodes()).as("first=" + first + " with the default page").hasSize(200);
            assertThat(defaulted.hasNext()).isTrue();
        }
        assertThat(OffsetPage.DEFAULT_LIST_PAGE).isEqualTo(200);
        assertThat(OffsetPage.of(NAMES, 7, 0, OffsetPage.DEFAULT_LIST_PAGE).nodes()).as("a first that is named wins over the default").hasSize(7);
    }

    @Test
    void aHugeFirstFromAnOffsetIsTheRestOfTheListNotAnOverflow() {
        OffsetPage<String> rest = OffsetPage.of(NAMES, Integer.MAX_VALUE, 1000);
        assertThat(rest.nodes()).hasSize(234).startsWith("table_1000");
        assertThat(rest.hasNext()).isFalse();
        assertThat(rest.hasPrevious()).isTrue();
        assertThat(OffsetPage.of(NAMES, Integer.MAX_VALUE, Integer.MAX_VALUE).nodes()).isEmpty();
        assertThat(OffsetPage.of(NAMES, Integer.MAX_VALUE, 0, OffsetPage.DEFAULT_LIST_PAGE).nodes()).hasSize(1234);
    }

    @Test
    void anEmptyListIsAnEmptyPageWithNoCursorsWhateverIsAsked() {
        for (Integer first : new Integer[] {null, 0, 10}) {
            OffsetPage<String> empty = OffsetPage.of(List.of(), first, 0);
            assertThat(empty.nodes()).isEmpty();
            assertThat(empty.total()).isZero();
            assertThat(empty.hasNext()).isFalse();
            assertThat(empty.hasPrevious()).isFalse();
            assertThat(empty.startCursor()).isNull();
            assertThat(empty.endCursor()).isNull();
        }
        assertThat(OffsetPage.of(List.of(), null, 0, OffsetPage.DEFAULT_LIST_PAGE).nodes()).isEmpty();
    }

    @Test
    void anOffsetNoCursorCanNameIsRefusedByNameNotCutAsASubListError() {
        assertThatThrownBy(() -> OffsetPage.of(NAMES, 10, -1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("offset");
    }

    @Test
    void aPageIsTheSliceOfTheListItWasCutFrom() {
        List<String> three = List.of("a", "b", "c");
        OffsetPage<String> page = OffsetPage.of(three, 2, 1);
        assertThat(page.nodes()).containsExactly("b", "c");
        assertThat(page.startCursor()).isEqualTo(OffsetCursor.encode(1));
        assertThat(page.endCursor()).isEqualTo(OffsetCursor.encode(3));
        assertThat(page.hasNext()).isFalse();
    }
}
