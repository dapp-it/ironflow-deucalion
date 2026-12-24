// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.TableStatusSummaryRow;
import java.time.OffsetDateTime;

/**
 * The table-status statements, once for every program that runs them: the table-name narrowing of the per-table status reads and
 * the per-schema summary. Pure text with named binds; each program runs it on its own app-db client, one that serves several
 * tenants with its tenant predicate, the monolith (one tenant) without.
 *
 * <p>Why a summary: a schema has as many tables as it has (121,281 in the largest measured), and the trees and the schema panel showed
 * counts computed in the browser from every status row of the schema, so opening it read 13 + 13 pages, 59.6 MB, in 64-83 s.
 * The counts are one GROUP BY over the same latest-run-per-table rows instead: one answer row per schema.
 */
public final class TableStatusSql {

    /** Narrows a per-table status read's ingestion runs to the named tables; binds {@code tables} (a {@code String[]}). */
    public static final String INGESTION_TABLES = " AND table_name = ANY(:tables)";

    /** The same narrowing for the aggregation runs, keyed like the read by the table the aggregation was built from. */
    public static final String AGGREGATION_TABLES = " AND COALESCE(source_table_name, table_name) = ANY(:tables)";

    private TableStatusSql() {}

    /**
     * One row per (schema, target) of a source's latest per-table statuses, in (schema, target) order, one page of them: the counts of
     * the rows {@code tableStatuses} / {@code tableTargetStatuses} answer for a schema (the latest INGESTION run and the latest
     * aggregation run of each table, joined by table). Binds {@code sourceId}, {@code pageLimit}, {@code pageOffset}, and
     * {@code targetId} when {@code oneTarget}, {@code schemas} (a {@code String[]}) when {@code bySchemas}, {@code dbName} when
     * {@code byDatabase}.
     *
     * @param tenantPredicate the plane's tenant predicate, appended to each run read ({@code ""} for the one-tenant monolith)
     */
    public static String summaries(String tenantPredicate, boolean oneTarget, boolean bySchemas, boolean byDatabase) {
        String scope = (oneTarget ? " AND target_id = :targetId" : "")
                + (bySchemas ? " AND schema_name = ANY(:schemas)" : "")
                + (byDatabase ? " AND database_name = :dbName" : "")
                + tenantPredicate;
        return """
                WITH ingestion_latest AS (
                    SELECT DISTINCT ON (schema_name, table_name, target_id)
                           schema_name, table_name, target_id, status, job_id, finished_at
                    FROM jobs.ingestion_table_runs
                    WHERE source_id = :sourceId AND job_kind = 'INGESTION'%SCOPE%
                    ORDER BY schema_name, table_name, target_id, created_at DESC
                ),
                aggregation_latest AS (
                    SELECT DISTINCT ON (schema_name, COALESCE(source_table_name, table_name), target_id)
                           schema_name, COALESCE(source_table_name, table_name) AS table_name, target_id,
                           status AS agg_status, job_id AS agg_job_id, finished_at AS agg_finished_at
                    FROM jobs.ingestion_table_runs
                    WHERE source_id = :sourceId AND job_kind IN %AGG_KINDS%%SCOPE%
                    ORDER BY schema_name, COALESCE(source_table_name, table_name), target_id, created_at DESC
                ),
                latest AS (
                    SELECT COALESCE(i.schema_name, a.schema_name) AS schema_name,
                           COALESCE(i.table_name, a.table_name) AS table_name,
                           COALESCE(i.target_id, a.target_id) AS target_id,
                           i.status, i.job_id, i.finished_at, a.agg_status, a.agg_job_id, a.agg_finished_at
                    FROM ingestion_latest i
                    FULL OUTER JOIN aggregation_latest a
                        ON i.schema_name = a.schema_name AND i.table_name = a.table_name AND i.target_id = a.target_id
                )
                SELECT schema_name, target_id,
                       COUNT(*) AS tables,
                       COUNT(status) AS ingestions,
                       COUNT(*) FILTER (WHERE status = 'SUCCEEDED') AS succeeded,
                       COUNT(*) FILTER (WHERE status = 'FAILED') AS failed,
                       COUNT(*) FILTER (WHERE status = 'RUNNING') AS running,
                       COUNT(agg_status) AS aggregations,
                       COUNT(*) FILTER (WHERE agg_status = 'SUCCEEDED') AS aggregations_succeeded,
                       COUNT(*) FILTER (WHERE agg_status = 'FAILED') AS aggregations_failed,
                       COUNT(*) FILTER (WHERE agg_status = 'RUNNING') AS aggregations_running,
                       (ARRAY_AGG(job_id ORDER BY finished_at DESC NULLS LAST, table_name)
                           FILTER (WHERE job_id IS NOT NULL))[1] AS latest_job_id,
                       (ARRAY_AGG(agg_job_id ORDER BY agg_finished_at DESC NULLS LAST, table_name)
                           FILTER (WHERE agg_job_id IS NOT NULL))[1] AS last_agg_job_id,
                       (ARRAY_AGG(agg_status ORDER BY agg_finished_at DESC NULLS LAST, table_name)
                           FILTER (WHERE agg_job_id IS NOT NULL))[1] AS last_agg_status,
                       (ARRAY_AGG(agg_finished_at ORDER BY agg_finished_at DESC NULLS LAST, table_name)
                           FILTER (WHERE agg_job_id IS NOT NULL))[1] AS last_agg_finished_at
                FROM latest
                GROUP BY schema_name, target_id
                ORDER BY schema_name, target_id
                LIMIT :pageLimit OFFSET :pageOffset
                """.replace("%SCOPE%", scope).replace("%AGG_KINDS%", JobKind.AGGREGATION_KINDS_SQL);
    }

    /** A result column by name, as the driver's row reads it ({@code io.r2dbc.spi.Readable#get(String, Class)}: pass {@code row::get}). */
    @FunctionalInterface
    public interface Columns {
        <T> T get(String name, Class<T> type);
    }

    /** One answer row of {@link #summaries}. */
    public static TableStatusSummaryRow summaryRow(Columns row) {
        return new TableStatusSummaryRow(
                row.get("schema_name", String.class),
                row.get("target_id", String.class),
                row.get("tables", Long.class),
                row.get("ingestions", Long.class),
                row.get("succeeded", Long.class),
                row.get("failed", Long.class),
                row.get("running", Long.class),
                row.get("aggregations", Long.class),
                row.get("aggregations_succeeded", Long.class),
                row.get("aggregations_failed", Long.class),
                row.get("aggregations_running", Long.class),
                row.get("latest_job_id", String.class),
                row.get("last_agg_job_id", String.class),
                row.get("last_agg_status", String.class),
                row.get("last_agg_finished_at", OffsetDateTime.class));
    }
}
