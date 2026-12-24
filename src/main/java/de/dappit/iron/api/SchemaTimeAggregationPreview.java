// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import java.util.Collections;
import java.util.List;

/**
 * Read-only preview of a schema-level aggregate-by-time sweep. For every table in
 * the requested schema we run {@code TimeAggregationDetector} and return what the
 * default behaviour would do — without enqueueing anything. The UI uses this to
 * present a per-table checklist the user can edit before calling
 * {@code enqueueSchemaSelection}.
 */
public record SchemaTimeAggregationPreview(
        List<TablePreview> tables) {

    public SchemaTimeAggregationPreview {
        tables = tables == null ? Collections.emptyList() : Collections.unmodifiableList(tables);
    }

    /**
     * Per-table classification result. {@code aggregable=true} means the detector
     * resolved a time column and at least one measure; the UI defaults the row to
     * "checked" and pre-selects all detected measures. {@code aggregable=false}
     * means the table is ineligible and {@code reason} explains why.
     */
    public record TablePreview(
            String table,
            boolean aggregable,
            String timeColumn,
            List<String> measureCandidates,
            String reason) {

        public TablePreview {
            measureCandidates = measureCandidates == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(measureCandidates);
        }
    }
}
