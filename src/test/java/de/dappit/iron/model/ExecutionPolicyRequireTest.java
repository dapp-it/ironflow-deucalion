// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * {@link ExecutionPolicy#require} is what a store records a policy through. A policy it is given comes back as itself
 * (every value, including the retired ones a legacy row may still hold); none is refused by name, with what it was for, and never
 * answered with {@link ExecutionPolicy#DEFAULT}, which truncates the target.
 */
class ExecutionPolicyRequireTest {

    @Test
    void aPolicyComesBackAsItself() {
        for (ExecutionPolicy policy : ExecutionPolicy.values()) {
            assertThat(ExecutionPolicy.require(policy, "job j")).isSameAs(policy);
        }
    }

    @Test
    void noPolicyIsRefusedByNameAndSaysWhatItWasFor() {
        assertThatThrownBy(() -> ExecutionPolicy.require(null, "table run sales.orders of job j-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("EXECUTION_POLICY_MISSING: ")
                .hasMessageContaining("table run sales.orders of job j-1")
                .hasMessageContaining("TRUNCATE_THEN_INSERT would truncate the target");
    }
}
