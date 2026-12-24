// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.port.SecretsProvider;
import de.dappit.iron.port.TenantContextPort;
import de.dappit.iron.util.OneLine;

/**
 * The residency rule: a REGION-PINNED tenant may only resolve registry entries that are proven to
 * live in its region. Pure and total, so the decision is testable without Vault, a mesh, or a second region.
 *
 * <p>It belongs to ONE layer (the shared {@code SecretsProvider} resolve path) rather than to each service,
 * for the same reason the tenant predicate lives in {@code TenantScopedSql}: a rule that every caller must
 * remember is a rule that one caller will forget, and the failure is invisible until an auditor asks.
 *
 * <p><b>The four cases, and why the awkward one is a refusal:</b>
 * <ul>
 *   <li>tenant UNPINNED → allow, but only when an operator WROTE the unpin: a tenant scope with no binding at
 *       all is refused by {@link #checkTenant} ("no binding" is not "unpinned"). The
 *       single-tenant default scope may declare its region at {@link SecretsProvider#DEFAULT_SCOPE_BINDING}; it stays
 *       exempt only while it declares none.</li>
 *   <li>tenant pinned, entry in the SAME region → allow.</li>
 *   <li>tenant pinned, entry in ANOTHER region → refuse. The case the rule exists for.</li>
 *   <li>tenant pinned, entry UNPINNED → <b>refuse.</b> This is the one worth arguing about. Allowing it
 *       would make the guarantee "we checked the entries that happened to declare themselves", which is
 *       indistinguishable from a real guarantee right up until it matters. Pinning a tenant is a
 *       deliberate act; it means every datasource that tenant touches must say where it lives.</li>
 * </ul>
 */
public final class RegionResidencyGuard {

    /** Thrown when a pinned tenant would have been served an entry it cannot prove is in-region. */
    public static class ResidencyViolationException extends RuntimeException {
        public ResidencyViolationException(String message) {
            super(message);
        }
    }

    private RegionResidencyGuard() {
    }

    /**
     * Refuse unless {@code entryRegion} is proven to satisfy {@code tenantRegion}.
     *
     * @param tenantRegion the tenant's declared region, or null/blank when the tenant is unpinned
     * @param entryRegion  the registry entry's declared region, or null/blank when unpinned
     * @param tenant       named in the refusal so an operator knows whose request was stopped
     * @param entryId      the datasource/catalog id, named so the fix is obvious
     * @throws ResidencyViolationException when a pinned tenant's request cannot be proven in-region
     */
    public static void check(String tenantRegion, String entryRegion, String tenant, String entryId) {
        enforce(tenantRegion, entryRegion, "tenant '" + tenant + "'", entryId, "serve",
                "Declare the entry's region in the registry, or unpin the tenant.");
    }

    /**
     * Refuse a COPY whose target cannot be proven to live where its source does (figures
     * never cross regions). The same decision as {@link #check}, with the SOURCE datasource standing where the tenant
     * stands: a source pinned to a region may only be copied into a target that declares that same region; a target that
     * declares none is refused, never assumed in-region; a source that declares none is unconstrained, so every
     * deployment that never opted in to residency copies exactly as before.
     *
     * @param sourceRegion the source datasource's declared region, or null/blank when it declares none
     * @param targetRegion the target datasource's declared region, or null/blank when it declares none
     * @param sourceId     named in the refusal
     * @param targetId     named in the refusal, so the fix is obvious
     * @throws ResidencyViolationException when the copy could cross a region
     */
    public static void checkCopy(String sourceRegion, String targetRegion, String sourceId, String targetId) {
        enforce(sourceRegion, targetRegion, "source datasource '" + sourceId + "'", targetId, "copy",
                "Declare the target's region in the registry, or copy into a target in the source's region.");
    }

    /** The ONE decision behind {@link #check} and {@link #checkCopy}; only the wording differs. */
    private static void enforce(String pinnedRegion, String entryRegion, String pinnedSubject, String entryId,
            String verb, String howToFix) {
        String pinned = normalize(pinnedRegion);
        if (pinned == null) {
            return;   // residency is opt-in: an unpinned subject is unconstrained, exactly as before
        }
        String entry = normalize(entryRegion);
        if (entry == null) {
            throw new ResidencyViolationException(OneLine.of(
                    pinnedSubject + " is pinned to region '" + pinnedRegion.trim() + "' but datasource '"
                    + entryId + "' declares no region — refusing rather than assuming it is in-region. "
                    + howToFix));
        }
        if (!pinned.equals(entry)) {
            throw new ResidencyViolationException(OneLine.of(
                    pinnedSubject + " is pinned to region '" + pinnedRegion.trim() + "' but datasource '"
                    + entryId + "' lives in '" + entryRegion.trim() + "' — refusing to " + verb
                    + " across regions."));
        }
    }

