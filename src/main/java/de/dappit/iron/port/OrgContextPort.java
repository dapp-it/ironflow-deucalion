// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.tenancy.OwnerName;
import reactor.core.publisher.Mono;

/**
 * Resolves the organization for the current request/operation — the platform's TOP-LEVEL isolation
 * dimension, above tenant ({@code org → tenant → resource}). Mirrors {@link TenantContextPort}: a single
 * nullable {@code orgId} is threaded request → header → Reactor context → Vault path (and Polaris/Pulsar
 * namespaces), so org isolation is an adapter, not a cross-service retrofit.
 *
 * <p>Pure domain contract (only reactor). The default adapter, for a program without organisations, always returns
 * {@link #DEFAULT_ORG}. With organisations the gateway stamps {@link #ORG_HEADER} from the verified {@code org} claim and
 * {@code currentOrg()} reads it from the Reactor context; it never errors — absent context falls back to
 * {@link #DEFAULT_ORG}.
 */
public interface OrgContextPort {

    /** The implicit default org — also the Vault base-path default, so existing single-org paths are
     *  unchanged (secret/iron-flow/…). Shares the value of {@link TenantContextPort#DEFAULT_TENANT}. */
    String DEFAULT_ORG = TenantContextPort.DEFAULT_TENANT;

    /** Header the gateway stamps (from the verified JWT org claim) and downstream services read. */
    String ORG_HEADER = "X-Org-Id";

    /** Reactor context key the downstream org filter populates from {@link #ORG_HEADER}. */
    String ORG_CONTEXT_KEY = "iron.org.id";

    /** The JWT claim carrying the org id; the gateway maps it to {@link #ORG_HEADER}. */
    String ORG_CLAIM = "org";

    /** The current org id; defaults to {@link #DEFAULT_ORG} when none is in context. */
    Mono<String> currentOrg();

    /**
     * The wire/storage form of an org: {@code null} for the default (or absent) org, the org id otherwise —
     * so a default-org request keeps the existing Vault base-path and byte-identical behaviour; only a
     * non-default org prepends an {@code <org>/} path segment.
     */
    static String nullIfDefault(String org) {
        return (org == null || org.isBlank() || DEFAULT_ORG.equals(org)) ? null : org;
    }

    /**
     * The combined Vault path scope for an org + tenant — org is the TOP-LEVEL segment, above tenant. This
     * is what callers pass as the Vault base-path segment; {@code null} means "default" (the Vault adapter
     * then uses its configured base-path, so single-org/single-tenant stays byte-identical).
     * <ul>
     *   <li>default org, default tenant → {@code null}</li>
     *   <li>default org, tenant {@code t} → {@code t} (existing multi-tenant path)</li>
     *   <li>org {@code o}, default tenant → {@code o}</li>
     *   <li>org {@code o}, tenant {@code t} → {@code o/t}</li>
     * </ul>
     * A name {@link OwnerName} refuses is refused here too: a stored job brings its names as parameters, past every filter.
     */
    static String vaultScope(String org, String tenant) {
        String o = OwnerName.require("organisation", nullIfDefault(org));
        String t = OwnerName.require("tenant", TenantContextPort.nullIfDefault(tenant));
        if (o == null) {
            return t;
        }
        return (t == null) ? o : o + "/" + t;
    }
}

