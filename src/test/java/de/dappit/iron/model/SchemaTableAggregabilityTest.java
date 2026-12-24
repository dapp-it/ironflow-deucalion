// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** A schema's aggregability is read one bounded page of its tables at a time; a page over the bound is refused, never clamped. */
class SchemaTableAggregabilityTest {

    @Test
    void aPageWithinTheBoundIsThatPage_andAnAbsentOneIsTheLargest() {
        assertThat(SchemaTableAggregability.pageSize(1)).isEqualTo(1);
        assertThat(SchemaTableAggregability.pageSize(SchemaTableAggregability.MAX_PAGE)).isEqualTo(SchemaTableAggregability.MAX_PAGE);
        assertThat(SchemaTableAggregability.pageSize(null)).isEqualTo(SchemaTableAggregability.MAX_PAGE);
    }

    @Test
    void aPageOverTheBoundOrBelowOneIsRefusedByName() {
        assertThatThrownBy(() -> SchemaTableAggregability.pageSize(SchemaTableAggregability.MAX_PAGE + 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("first must be between 1 and 500, not 501: a schema's aggregability is read one page of its tables at a time");
        assertThatThrownBy(() -> SchemaTableAggregability.pageSize(0)).hasMessageContaining("not 0");
        assertThatThrownBy(() -> SchemaTableAggregability.pageSize(-3)).hasMessageContaining("not -3");
    }
}
