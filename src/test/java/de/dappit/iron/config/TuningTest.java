// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** A tuning value is bounded where it is bound, and a refusal names the key, the value and the bounds. */
class TuningTest {

    @Test
    void aValueInsideTheBoundsIsReturnedUnchanged() {
        assertThat(Tuning.intBetween("app.x.rows", 250_000, 1, 5_000_000)).isEqualTo(250_000);
        assertThat(Tuning.intBetween("app.x.rows", 1, 1, 5)).isEqualTo(1);
        assertThat(Tuning.intBetween("app.x.rows", 5, 1, 5)).isEqualTo(5);
        assertThat(Tuning.longBetween("app.x.bytes", 10L, 1L, 20L)).isEqualTo(10L);
    }

    @Test
    void aValueOutsideTheBoundsIsRefusedWithItsKeyValueAndBounds() {
        assertThatThrownBy(() -> Tuning.intBetween("app.x.rows", 0, 1, 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.x.rows")
                .hasMessageContaining("0")
                .hasMessageContaining("[1, 5]");
        assertThatThrownBy(() -> Tuning.intBetween("app.x.rows", 6, 1, 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.x.rows");
        assertThatThrownBy(() -> Tuning.longBetween("app.x.bytes", -1L, 0L, 5L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.x.bytes");
    }

    @Test
    void secondsBecomeADurationOnlyInsideTheBounds() {
        assertThat(Tuning.secondsBetween("app.x.timeout-seconds", 10, 1, 300)).isEqualTo(Duration.ofSeconds(10));
        assertThatThrownBy(() -> Tuning.secondsBetween("app.x.timeout-seconds", 0, 1, 300))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.x.timeout-seconds");
        assertThatThrownBy(() -> Tuning.secondsBetween("app.x.timeout-seconds", 301, 1, 300))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("[1, 300]");
    }

    @Test
    void inconsistentBoundsAreAProgrammingErrorNotASilentPass() {
        assertThatThrownBy(() -> Tuning.intBetween("app.x.rows", 3, 5, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("min");
    }
}
