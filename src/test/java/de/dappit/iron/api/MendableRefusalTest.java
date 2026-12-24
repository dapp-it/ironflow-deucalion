// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import de.dappit.iron.api.IngestionStartRequest.PartitioningOptions;
import de.dappit.iron.api.dto.FilteredRerunInputDto;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.TargetCollision;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** What a caller sent wrong is refused as a {@link MendableRefusal}, in a sentence with no class name in it. */
class MendableRefusalTest {

    private static void refusedAs(MendableRefusal.Kind kind, String part, ThrowingCallable call) {
        assertThat(catchThrowable(call)).isInstanceOfSatisfying(MendableRefusal.class, refusal -> {
            assertThat(refusal.refusalKind()).isEqualTo(kind);
            assertThat(refusal.sentence()).contains(part).doesNotContain("de.dappit").doesNotContain("Exception");
        });
    }

    @Test
    void aWrongValueOfTheRequestIsOne() {
        MendableRefusal.Kind wrong = MendableRefusal.Kind.WRONG_VALUE;
        refusedAs(wrong, "RANGE, LIST or HASH", () -> new PartitioningOptions("SIDEWAYS", List.of("id")).requireValid());
        refusedAs(wrong, "must not be empty", () -> new PartitioningOptions("LIST", List.of()).requireValid());
        refusedAs(wrong, "partitioning column 'id;'", () -> new PartitioningOptions("LIST", List.of("id;")).requireValid());
        refusedAs(wrong, "these tables cannot", () -> TablePolicyOverrides.requireAllowed(false, List.of("s.t")));
        refusedAs(wrong, "'EMPTY_IT' is not known", () -> RequestRefusedException.requirePolicy("EMPTY_IT"));
        refusedAs(wrong, "'EMPTY_IT' is not known",
                () -> new FilteredRerunInputDto(null, null, null, null, "EMPTY_IT", null).toRequest());
    }

    @Test
    void aKnownPolicyOrNoneIsReadAsBefore() {
        assertThat(RequestRefusedException.requirePolicy(" append_only ")).isEqualTo(ExecutionPolicy.APPEND_ONLY);
        assertThat(RequestRefusedException.requirePolicy(null)).isNull();
    }

    @Test
    void aTargetAnotherSourceWritesIsAPrecondition() {
        refusedAs(MendableRefusal.Kind.PRECONDITION, "'a', 'b'", () -> TargetCollision.require("b", "hub", "sales", List.of("a")));
    }

    @Test
    void whatAStoredRowOrASettingHoldsIsNotTheCallersToMend() {
        assertThatThrownBy(() -> ExecutionPolicy.fromNullable("EMPTY_IT")).isNotInstanceOf(MendableRefusal.class);
        assertThatThrownBy(() -> ExecutionPolicy.requireActive("EMPTY_IT", "executionPolicyDefault")).isNotInstanceOf(MendableRefusal.class);
    }
}
