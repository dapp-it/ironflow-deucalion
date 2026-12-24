// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.util.OneLine;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What the {@code executionPolicyAllowPerTableOverride} setting governs: a table that asks for a policy
 * other than the one its job runs with. Every launch path asks here, so all read the same definition of an "override" and
 * refuse it the same way.
 */
public final class TablePolicyOverrides {

    private TablePolicyOverrides() {
    }

    /**
     * {@code schema.table} of every table whose own policy differs from the job's RESOLVED policy, sorted. A table
     * with no policy of its own inherits the job's, and a table that names the job's policy changes nothing: neither
     * is an override. When a table is listed twice the last entry wins, as the launch path resolves it.
     */
    public static List<String> overriddenTables(
            List<IngestionStartRequest.TablePolicyOverride> tablePolicies, ExecutionPolicy jobPolicy) {
        return List.copyOf(effective(tablePolicies, jobPolicy).keySet());
    }

    /**
     * The overrides that travel with a job (persisted on its row, carried in the dispatch): {@code schema.table}
     * to the policy NAME, for exactly the tables {@link #overriddenTables} lists, sorted by key. Empty when there
     * is nothing to carry, so an ordinary launch changes neither the row nor the message.
     *
     * @throws RequestRefusedException when a table asks for {@link ExecutionPolicy#NATIVE_EXTRACT}: it says nothing about
     *         the target table, so the run could only ignore it. It names every such table. A row stored long ago is
     *         still read ({@link #parse}).
     */
    public static Map<String, String> effective(
            List<IngestionStartRequest.TablePolicyOverride> tablePolicies, ExecutionPolicy jobPolicy) {
        if (tablePolicies == null || tablePolicies.isEmpty()) {
            return Map.of();
        }
        Map<String, ExecutionPolicy> lastWins = new LinkedHashMap<>();
        for (IngestionStartRequest.TablePolicyOverride tp : tablePolicies) {
            lastWins.put(tp.schema() + "." + tp.table(), tp.executionPolicy());
        }
        List<String> retired = lastWins.entrySet().stream()
                .filter(asked -> asked.getValue() == ExecutionPolicy.NATIVE_EXTRACT)
                .map(Map.Entry::getKey).sorted().toList();
        if (!retired.isEmpty()) {
            throw new RequestRefusedException("NATIVE_EXTRACT is no policy a table can run with, and these tables ask for it: "
                    + retired + ". Name one of " + ExecutionPolicy.ACTIVE + ", or none to run the job's policy.");
        }
        Map<String, String> overrides = new TreeMap<>();
        lastWins.forEach((key, policy) -> {
            if (policy != null && policy != jobPolicy) {
                overrides.put(key, policy.name());
            }
        });
        return overrides.isEmpty() ? Map.of() : java.util.Collections.unmodifiableMap(overrides);
    }

    /** The carried form back to launch requests (a rerun or the next occurrence of a schedule re-launches them). */
    public static List<IngestionStartRequest.TablePolicyOverride> toOverrides(Map<String, String> carried) {
        Map<String, ExecutionPolicy> parsed = parse(carried);
        List<IngestionStartRequest.TablePolicyOverride> out = new ArrayList<>(parsed.size());
        parsed.forEach((key, policy) -> {
            int dot = key.indexOf('.');
            out.add(new IngestionStartRequest.TablePolicyOverride(key.substring(0, dot), key.substring(dot + 1), policy));
        });
        return out;
    }

    /** A schema or table name as the launch request admits it ({@link IngestionStartRequest.TablePolicyOverride}). */
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");

