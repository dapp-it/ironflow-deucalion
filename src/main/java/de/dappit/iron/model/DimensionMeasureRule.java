// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * A global dimension-aggregation measure rule. Applies to any fact table whose
 * schema contains all {@link #columns} ("if the column is present, perform the aggregation"). When more
 * than one column is given, the values are <b>concatenated</b> with {@link #delimiter} and the aggregator
 * is applied to the concatenation (concat-then-aggregate): {@code AGG(CONCAT(c1, '<delim>', c2, …))}.
 *
 * @param columns          one or more source columns; multiple ⇒ concatenated before aggregating
 *                         (may be empty only for {@link MeasureAggType#COUNT_STAR})
 * @param aggType          the aggregator (SUM / ARRAY_AGG / ARRAY_AGG_DISTINCT / … — the MeasureAggType set)
 * @param delimiter        concat delimiter when {@code columns.size() > 1} (null/blank ⇒ default "-")
 * @param resultColumnName output column name (null/blank ⇒ derived from the columns + aggType)
 * @param sourceTable      the table the measure columns live on — null/blank ⇒ the FACT table
 *                         (the pre-existing behavior); the base dimension table's name or an extra
 *                         table's name ⇒ that relation's alias. Presence-gated against THAT table's
 *                         discovered columns, like fact measures always were.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DimensionMeasureRule(
        List<String> columns,
        MeasureAggType aggType,
        String delimiter,
        String resultColumnName,
        String sourceTable
) {
    /** Back-compat constructor (fact-sourced measures — the older shape). */
    public DimensionMeasureRule(List<String> columns, MeasureAggType aggType,
                                String delimiter, String resultColumnName) {
        this(columns, aggType, delimiter, resultColumnName, null);
    }

    public String delimiterOrDefault() {
        return (delimiter == null || delimiter.isEmpty()) ? "-" : delimiter;
    }
}
