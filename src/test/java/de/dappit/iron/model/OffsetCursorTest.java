// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

/**
 * ONE offset-cursor codec for every connection (REST and GraphQL). A cursor
 * nobody can read used to restart the list at offset 0 — a client following a stale or hand-edited cursor was silently
 * served page one again, forever. Absent is the start; malformed is refused, naming the problem and never the value.
 */
class OffsetCursorTest {

    @Test
    void anAbsentOrBlankCursorIsTheStart() {
        assertThat(OffsetCursor.decode(null)).isZero();
        assertThat(OffsetCursor.decode("")).isZero();
        assertThat(OffsetCursor.decode("   ")).isZero();
    }

    @Test
    void aCursorRoundTripsAndKeepsTheExistingWireEncoding() {
        assertThat(OffsetCursor.decode(OffsetCursor.encode(25))).isEqualTo(25);
        assertThat(OffsetCursor.encode(7)).isEqualTo(Base64.getEncoder().encodeToString("offset:7".getBytes()));
    }

    @Test
    void aMalformedCursorIsRefusedNeverRestartedAtZero() {
        for (String bad : new String[] {"not-base64!!", Base64.getEncoder().encodeToString("page:2".getBytes()),
                Base64.getEncoder().encodeToString("offset:abc".getBytes()),
                Base64.getEncoder().encodeToString("offset:-3".getBytes()),
                Base64.getEncoder().encodeToString("offset:".getBytes())}) {
            assertThatThrownBy(() -> OffsetCursor.decode(bad)).as(bad).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("cursor").hasMessageNotContaining(bad);
        }
    }
}
