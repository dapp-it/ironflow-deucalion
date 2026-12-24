// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Locale;

public enum ExecutionPolicy {
    TRUNCATE_THEN_INSERT,
    DROP_AND_RECREATE,
    APPEND_ONLY,
    DROP_IF_EXISTS,

    /**
     * @deprecated The ingestion engine (Iceberg vs JDBC) is now auto-selected from
     *   the target datasource type — see {@link TargetType}. This value is kept
     *   for backward compatibility with job records already persisted in the database.
     *   New code should pass {@code null} (no policy) and let the engine be resolved
     *   automatically. Incoming {@code NATIVE_EXTRACT} is treated as {@code null}.
     */
    @Deprecated
    NATIVE_EXTRACT;

    /** Default policy when none is specified. Centralised so call sites stop
     *  hand-rolling {@code policy == null ? TRUNCATE_THEN_INSERT : policy}. */
    public static final ExecutionPolicy DEFAULT = TRUNCATE_THEN_INSERT;

    /**
     * Returns {@code policy} when non-null, otherwise {@link #DEFAULT}.
     * Used to dedupe the {@code policy == null ? TRUNCATE_THEN_INSERT : policy}
     * pattern across the ingestion engines.
     */
    public static ExecutionPolicy orDefault(ExecutionPolicy policy) {
        return policy == null ? DEFAULT : policy;
    }

    /**
     * The policy a row records, refused by name when there is none. A repository that wrote
     * {@code orDefault(policy)} into a table-run or job row answered a missing policy with {@link #DEFAULT}, which TRUNCATES the
     * target — and a retry or an approval later re-enqueues from exactly that row. The caller owns the choice (the operator's
     * setting, the request, or a stated constant for a run that executes no write); a store only records it.
     *
     * @param what what the row is, for the refusal's text (a job id, a table run)
     * @throws IllegalArgumentException {@code EXECUTION_POLICY_MISSING: …} when {@code policy} is null
     */
    public static ExecutionPolicy require(ExecutionPolicy policy, String what) {
        if (policy == null) {
            throw new IllegalArgumentException("EXECUTION_POLICY_MISSING: " + what + " was given no execution policy; the caller "
                    + "chooses one (the operator's setting or the request) — it is never assumed, because " + DEFAULT
                    + " would truncate the target");
        }
        return policy;
    }

    /** The policies an operator may choose: the only values the {@code executionPolicyDefault} setting accepts. */
    public static final java.util.List<ExecutionPolicy> ACTIVE =
            java.util.List.of(TRUNCATE_THEN_INSERT, DROP_AND_RECREATE, APPEND_ONLY);

    /**
     * The operator's configured default, parsed strictly. Anything that is not an {@link #ACTIVE}
     * policy is refused: this value decides whether a target is truncated, so a garbled or retired value must
     * stop the launch, never fall back to {@link #DEFAULT} unseen.
     *
     * @throws IllegalArgumentException when {@code raw} is blank or not an active policy
     */
    public static ExecutionPolicy requireActive(String raw, String settingName) {
        ExecutionPolicy parsed;
        try {
            parsed = fromNullable(raw);
        } catch (IllegalArgumentException ex) {
            parsed = null;
        }
        if (parsed == null || !ACTIVE.contains(parsed)) {
            throw new IllegalArgumentException(OneLine.of(settingName + " must be one of " + ACTIVE + ", got '" + raw + "'"));
        }
        return parsed;
    }

    /**
     * The policy a launch runs with and persists: the caller's choice when present, otherwise the operator's
     * configured default. Unlike {@link #orDefault} the fallback is the validated setting, not a
     * code constant.
     */
    public static ExecutionPolicy resolve(ExecutionPolicy requested, String configuredDefault) {
        return requested != null ? requested : requireActive(configuredDefault, "executionPolicyDefault");
    }

    /**
     * Parses a policy string, returning {@code null} for blank/null input.
     * Callers that previously relied on the default ({@code NATIVE_EXTRACT}) should
     * instead rely on target-type-based engine routing in {@link TargetType}.
     */
    public static ExecutionPolicy fromNullable(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        ExecutionPolicy p = ExecutionPolicy.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        // Treat deprecated NATIVE_EXTRACT as null — engine is resolved by target type
        return p == NATIVE_EXTRACT ? null : p;
    }
}