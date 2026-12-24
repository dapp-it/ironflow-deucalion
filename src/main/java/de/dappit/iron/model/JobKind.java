// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Kind of work a row in {@code jobs.ingestion_jobs} / {@code jobs.ingestion_table_runs}
 * represents. Ingestion, every aggregation flavour and deletion share these tables; the
 * column lets the UI and API distinguish them without changing the table layout.
 *
 * <p>Every flow MUST persist the kind that names what it actually is — a job whose kind
 * does not identify its flow shows up as an ingestion in the UI (the historical
 * "custom queries look like Ingest" defect). {@link #AGGREGATION} is retained only as the
 * legacy umbrella value written before time- and dimension-aggregation got their own kinds;
 * new rows never use it. Read paths that mean "any aggregation work" must go through
 * {@link #AGGREGATION_KINDS} / {@link #AGGREGATION_KINDS_SQL} so legacy rows keep counting.
 */
public enum JobKind {
    INGESTION,
    /** Legacy umbrella for aggregation rows written before the time/dimension split. Never written anew. */
    AGGREGATION,
    TIME_AGGREGATION,
    DIMENSION_AGGREGATION,
    CUSTOM_QUERY,
    DELETE_SCHEMA,
    DELETE_TABLE,
    /**
     * A scheduled dashboard REFRESH tick. It moves no data: the dispatch exists so the recurrence
     * chain can drive a cadence with the broker's delayed delivery and no second cron plane, and so
     * its completion reaches the live plane, where open viewers re-query. Tracked as a job because that is
     * what makes a stalled schedule visible instead of silently stopping.
     */
    DASHBOARD_REFRESH,
    /**
     * READ-ONLY marker: a persisted {@code job_kind} this build does not know (a row written by a newer
     * build, or a hand-edited one). It is what {@link #fromPersisted} returns instead of guessing
     * {@link #INGESTION}. It is never written: {@link #require} refuses it, and no dispatcher or replay runs a job
     * of this kind.
     */
    UNKNOWN;

    /**
     * The kinds that roll up into a table's "last aggregation" status: the two concrete aggregation
     * flows plus the legacy umbrella. {@link #CUSTOM_QUERY} is deliberately excluded — a custom query
     * writes an arbitrary CTAS target rather than a derived grain of the row's source table, and has
     * never participated in that rollup.
     */
    public static final Set<JobKind> AGGREGATION_KINDS =
            Set.of(AGGREGATION, TIME_AGGREGATION, DIMENSION_AGGREGATION);

    /**
     * {@link #AGGREGATION_KINDS} as a SQL {@code IN} list literal, e.g.
     * {@code ('AGGREGATION','DIMENSION_AGGREGATION','TIME_AGGREGATION')} — the single source of truth
     * for the {@code job_kind IN …} predicates in every repository of table runs, so a
     * new aggregation kind cannot be added to the enum and silently missed by the status rollups.
     * Built from enum constant names only, so it can never carry caller-supplied text.
     */
    public static final String AGGREGATION_KINDS_SQL = AGGREGATION_KINDS.stream()
            .map(Enum::name)
            .sorted()
            .collect(Collectors.joining("','", "('", "')"));

    /** Whether this kind represents aggregation work (see {@link #AGGREGATION_KINDS}). */
    public boolean isAggregation() {
        return AGGREGATION_KINDS.contains(this);
    }

    private static final Logger LOG = LoggerFactory.getLogger(JobKind.class);
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /**
     * The kind of a NEW write or an in-flight message: blank, unrecognised and {@link #UNKNOWN} are all
     * refused. A job whose kind is guessed shows up, and runs, as an ingestion — the historical "custom queries
     * look like Ingest" defect, and for a custom query (source == target) a full-schema self-ingestion.
     *
     * @throws IllegalArgumentException when {@code value} is not a concrete kind
     */
    public static JobKind require(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("jobKind is required (one of " + concreteNames() + ")");
        }
        JobKind kind = lookup(value);
        if (kind == null || kind == UNKNOWN) {
            throw new IllegalArgumentException(OneLine.of("Unknown jobKind '" + value.trim() + "' (one of " + concreteNames() + ")"));
        }
        return kind;
    }

    /**
     * The kind of a PERSISTED row: a recognised name maps to its constant; null, blank or anything else maps
     * to {@link #UNKNOWN} — never to {@link #INGESTION}. The column is {@code NOT NULL}, so null/blank only arises
     * from a hand-edited row. The first sighting of each distinct value is logged at WARN, and the V4 migration
     * reports every such row.
     */
    public static JobKind fromPersisted(String value) {
        JobKind kind = value == null || value.isBlank() ? null : lookup(value);
        if (kind != null) {
            return kind;
        }
        if (WARNED.size() < 64 && WARNED.add(String.valueOf(value))) {
            LOG.warn("Persisted job_kind '{}' is not a known JobKind — reading it as UNKNOWN (never as INGESTION)", OneLine.of(value));
        }
        return UNKNOWN;
    }

    private static JobKind lookup(String value) {
        try {
            return JobKind.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String concreteNames() {
        return java.util.Arrays.stream(values()).filter(k -> k != UNKNOWN).map(Enum::name)
                .collect(Collectors.joining(", "));
    }
}