    /**
     * Reads a carried override map strictly. Every entry that cannot be read is named in ONE refusal, because the
     * map decides whether a target is truncated: an entry that is skipped runs its table under the job's policy.
     *
     * @throws IllegalArgumentException naming each entry whose key is not {@code schema.table} or whose value is not
     *         a policy a table can run with
     */
    public static Map<String, ExecutionPolicy> parse(Map<String, String> carried) {
        if (carried == null || carried.isEmpty()) {
            return Map.of();
        }
        Map<String, ExecutionPolicy> parsed = new TreeMap<>();
        List<String> unreadable = new ArrayList<>();
        carried.forEach((key, value) -> {
            ExecutionPolicy policy = null;
            try {
                policy = ExecutionPolicy.fromNullable(value);
            } catch (IllegalArgumentException notAPolicy) {
                // named below with the key it belongs to
            }
            String[] parts = key == null ? new String[0] : key.split("\\.", -1);
            boolean shaped = parts.length == 2 && IDENTIFIER.matcher(parts[0]).matches()
                    && IDENTIFIER.matcher(parts[1]).matches();
            if (!shaped || policy == null) {
                unreadable.add(key + "=" + value);
            } else {
                parsed.put(key, policy);
            }
        });
        if (!unreadable.isEmpty()) {
            throw new IllegalArgumentException(OneLine.of("these per-table execution policies cannot be applied (each must be "
                    + "schema.table mapped to a policy name): " + unreadable.stream().sorted().toList()));
        }
        return parsed;
    }

    /**
     * The overrides a run can apply: {@link #parse} plus the check that every named table is one this run transfers.
     * A policy naming a table the run does not reach (another schema, a table the regex or the exclusion list drops,
     * a typo) can never take effect, and saying nothing would present the job's policy as the operator's choice.
     *
     * @param schema the job's schema
     * @param tables the bare names of the tables the run transfers
     * @throws IllegalArgumentException naming the entries that match no table of the run
     */
    public static Map<String, ExecutionPolicy> requireApplicable(
            Map<String, String> carried, String schema, Collection<String> tables) {
        Map<String, ExecutionPolicy> parsed = parse(carried);
        List<String> stray = parsed.keySet().stream()
                .filter(key -> !tables.stream().anyMatch(t -> key.equals(schema + "." + t)))
                .toList();
        if (!stray.isEmpty()) {
            throw new IllegalArgumentException(OneLine.of("these per-table execution policies name tables this run does not "
                    + "transfer in schema '" + schema + "', so they cannot be applied: " + stray));
        }
        return parsed;
    }

    /** The policy one table runs with: its own override, else the job's. */
    public static ExecutionPolicy policyFor(
            Map<String, ExecutionPolicy> overrides, String schema, String table, ExecutionPolicy jobPolicy) {
        ExecutionPolicy own = overrides == null ? null : overrides.get(schema + "." + table);
        return own != null ? own : jobPolicy;
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The persisted form (a TEXT column holds it); {@code null} when there is nothing to carry. */
    public static String toJson(Map<String, String> carried) {
        if (carried == null || carried.isEmpty()) {
            return null;
        }
        try {
            return JSON.writeValueAsString(new TreeMap<>(carried));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("per-table execution policies cannot be written: " + e.getMessage(), e);
        }
    }

    /**
     * Reads the persisted form. A null or blank column is "no overrides"; a column that does not parse is an error,
     * never an empty map: the row says the operator asked for overrides, and losing them silently is the defect this
     * class exists to prevent.
     */
    public static Map<String, String> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return java.util.Collections.unmodifiableMap(
                    new TreeMap<>(JSON.readValue(json, new TypeReference<Map<String, String>>() { })));
        } catch (JsonProcessingException | RuntimeException e) {
            throw new IllegalStateException("the stored per-table execution policies cannot be read: " + e.getMessage(), e);
        }
    }

    /**
     * Refuses the launch when the operator switched per-table overrides off and any table still asks for one.
     *
     * @throws RequestRefusedException naming the setting and the tables
     */
    public static void requireAllowed(boolean allowPerTableOverride, List<String> overriddenTables) {
        if (!allowPerTableOverride && !overriddenTables.isEmpty()) {
            throw new RequestRefusedException("executionPolicyAllowPerTableOverride is off, so these tables cannot "
                    + "run a policy other than the job's: " + overriddenTables);
        }
    }
}
