// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The ONE resource-grant matcher: pure JDK, so every service that decides a grant and every page that shows one agree by
 * construction. Pinned by {@code de/dappit/iron/model/grant-vectors.json} (this jar's resources), which programs in Java,
 * Python and TypeScript replay.
 *
 * <ul>
 *   <li>A grant reads {@code <type>:<id>:<action>} — exactly two colons ({@link #isGrantShaped}); ids use dots
 *       ({@code sales.orders}).</li>
 *   <li>A segment matches exactly, by {@code *} (any), or by a trailing {@code .*} prefix ({@code sales.*} ⊇
 *       {@code sales.orders}, {@code sales.eu.*}) — {@link #segmentMatches}.</li>
 *   <li>A principal's grants are the union of its grants claim ({@code iron_grants}) and its grant-shaped realm roles
 *       (a Keycloak permission is such a role, a policy a group holding them) — {@link #grantsOf}.</li>
 *   <li>The {@value #SUPER_ROLE} realm role is the super-grant: {@link #can} lets it through everything.</li>
 * </ul>
 */
public final class GrantMatcher {

    /** The realm role carrying the super-grant. */
    public static final String SUPER_ROLE = "admin";

    private GrantMatcher() {}

    /** A grant is {@code <type>:<id>:<action>} — exactly two colons. */
    public static boolean isGrantShaped(String value) {
        return value != null && value.chars().filter(c -> c == ':').count() == 2;
    }

    /** Exact, {@code *}, or trailing {@code .*} prefix match (e.g. {@code sales.*} ⊇ {@code sales.orders}). */
    public static boolean segmentMatches(String pattern, String value) {
        if (pattern == null || value == null) {
            return false;
        }
        if ("*".equals(pattern) || pattern.equals(value)) {
            return true;
        }
        if (pattern.endsWith(".*")) {
            return value.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return false;
    }

    /** Whether ONE grant matches {@code type:id:action}, each segment by {@link #segmentMatches}. */
    public static boolean matches(String grant, String type, String id, String action) {
        if (grant == null) {
            return false;
        }
        String[] parts = grant.split(":", 3);
        return parts.length == 3
                && segmentMatches(parts[0], type)
                && segmentMatches(parts[1], id)
                && segmentMatches(parts[2], action);
    }

    /**
     * A principal's effective grants: every entry of its grants claim, then every realm role that is grant-shaped
     * (plain roles such as {@code admin} or {@code viewer} are not grants).
     */
    public static List<String> grantsOf(Collection<?> claimGrants, Collection<String> roles) {
        List<String> grants = new ArrayList<>();
        if (claimGrants != null) {
            claimGrants.forEach(g -> grants.add(String.valueOf(g)));
        }
        if (roles != null) {
            for (String role : roles) {
                if (isGrantShaped(role)) {
                    grants.add(role);
                }
            }
        }
        return grants;
    }

    /** Whether the principal ({@code claimGrants}, {@code roles}) may {@code action} the {@code type} {@code id}. */
    public static boolean can(Collection<?> claimGrants, Collection<String> roles, String type, String id,
                              String action) {
        if (roles != null && roles.contains(SUPER_ROLE)) {
            return true;
        }
        for (String grant : grantsOf(claimGrants, roles)) {
            if (matches(grant, type, id, action)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The NO-AMPLIFICATION ceiling: whether the principal already holds everything {@code wanted}
     * would confer. The super-grant covers everything; a grant-shaped {@code wanted} is covered when ONE held grant
     * matches each of its segments, the wanted segment taken as the value (pattern inclusion: only a held {@code *} or
     * {@code .*} covers a wanted wildcard); anything else is a plain role, covered only by holding it exactly.
     */
    public static boolean covers(Collection<?> claimGrants, Collection<String> roles, String wanted) {
        if (wanted == null || wanted.isEmpty()) {
            return false;
        }
        if (roles != null && roles.contains(SUPER_ROLE)) {
            return true;
        }
        if (!isGrantShaped(wanted)) {
            return roles != null && roles.contains(wanted);
        }
        String[] parts = wanted.split(":", 3);
        for (String held : grantsOf(claimGrants, roles)) {
            if (matches(held, parts[0], parts[1], parts[2])) {
                return true;
            }
        }
        return false;
    }
}
