// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.dappit.iron.api.IngestionStartRequest.TablePolicyOverride;
import de.dappit.iron.model.ExecutionPolicy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What {@code executionPolicyAllowPerTableOverride} governs, and the one refusal both launch paths share. */
class TablePolicyOverridesTest {

    private static final ExecutionPolicy JOB = ExecutionPolicy.APPEND_ONLY;

    @Test
    void onlyATableAskingForADifferentPolicyIsAnOverride() {
        List<String> overridden = TablePolicyOverrides.overriddenTables(List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE),
                new TablePolicyOverride("public", "customers", null),
                new TablePolicyOverride("public", "items", JOB)), JOB);

        assertEquals(List.of("public.orders"), overridden);
    }

    @Test
    void noTablePoliciesMeansNoOverrides() {
        assertEquals(List.of(), TablePolicyOverrides.overriddenTables(null, JOB));
        assertEquals(List.of(), TablePolicyOverrides.overriddenTables(List.of(), JOB));
    }

    @Test
    void theLastEntryForATableWins() {
        assertEquals(List.of(), TablePolicyOverrides.overriddenTables(List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE),
                new TablePolicyOverride("public", "orders", null)), JOB));
        assertEquals(List.of("public.orders"), TablePolicyOverrides.overriddenTables(List.of(
                new TablePolicyOverride("public", "orders", JOB),
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE)), JOB));
    }

    @Test
    void anOverrideIsRefusedWhenTheSettingIsOff_andNamesTheSettingAndTheTables() {
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> TablePolicyOverrides.requireAllowed(false, List.of("public.a", "public.b")));

        assertTrue(refusal.getMessage().contains("executionPolicyAllowPerTableOverride"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains("public.a") && refusal.getMessage().contains("public.b"),
                refusal.getMessage());
    }

    @Test
    void anOverrideIsAllowedWhenTheSettingIsOn_andNothingToRefuseIsNeverRefused() {
        assertDoesNotThrow(() -> TablePolicyOverrides.requireAllowed(true, List.of("public.a")));
        assertDoesNotThrow(() -> TablePolicyOverrides.requireAllowed(false, List.of()));
    }

    // ---- the overrides that travel with a job -------------------------------------------------------

    @Test
    void theCarriedOverridesAreExactlyTheTablesThatDifferFromTheJob_asPolicyNames() {
        Map<String, String> carried = TablePolicyOverrides.effective(List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE),
                new TablePolicyOverride("public", "customers", null),
                new TablePolicyOverride("public", "items", JOB)), JOB);

        assertEquals(Map.of("public.orders", "DROP_AND_RECREATE"), carried);
        assertEquals(Map.of(), TablePolicyOverrides.effective(null, JOB));
        assertEquals(Map.of(), TablePolicyOverrides.effective(List.of(
                new TablePolicyOverride("public", "items", JOB)), JOB), "naming the job's own policy carries nothing");
    }

    @Test
    void theCarriedOverridesRoundTripThroughTheLaunchRequestAndThroughJson() {
        Map<String, String> carried = Map.of("public.orders", "DROP_AND_RECREATE", "public.items", "TRUNCATE_THEN_INSERT");

        assertEquals(carried, TablePolicyOverrides.fromJson(TablePolicyOverrides.toJson(carried)));
        assertEquals(carried, TablePolicyOverrides.effective(TablePolicyOverrides.toOverrides(carried), JOB),
                "a rerun re-launches the stored overrides and they carry again unchanged");
        assertEquals(null, TablePolicyOverrides.toJson(Map.of()), "nothing to carry is a NULL column");
        assertEquals(Map.of(), TablePolicyOverrides.fromJson(null));
        assertEquals(Map.of(), TablePolicyOverrides.fromJson("  "));
    }

    @Test
    void aStoredValueThatCannotBeReadIsAnErrorNeverAnEmptyMap() {
        IllegalStateException unreadable = assertThrows(IllegalStateException.class,
                () -> TablePolicyOverrides.fromJson("{not json"));
        assertTrue(unreadable.getMessage().contains("cannot be read"), unreadable.getMessage());
    }

    @Test
    void anEntryThatCannotBeAppliedIsNamedNotSkipped() {
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, () -> TablePolicyOverrides.parse(Map.of(
                "public.orders", "NO_SUCH_POLICY",
                "public.legacy", "NATIVE_EXTRACT",
                "not-a-qualified-name", "APPEND_ONLY",
                "public.fine", "APPEND_ONLY")));

        String message = refusal.getMessage();
        assertTrue(message.contains("public.orders=NO_SUCH_POLICY"), message);
        assertTrue(message.contains("public.legacy=NATIVE_EXTRACT"), message);
        assertTrue(message.contains("not-a-qualified-name=APPEND_ONLY"), message);
        assertEquals(false, message.contains("public.fine"), "an applicable entry is not blamed: " + message);
    }

    @Test
    void aPolicyForATableTheRunDoesNotTransferCannotBeApplied_andIsNamed() {
        assertEquals(Map.of("sales.orders", ExecutionPolicy.APPEND_ONLY), TablePolicyOverrides.requireApplicable(
                Map.of("sales.orders", "APPEND_ONLY"), "sales", List.of("orders", "items")));

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> TablePolicyOverrides.requireApplicable(
                        Map.of("sales.ordres", "APPEND_ONLY", "other.orders", "APPEND_ONLY", "sales.orders", "APPEND_ONLY"),
                        "sales", List.of("orders", "items")));
        assertTrue(refusal.getMessage().contains("sales.ordres") && refusal.getMessage().contains("other.orders"),
                refusal.getMessage());
        assertEquals(false, refusal.getMessage().contains("[sales.orders"), refusal.getMessage());
    }

    @Test
    void aTableRunsItsOwnPolicyElseTheJobs() {
        Map<String, ExecutionPolicy> overrides = Map.of("sales.orders", ExecutionPolicy.DROP_AND_RECREATE);

        assertEquals(ExecutionPolicy.DROP_AND_RECREATE, TablePolicyOverrides.policyFor(overrides, "sales", "orders", JOB));
        assertEquals(JOB, TablePolicyOverrides.policyFor(overrides, "sales", "items", JOB));
        assertEquals(JOB, TablePolicyOverrides.policyFor(null, "sales", "orders", JOB));
    }

    // ---- a policy no table can run with --------------------------------------------------------------

    @Test
    void aTableThatAsksForTheRetiredPolicyIsRefused_namingTheTablesAndThePoliciesThereAre() {
        List<TablePolicyOverride> asked = List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.NATIVE_EXTRACT),
                new TablePolicyOverride("public", "items", ExecutionPolicy.DROP_AND_RECREATE),
                new TablePolicyOverride("public", "customers", ExecutionPolicy.NATIVE_EXTRACT));

        RequestRefusedException refusal = assertThrows(RequestRefusedException.class,
                () -> TablePolicyOverrides.effective(asked, JOB));

        assertEquals("NATIVE_EXTRACT is no policy a table can run with, and these tables ask for it: "
                + "[public.customers, public.orders]. Name one of " + ExecutionPolicy.ACTIVE
                + ", or none to run the job's policy.", refusal.getMessage());
        assertEquals(refusal.getMessage(), assertThrows(RequestRefusedException.class,
                () -> TablePolicyOverrides.overriddenTables(asked, JOB)).getMessage(), "both doors of a launch say the same");
        assertThrows(RequestRefusedException.class,
                () -> TablePolicyOverrides.effective(asked, ExecutionPolicy.NATIVE_EXTRACT),
                "a job that names it too does not make it a policy");
    }

    @Test
    void onlyTheLastEntryOfATableIsJudged_soACorrectedRetiredPolicyIsNoReasonToRefuse() {
        assertEquals(Map.of("public.orders", "DROP_AND_RECREATE"), TablePolicyOverrides.effective(List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.NATIVE_EXTRACT),
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE)), JOB));
        assertThrows(RequestRefusedException.class, () -> TablePolicyOverrides.effective(List.of(
                new TablePolicyOverride("public", "orders", ExecutionPolicy.DROP_AND_RECREATE),
                new TablePolicyOverride("public", "orders", ExecutionPolicy.NATIVE_EXTRACT)), JOB));
    }

}
