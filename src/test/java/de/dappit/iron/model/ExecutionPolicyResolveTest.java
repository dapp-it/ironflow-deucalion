// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/** An absent policy takes the operator's validated default, never a code constant. */
class ExecutionPolicyResolveTest {

    @Test
    void anAbsentPolicyTakesTheConfiguredDefault_notTheCodeConstant() {
        assertEquals(ExecutionPolicy.APPEND_ONLY, ExecutionPolicy.resolve(null, "APPEND_ONLY"));
        assertEquals(ExecutionPolicy.DROP_AND_RECREATE, ExecutionPolicy.resolve(null, " drop_and_recreate "));
    }

    @Test
    void aChosenPolicyWinsOverTheConfiguredDefault() {
        assertEquals(ExecutionPolicy.TRUNCATE_THEN_INSERT,
                ExecutionPolicy.resolve(ExecutionPolicy.TRUNCATE_THEN_INSERT, "APPEND_ONLY"));
    }

    @Test
    void aBlankRetiredOrUnknownDefaultIsRefused_neverFallingBackToTruncate() {
        for (String bad : new String[] {null, "", "  ", "NATIVE_EXTRACT", "DROP_IF_EXISTS", "WIPE_EVERYTHING"}) {
            IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                    () -> ExecutionPolicy.resolve(null, bad), String.valueOf(bad));
            assertEquals(true, refusal.getMessage().startsWith("executionPolicyDefault must be one of"),
                    refusal.getMessage());
        }
    }

    @Test
    void thePolicyDoesNotDependOnTheJvmsLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals(ExecutionPolicy.TRUNCATE_THEN_INSERT, ExecutionPolicy.fromNullable("truncate_then_insert"));
        } finally {
            Locale.setDefault(before);
        }
    }
}