    /** What a scope's residency binding IS: a declared region, an operator-written unpin, or nothing at all. */
    public enum BindingState {
        /** A region is declared: the scope may only resolve entries proven to live there. */
        PINNED,
        /** An operator wrote an empty region (or the literal {@code unpinned}): an answer, and unconstrained. */
        UNPINNED,
        /** No {@code tenants/<scope>} binding exists: a tenant scope is REFUSED, never read as unpinned. */
        NO_BINDING
    }

    /**
     * The state of {@code tenant}'s binding, from {@link SecretsProvider#readTenantRegion} and, only when that reads
     * empty, {@link SecretsProvider#hasTenantBinding} — a pinned tenant costs no extra read, and a failure of either
     * propagates ("could not tell" is never "there is none"). A blank tenant is the single-tenant default.
     */
    public static BindingState bindingState(SecretsProvider secrets, String tenant) {
        return bindingState(secrets, tenant, secrets.readTenantRegion(tenant));
    }

    /** As above, for a caller that already read {@code tenantRegion} and must not read it twice. */
    public static BindingState bindingState(SecretsProvider secrets, String tenant, String tenantRegion) {
        if (normalize(tenantRegion) != null) {
            return BindingState.PINNED;
        }
        return secrets.hasTenantBinding(tenant) ? BindingState.UNPINNED : BindingState.NO_BINDING;
    }

    /**
     * The guard for a tenant SCOPE, as the resolve paths call it: refuse when the scope has
     * no residency binding at all ({@code tenants/<scope>} absent), else {@link #check} against the binding.
     *
     * <p>"No binding" and "explicitly unpinned" read the same through {@link SecretsProvider#readTenantRegion}
     * (both null), so the difference is asked of {@link #bindingState}, which consults
     * {@link SecretsProvider#hasTenantBinding} only when the region is empty: a pinned tenant costs no extra read.
     * Unpinned is an answer only when an operator writes it (an empty region);
     * nothing writes it on the operator's behalf.
     *
     * <p>A blank scope is the single-tenant default. It may DECLARE a region at
     * {@link SecretsProvider#DEFAULT_SCOPE_BINDING}, and the provider answers {@code readTenantRegion(blank)} from
     * there, so a declared default scope is judged exactly like a pinned tenant, and one whose declaration cannot be
     * read propagates the failure. It stays exempt only while it declares NOTHING (the provider announces that once at
     * boot): an undeclared default scope has no binding to refuse, whereas a tenant scope always has to say.
     *
     * @throws ResidencyViolationException when the scope has no binding, or the binding cannot be proven satisfied
     */
    public static void checkTenant(SecretsProvider secrets, String tenant, String entryRegion, String entryId) {
        boolean scoped = tenant != null && !tenant.isBlank();
        if (scoped && SecretsProvider.DEFAULT_SCOPE_BINDING.equals(tenant.trim())) {
            throw new ResidencyViolationException(OneLine.of(
                    "'" + SecretsProvider.DEFAULT_SCOPE_BINDING + "' is reserved for the single-tenant default scope's "
                    + "residency declaration and is not a tenant scope — refusing to place '" + entryId + "' under it."));
        }
        String tenantRegion = secrets.readTenantRegion(tenant);
        if (scoped && bindingState(secrets, tenant, tenantRegion) == BindingState.NO_BINDING) {
            throw new ResidencyViolationException(OneLine.of(
                    "tenant '" + tenant.trim() + "' has no residency binding (tenants/" + tenant.trim()
                    + "#region) — refusing to place '" + entryId + "' rather than treating no answer as "
                    + "'unpinned'. An operator must declare the tenant's region, or write 'unpinned' explicitly "
                    + "(setTenantResidency with an empty region)."));
        }
        check(tenantRegion, entryRegion, TenantContextPort.orDefault(tenant), entryId);
    }

    /**
     * The comparable form of a declared region, or {@code null} for "no region declared".
     *
     * <p><b>Both sides go through this, and that symmetry is the point.</b> Trimming only the entry made an
     * invisible trailing space in a tenant's Vault value refuse every datasource including its own; lowering
     * only during comparison let {@code EU-Central-1} and {@code eu-central-1} pass the guard as equal and
     * then appear as two separate regions in the residency report. One rule, applied to both, used for both
     * the decision and the evidence.
     *
     * <p>The literal sentinel {@code "unpinned"} maps to "no region declared" wherever it appears. It is what
     * {@code regionOrUnpinned()} emits, so it WILL be read back from somewhere eventually — and a tenant
     * whose secret says {@code region: unpinned} must mean "not pinned", never "pinned to a region named
     * unpinned", which would refuse every real datasource including the ones in its own region.
     */
    public static String normalize(String region) {
        if (region == null || region.isBlank()) {
            return null;
        }
        String trimmed = region.trim().toLowerCase(java.util.Locale.ROOT);
        return DatasourceRegistryEntry.UNPINNED.equals(trimmed) ? null : trimmed;
    }
}
