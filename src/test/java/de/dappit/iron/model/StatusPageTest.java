// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** A table-status page is bounded, and a request over the bound is refused rather than clamped; so is a names list. */
class StatusPageTest {

    @Test
    void anAbsentLimitIsTheLargestPageAndAnAbsentOffsetTheFirstRow() {
        StatusPage page = StatusPage.of(null, null);

        assertThat(page.limit()).isEqualTo(StatusPage.MAX_LIMIT);
        assertThat(page.offset()).isZero();
    }

    @Test
    void aNamedPageIsKept() {
        StatusPage page = StatusPage.of(250, 500);

        assertThat(page).isEqualTo(new StatusPage(250, 500));
    }

    @Test
    void aLimitOverTheHardMaximumIsRefusedNotClamped() {
        assertThatThrownBy(() -> StatusPage.of(StatusPage.MAX_LIMIT + 1, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit must be between 1 and " + StatusPage.MAX_LIMIT);
        assertThatThrownBy(() -> StatusPage.of(1_000_000, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLimitBelowOneAndANegativeOffsetAreRefused() {
        assertThatThrownBy(() -> StatusPage.of(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StatusPage.of(-5, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StatusPage.of(10, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offset must be 0 or more");
    }

    @Test
    void theMaximumItselfIsAllowed() {
        assertThat(StatusPage.of(StatusPage.MAX_LIMIT, 0).limit()).isEqualTo(StatusPage.MAX_LIMIT);
    }

    // ---- the names a status read is narrowed to ----

    @Test
    void absentNamesNarrowNothingAndNamedOnesKeepTheirOrder() {
        assertThat(StatusPage.names("tables", null)).isNull();
        assertThat(StatusPage.names("tables", List.of("b", "a", "c"))).containsExactly("b", "a", "c");
        assertThat(StatusPage.names("tables", List.of())).isEmpty();
    }

    @Test
    void moreNamesThanOnePageAreRefusedNotCut() {
        List<String> bound = IntStream.range(0, StatusPage.MAX_LIMIT).mapToObj(i -> "t" + i).toList();
        assertThat(StatusPage.names("tables", bound)).hasSize(StatusPage.MAX_LIMIT);

        List<String> over = IntStream.rangeClosed(0, StatusPage.MAX_LIMIT).mapToObj(i -> "t" + i).toList();
        assertThatThrownBy(() -> StatusPage.names("schemas", over))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("schemas names at most " + StatusPage.MAX_LIMIT + " entries, not " + (StatusPage.MAX_LIMIT + 1));
    }

    @Test
    void aBlankNameIsRefused() {
        assertThatThrownBy(() -> StatusPage.names("tables", List.of("orders", " ")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tables holds a blank name");
        assertThatThrownBy(() -> StatusPage.names("tables", java.util.Arrays.asList("orders", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
