// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Set;

/**
 * An "extra table" joined to a base dimension table: the extra
 * table extends the dimension with more carry-through columns, joined on
 * {@code dim.<baseJoinColumn> = extra.<extraJoinColumn>} (both sides explicitly configured). Extra
 * tables are DISCOVERED like everything else — a run silently skips an extra table whose table or
 * join columns are absent from the executed schema (its carry-throughs drop out with it).
 *
 * @param table               the extra table name (required)
 * @param baseJoinColumn      join column on the BASE dimension table (required)
 * @param extraJoinColumn     join column on the extra table (required)
 * @param carryThroughColumns the AVAILABLE carry-through set from this extra table; a named
 *                            aggregation picks a subset via its {@code extraCarryThroughColumns}
 * @param joinTo              for a snowflake depth ≥ 2: the relation this extra joins ONTO —
 *                            null/blank/"dim" ⇒ the base dimension table (the pre-existing shape),
 *                            "fact" ⇒ the fact table, or the NAME of an extra table configured
 *                            EARLIER in the list. {@code baseJoinColumn} then names the join column
 *                            on THAT relation. An unresolvable reference skips the extra (with its
 *                            carry-throughs), like an undiscovered table always has.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DimensionExtraTable(
        String table,
        String baseJoinColumn,
        String extraJoinColumn,
        Set<String> carryThroughColumns,
        String joinTo
) {
    /** Back-compat constructor (extras always joined the base dimension — the older shape). */
    public DimensionExtraTable(String table, String baseJoinColumn, String extraJoinColumn,
                               Set<String> carryThroughColumns) {
        this(table, baseJoinColumn, extraJoinColumn, carryThroughColumns, null);
    }

    /** True when the minimum join wiring is present. */
    public boolean isComplete() {
        return table != null && !table.isBlank()
                && baseJoinColumn != null && !baseJoinColumn.isBlank()
                && extraJoinColumn != null && !extraJoinColumn.isBlank();
    }
}
