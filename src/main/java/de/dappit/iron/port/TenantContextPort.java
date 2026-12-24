// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import reactor.core.publisher.Mono;

/**
 * Resolves the tenant for the current request/operation. A single nullable
 * {@code tenantId} is threaded request → Pulsar envelope → Vault base-path so multi-tenancy can be
 * added later as an adapter instead of a cross-service retrofit.
 *
 * <p>Pure domain contract — no Spring/Keycloak types (only reactor). The default adapter
 * (selected by {@code app.tenancy.mode=single}) always returns
 * {@link #DEFAULT_TENANT}, the declared single tenant. The multi-tenant adapter reads the Reactor context
 * populated upstream (gateway filter) and answers the request's tenant or an ERROR: in multi mode a missing
 * tenant is never substituted by {@link #DEFAULT_TENANT}, because that value is the platform's own
 * Vault scope ({@link #nullIfDefault}).
 */
public interface TenantContextPort {

    /** The implicit single tenant — also the Vault base-path and Pulsar envelope default. */
    String DEFAULT_TENANT = "iron-flow";

    /** Header the gateway stamps (from the verified JWT tenant claim in multi mode) and downstream
     *  services read. Client-supplied values are overwritten at the gateway, never trusted. */
    String TENANT_HEADER = "X-Tenant-Id";

    /** Reactor context key the downstream tenant filter populates from {@link #TENANT_HEADER}; the
     *  multi-tenant adapter reads it via {@code Mono.deferContextual}. */
    String TENANT_CONTEXT_KEY = "iron.tenant.id";

    /** JWT claim carrying the tenant id (multi mode); the gateway maps it to {@link #TENANT_HEADER}. */
    String TENANT_CLAIM = "tenant";

    /**
     * The explicit service scope: what the gateway stamps in multi mode for a token
     * that carries no {@link #TENANT_CLAIM} but whose {@code azp} is a declared service client. It is NOT a tenant
     * and never the platform tenant, and no tenant can be named it (parentheses are in no tenant's name: {@link de.dappit.iron.tenancy.OwnerName}): a
     * tenant-scoped operation under it is refused, exactly like one with no tenant at all.
     */
    String SERVICE_SCOPE = "(service)";

    /**
     * The current tenant id. Single mode: {@link #DEFAULT_TENANT}. Multi mode: the request's tenant, or an error
     * when the request carries none, carries {@link #SERVICE_SCOPE} or carries {@link #DEFAULT_TENANT}; never a
     * substituted default.
     */
    Mono<String> currentTenant();

    /**
     * The wire/storage form of a tenant: {@code null} for the default (or absent) tenant, the tenant
     * id otherwise. A default-tenant request keeps the configured Vault base-path and the bare
     * (shared) secret cache key, so single-tenant stays byte-identical; only a non-default tenant
     * propagates. Both the dispatch producer (envelope stamping) and the synchronous discovery path
     * route through this so they agree on when a tenant is "real".
     */
    static String nullIfDefault(String tenant) {
        return (tenant == null || tenant.isBlank() || DEFAULT_TENANT.equals(tenant)) ? null : tenant;
    }

    /**
     * The current tenant of {@code port}, or an error when no port is wired: a service whose rows are keyed by
     * tenant never falls back to {@link #DEFAULT_TENANT} for a missing port, and never adds a
     * {@code defaultIfEmpty} the port cannot need (it never completes empty).
     */
    static Mono<String> current(TenantContextPort port) {
        return port == null
                ? Mono.error(new IllegalStateException("no tenant port is wired, so the tenant cannot be resolved"))
                : port.currentTenant();
    }

    /**
     * {@code tenant} itself, or an {@link IllegalArgumentException} naming {@code what}: for a store whose rows are
     * keyed by tenant, an absent tenant is refused, never stored as the {@link #DEFAULT_TENANT}. A caller
     * holding the wire form ({@link #nullIfDefault}) decodes it with {@link #orDefault} first, on purpose.
     */
    static String require(String tenant, String what) {
        if (tenant == null || tenant.isBlank()) {
            throw new IllegalArgumentException(what + " names no tenant; it is refused rather than stored as '"
                    + DEFAULT_TENANT + "'");
        }
        return tenant;
    }

    /**
     * The tenant of a request {@code scope} as a row stores it: the scope itself, or {@link #DEFAULT_TENANT} for the
     * single tenant (a null or blank scope). The scope travels as a parameter where the Reactor context does not reach
     * (an executor thread), and this is how it becomes the value a row is stamped with.
     */
    static String orDefault(String scope) {
        return (scope == null || scope.isBlank()) ? DEFAULT_TENANT : scope;
    }
}
