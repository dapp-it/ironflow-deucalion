// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * The residency decision, pinned case by case.
 *
 * <p>The load-bearing test is {@link #aPinnedTenantIsREFUSEDAnEntryOfUNKNOWNRegion}: the permissive reading
 * of that case produces a system that passes every test here, serves every request, and cannot actually
 * support the claim it exists to make.
 */
class RegionResidencyGuardTest {

    @Test
    void anUNPINNEDTenantIsUnconstrained_todaysBehaviourExactly() {
        // residency is opt-in; nobody is pinned today, so this path must stay wide open
        assertThatCode(() -> RegionResidencyGuard.check(null, null, "iron-flow", "ds-1")).doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.check("", "eu-central-1", "iron-flow", "ds-1"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.check("  ", "us-east-1", "iron-flow", "ds-1"))
                .doesNotThrowAnyException();
    }

    @Test
    void aPinnedTenantMayUseAnEntryInItsOwnRegion() {
        assertThatCode(() -> RegionResidencyGuard.check("eu-central-1", "eu-central-1", "acme", "ds-1"))
                .doesNotThrowAnyException();
        // region names are compared case-insensitively and trimmed — an operator typing "EU-Central-1"
        // has not created a residency violation, and refusing there would teach people to distrust the guard
        assertThatCode(() -> RegionResidencyGuard.check("eu-central-1", " EU-Central-1 ", "acme", "ds-1"))
                .doesNotThrowAnyException();
    }

    @Test
    void aPinnedTenantIsREFUSEDAnEntryInAnotherRegion() {
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", "us-east-1", "acme", "ds-sales"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("acme")          // whose request was stopped
                .hasMessageContaining("eu-central-1")  // what they are pinned to
                .hasMessageContaining("us-east-1")     // where the data actually is
                .hasMessageContaining("ds-sales");     // which entry to fix
    }

    @Test
    void aPinnedTenantIsREFUSEDAnEntryOfUNKNOWNRegion() {
        // THE decision. Permitting this would make the guarantee "we checked the entries that happened to
        // declare themselves" — which looks identical to a real guarantee until someone audits it.
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", null, "acme", "ds-legacy"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("declares no region")
                .hasMessageContaining("refusing rather than assuming")
                // the refusal must say how to fix it, or it just reads as breakage
                .hasMessageContaining("Declare the entry's region");
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", "   ", "acme", "ds-legacy"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class);
    }

    // ── the normalization asymmetries found by probing ───────────────────────

    @Test
    void anINVISIBLETrailingSpaceInTheTenantPinDoesNotRefuseItsOwnRegion() {
        // the entry side was trimmed, the tenant side was not — so a stray space in a Vault value refused
        // EVERY datasource, including the ones sitting in exactly that region, with a message that showed
        // two identical-looking strings
        assertThatCode(() -> RegionResidencyGuard.check(" eu-central-1 ", "eu-central-1", "acme", "ds"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.check("eu-central-1", " eu-central-1 ", "acme", "ds"))
                .doesNotThrowAnyException();
    }

    @Test
    void theLITERALSentinelMeansUNPINNEDOnEitherSide_notARegionCalledUnpinned() {
        // regionOrUnpinned() emits "unpinned", so it will be read back from somewhere eventually. A tenant
        // whose secret says region=unpinned must be UNCONSTRAINED, not pinned to a region nothing lives in
        assertThatCode(() -> RegionResidencyGuard.check("unpinned", "eu-central-1", "acme", "ds"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.check("UNPINNED", null, "acme", "ds"))
                .doesNotThrowAnyException();
        // and an ENTRY carrying the sentinel is undeclared, so a pinned tenant is still refused
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", "unpinned", "acme", "ds"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("declares no region");
    }

    @Test
    void normalizeIsTheONERuleBothTheGuardAndTheLedgerUse() {
        assertThat(RegionResidencyGuard.normalize(" EU-Central-1 ")).isEqualTo("eu-central-1");
        assertThat(RegionResidencyGuard.normalize("unpinned")).isNull();
        assertThat(RegionResidencyGuard.normalize("  ")).isNull();
        assertThat(RegionResidencyGuard.normalize(null)).isNull();
    }

    // ---- no binding is not "unpinned" ----

    private static de.dappit.iron.port.SecretsProvider secrets(String region, boolean bindingExists) {
        de.dappit.iron.port.SecretsProvider s = org.mockito.Mockito.mock(de.dappit.iron.port.SecretsProvider.class);
        org.mockito.Mockito.when(s.readTenantRegion(org.mockito.ArgumentMatchers.any())).thenReturn(region);
        org.mockito.Mockito.when(s.hasTenantBinding(org.mockito.ArgumentMatchers.any())).thenReturn(bindingExists);
        return s;
    }

    @Test
    void aTenantScopeWithNoBindingIsREFUSED_notTreatedAsUnpinned() {
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(secrets(null, false), "acme", "eu-central-1", "ds-1"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("acme")
                .hasMessageContaining("tenants/acme#region")   // the key an operator must write
                .hasMessageContaining("ds-1")
                .hasMessageContaining("write 'unpinned' explicitly");
    }

    @Test
    void anOperatorWrittenUnpinIsAnAnswer_andIsUnconstrained() {
        // an empty or "unpinned" region that EXISTS as a binding
        assertThatCode(() -> RegionResidencyGuard.checkTenant(secrets(null, true), "acme", "us-east-1", "ds-1"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.checkTenant(secrets("unpinned", true), "acme", null, "ds-1"))
                .doesNotThrowAnyException();
    }

    @Test
    void aPinnedScopeIsDecidedByTheRegionAlone_withoutAskingWhetherABindingExists() {
        de.dappit.iron.port.SecretsProvider pinned = secrets("eu-central-1", false);
        assertThatCode(() -> RegionResidencyGuard.checkTenant(pinned, "acme", "eu-central-1", "ds-1"))
                .doesNotThrowAnyException();
        org.mockito.Mockito.verify(pinned, org.mockito.Mockito.never())
                .hasTenantBinding(org.mockito.ArgumentMatchers.any());
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(pinned, "acme", "us-east-1", "ds-1"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class);
    }

    @Test
    void theSingleTenantDefaultScopeStaysExemptWhileItDeclaresNoRegion() {
        // The exemption is the ABSENCE of a declaration, not a property of the scope
        assertThatCode(() -> RegionResidencyGuard.checkTenant(secrets(null, false), null, "eu-central-1", "ds-1"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.checkTenant(secrets(null, false), "  ", null, "ds-1"))
                .doesNotThrowAnyException();
    }

    @Test
    void aDeclaredDefaultScopeIsJudgedLikeAPinnedTenant_theExemptionEndsWithTheDeclaration() {
        // the adapter answers the default scope's declared region through readTenantRegion(blank)
        de.dappit.iron.port.SecretsProvider declared = secrets("eu-central-1", true);
        assertThatCode(() -> RegionResidencyGuard.checkTenant(declared, null, "eu-central-1", "ds-1"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(declared, null, "us-east-1", "ds-1"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("refusing to serve across regions");
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(declared, "   ", null, "ds-1"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("declares no region");
    }

    @Test
    void aDefaultScopeWhoseDeclarationCannotBeReadIsRefused_neverTreatedAsUndeclared() {
        de.dappit.iron.port.SecretsProvider unreadable = secrets(null, false);
        org.mockito.Mockito.when(unreadable.readTenantRegion(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("vault denied"));
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(unreadable, null, "eu-central-1", "ds-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vault denied");
    }

    @Test
    void theReservedDefaultScopeKeyIsNotATenant_soNoTenantCanShareTheDefaultScopesBinding() {
        assertThatThrownBy(() -> RegionResidencyGuard.checkTenant(secrets("eu-central-1", true),
                de.dappit.iron.port.SecretsProvider.DEFAULT_SCOPE_BINDING, "eu-central-1", "ds-1"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("reserved");
    }

    @Test
    void bindingStateTellsNoBindingFromUnpinnedFromPinned() {
        assertThat(RegionResidencyGuard.bindingState(secrets("eu-central-1", true), "acme"))
                .isEqualTo(RegionResidencyGuard.BindingState.PINNED);
        assertThat(RegionResidencyGuard.bindingState(secrets(null, true), "acme"))
                .as("an operator-written unpin: a binding that reads as no region")
                .isEqualTo(RegionResidencyGuard.BindingState.UNPINNED);
        assertThat(RegionResidencyGuard.bindingState(secrets("unpinned", true), "acme"))
                .isEqualTo(RegionResidencyGuard.BindingState.UNPINNED);
        assertThat(RegionResidencyGuard.bindingState(secrets(null, false), "acme"))
                .as("no binding: the tenant is refused, which is not the same answer as unpinned")
                .isEqualTo(RegionResidencyGuard.BindingState.NO_BINDING);
    }

    // ── the COPY: a source's region against its target's ───────────────

    @Test
    void anUNPINNEDSourceMayBeCopiedAnywhere_andNeverNamesTheTargetInARefusal() {
        assertThatCode(() -> RegionResidencyGuard.checkCopy(null, null, "src", "tgt")).doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.checkCopy("", "us-east-1", "src", "tgt")).doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.checkCopy("unpinned", "eu-central-1", "src", "tgt"))
                .doesNotThrowAnyException();
    }

    @Test
    void aPinnedSourceMayBeCopiedIntoATargetOfTheSameRegion_caseAndPaddingAside() {
        assertThatCode(() -> RegionResidencyGuard.checkCopy("eu-central-1", "eu-central-1", "src", "tgt"))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegionResidencyGuard.checkCopy(" EU-Central-1 ", "eu-central-1 ", "src", "tgt"))
                .doesNotThrowAnyException();
    }

    @Test
    void aPinnedSourceIsREFUSEDATargetInAnotherRegion_namingBothDatasourcesAndBothRegions() {
        assertThatThrownBy(() -> RegionResidencyGuard.checkCopy("eu-central-1", "us-east-1", "projA", "hub"))
                .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                .hasMessageContaining("projA").hasMessageContaining("eu-central-1")
                .hasMessageContaining("hub").hasMessageContaining("us-east-1")
                .hasMessageContaining("refusing to copy across regions");
    }

    @Test
    void aPinnedSourceIsREFUSEDATargetOfUNKNOWNRegion_noGuessedDefault() {
        for (String undeclared : new String[] {null, "", "   ", "unpinned"}) {
            assertThatThrownBy(() -> RegionResidencyGuard.checkCopy("eu-central-1", undeclared, "projA", "hub"))
                    .as("target region <%s>", undeclared)
                    .isInstanceOf(RegionResidencyGuard.ResidencyViolationException.class)
                    .hasMessageContaining("hub").hasMessageContaining("declares no region")
                    .hasMessageContaining("refusing rather than assuming")
                    .hasMessageContaining("Declare the target's region");
        }
    }

    @Test
    void theTenantWordingOfTheOriginalCheckIsUnchanged() {
        // check() and checkCopy() share ONE decision; only the subject and the fix differ.
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", "us-east-1", "acme", "ds-sales"))
                .hasMessage("tenant 'acme' is pinned to region 'eu-central-1' but datasource 'ds-sales' lives in "
                        + "'us-east-1' — refusing to serve across regions.");
        assertThatThrownBy(() -> RegionResidencyGuard.check("eu-central-1", null, "acme", "ds-legacy"))
                .hasMessage("tenant 'acme' is pinned to region 'eu-central-1' but datasource 'ds-legacy' declares "
                        + "no region — refusing rather than assuming it is in-region. Declare the entry's region in "
                        + "the registry, or unpin the tenant.");
    }
}
