// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import java.util.List;

/**
 * Result of a schema-level time-aggregation sweep. One {@link Launched} entry per
 * enqueued per-table job; one {@link Skipped} entry for every table that was
 * inspected but not enqueued (not aggregable, validation failure, …).
 */
public record SchemaTimeAggregationResult(
        int totalTables,
        int aggregableTables,
        List<Launched> launched,
        List<Skipped> skipped) {

    public record Launched(String table, String jobId, String statusUrl) {}

    public record Skipped(String table, String reason) {}
}
