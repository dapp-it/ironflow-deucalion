// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.JobKind;
import de.dappit.iron.tenancy.TenantScopedSql;

/**
 * The aggregate catalog's statements ({@code jobs.aggregate_catalog}, app-db migration V2), in ONE place: the aggregation service writes and reads through them, and every plane that records a table run
 * as SUCCEEDED marks the aggregates of the table
 * that run wrote STALE through {@link #MARK_STALE_AFTER_RUN}, the one shared statement — which also removes the row of
 * an aggregate a deletion run dropped. Pure text with named binds; each plane executes it on its own app-db client.
 *
 * <p>A row's status: {@value #BUILDING} while a build runs (a first build has no table yet), {@value #READY} once the
 * result is in place, {@value #STALE} once its source was written after it was built — or while it was building, so
 * a build that completes keeps STALE. A failed build leaves the catalog as it leaves the TABLE: where the previous
 * table survived the failure (a StarRocks twin, a single-statement build), the previous status comes back
 * ({@link #RESTORE}); where it did not (a DROP or TRUNCATE ran, or there was none), the row goes ({@link #DISCARD}) —
 * the catalog never describes a table that may not hold what it says.
 */
public final class AggregateCatalogSql {

    public static final String BUILDING = "BUILDING";
    public static final String READY = "READY";
    public static final String STALE = "STALE";

    /**
     * The kind of an aggregate built OUTSIDE the aggregation service and registered through its catalog writes
     * — beside the job kinds of Iron-Flow's own builds. An outside write only ever
     * touches a row of this kind, and never one an Iron-Flow build has begun on ({@link #REGISTER_EXTERNAL}).
     */
    public static final String EXTERNAL = "EXTERNAL";

    /**
     * The {@code tenant_id} a catalog row carries for table run {@code r}: the run's tenant. The key of the catalog has no
     * organisation, and its readers and outside writers are the default one's, so a run of another organisation's job (its
     * {@code org_id}; none or an empty one is the default's) is kept apart under a name no tenant can have, a parenthesis
     * being in no tenant's name ({@link de.dappit.iron.tenancy.OwnerName}). Such a row is shown to nobody, replaces nobody's, and still goes stale with its own source.
     */
    private static final String CATALOG_TENANT = """
            (SELECT CASE WHEN COALESCE(j.org_id, '') = '' THEN r.tenant_id ELSE '(' || j.org_id || ')' || r.tenant_id END
             FROM jobs.ingestion_jobs j WHERE j.job_id = r.job_id)""";

    /** What a reader is given of a row: its relation, its source, what it holds and its state. */
    private static final String ENTRY_COLUMNS = """
            target_id, schema_name, table_name, source_id, source_schema_name, source_table_name, kind,
                   CAST(group_keys AS TEXT) AS group_keys, time_grain, CAST(measures AS TEXT) AS measures, row_count,
                   source_row_count, source_version, built_at, status""";

    /**
     * The rows staleness reaches from {@code direct} (a SELECT of {@code tenant_id, target_id, schema_name,
     * table_name}: the aggregates a write made STALE directly), as the recursive CTE {@code affected}: then every
     * READY or BUILDING aggregate built FROM one of them, and so on. A
     * dimension aggregation over a time aggregation's result, or an outside aggregate of an Iron-Flow one, is as stale
     * as what it was built from. {@code UNION} keeps each row once, so a cycle ends; no depth cap — a capped walk
     * would leave the rows past it READY with no signal. A row already STALE is not walked through: what was built
     * from it was marked when it went STALE (or built from it since, knowingly). Each step stays in its row's tenant.
     */
    private static String stalenessReach(String direct) {
        return """
                affected(tenant_id, target_id, schema_name, table_name) AS (
                    %s
                  UNION
                    SELECT c.tenant_id, c.target_id, c.schema_name, c.table_name
                    FROM jobs.aggregate_catalog c
                    JOIN affected a ON c.tenant_id = a.tenant_id AND c.source_id = a.target_id
                        AND c.source_schema_name = a.schema_name AND c.source_table_name = a.table_name
                    WHERE c.status IN ('READY', 'BUILDING')
                )""".formatted(direct);
    }

    /**
     * The row of a relation whose build starts: BUILDING. A new relation's row is inserted with what the build will
     * hold; an existing row keeps describing the previous content — which a StarRocks rebuild leaves readable until
     * its swap — and remembers its status for a failed build to restore. The tenant is the build's table run's
     * ({@link #CATALOG_TENANT}).
     * Binds: {@code tableRunId, targetId, schemaName, tableName, sourceId, sourceSchemaName, sourceTableName, kind,
     * groupKeys, timeGrain, measures} (the two lists as JSON text). Zero rows written: there is no such table run.
     */
    public static final String BEGIN = """
            INSERT INTO jobs.aggregate_catalog AS c (tenant_id, target_id, schema_name, table_name, source_id,
                source_schema_name, source_table_name, kind, group_keys, time_grain, measures, status, previous_status,
                table_run_id, updated_at)
            SELECT %s, :targetId, :schemaName, :tableName, :sourceId, :sourceSchemaName, :sourceTableName,
                :kind, CAST(:groupKeys AS JSONB), :timeGrain, CAST(:measures AS JSONB), 'BUILDING', NULL,
                r.table_run_id, NOW()
            FROM jobs.ingestion_table_runs r
            WHERE r.table_run_id = :tableRunId
            ON CONFLICT (tenant_id, target_id, schema_name, table_name) DO UPDATE
            SET previous_status = CASE WHEN c.status = 'BUILDING' THEN c.previous_status ELSE c.status END,
                status = 'BUILDING', table_run_id = EXCLUDED.table_run_id, updated_at = NOW()
            """.formatted(CATALOG_TENANT);

    /** The row a build owns: its relation, in the tenant of the table run that owns it. */
    private static final String OWNED = """
            c.target_id = :targetId AND c.schema_name = :schemaName AND c.table_name = :tableName
              AND c.table_run_id = :tableRunId
              AND c.tenant_id = (SELECT %s FROM jobs.ingestion_table_runs r WHERE r.table_run_id = :tableRunId)"""
            .formatted(CATALOG_TENANT);

    /**
     * The build's result is in place: READY (STALE stays STALE — the source was written while it built), described as
     * built. Binds: {@code tableRunId, targetId, schemaName, tableName, sourceId, sourceSchemaName, sourceTableName,
     * kind, groupKeys, timeGrain, measures, rowCount, sourceRowCount, sourceVersion}.
     */
    public static final String READY_AFTER_BUILD = """
            UPDATE jobs.aggregate_catalog c
            SET status = CASE WHEN c.status = 'STALE' THEN 'STALE' ELSE 'READY' END, previous_status = NULL,
                source_id = :sourceId, source_schema_name = :sourceSchemaName, source_table_name = :sourceTableName,
                kind = :kind, group_keys = CAST(:groupKeys AS JSONB), time_grain = :timeGrain,
                measures = CAST(:measures AS JSONB), row_count = :rowCount, source_row_count = :sourceRowCount,
                source_version = :sourceVersion, built_at = NOW(), updated_at = NOW()
            WHERE\s""" + OWNED;

    /**
     * A failed build whose previous table did not survive it — or that had none: its row goes. Binds:
     * {@code tableRunId, targetId, schemaName, tableName, previousSurvived} (boolean).
     */
    public static final String DISCARD = """
            DELETE FROM jobs.aggregate_catalog c
            WHERE (c.previous_status IS NULL OR :previousSurvived = FALSE) AND\s""" + OWNED;

    /**
     * A failed build whose previous table survived it: the previous status comes back (STALE stays STALE). Run after
     * {@link #DISCARD}, which leaves only such rows. Binds: {@code tableRunId, targetId, schemaName, tableName}.
     */
    public static final String RESTORE = """
            UPDATE jobs.aggregate_catalog c
            SET status = CASE WHEN c.status = 'STALE' THEN 'STALE' ELSE c.previous_status END, previous_status = NULL,
                updated_at = NOW()
            WHERE c.previous_status IS NOT NULL AND\s""" + OWNED;

    /** The job kinds whose SUCCEEDED run DROPPED its relation (the delete flow records one run per dropped table). */
    private static final String DELETION_KINDS =
            "('" + JobKind.DELETE_TABLE.name() + "', '" + JobKind.DELETE_SCHEMA.name() + "')";

    /**
     * THE shared statement: a table run that SUCCEEDED wrote its relation ({@code target_id, schema_name, table_name}
     * — an ingestion's target table, a deletion's dropped table, an aggregation's result), so every aggregate READY or
     * BUILDING from that relation is now STALE — and, transitively, every READY or BUILDING aggregate built from one
     * of those ({@link #stalenessReach}). And when the run DROPPED its relation ({@link JobKind#DELETE_TABLE},
     * {@link JobKind#DELETE_SCHEMA}), the catalog row OF that relation goes too — an aggregate that no longer exists is
     * never advertised (READY) to a reader that would route a query to it. Keyed by the run itself, so no plane
     * restates which relation a run wrote or what kind of run it was. Binds: {@code tableRunId}, and the tenant as
     * {@link TenantScopedSql#TENANT_BIND} — the run's, which the statement checks it is; the rows it touches are those of the run's
     * organisation in that tenant ({@link #CATALOG_TENANT}). One statement (a
     * data-modifying {@code WITH}, PostgreSQL — app-db): both effects or neither.
     *
     * <p>Only a row built before the deletion STARTED goes: its {@code built_at} — or, never built, its
     * {@code updated_at} (when its build began); for an outside row ({@value #EXTERNAL}) the SERVER's
     * {@code registered_at}, never the writer's {@code built_at} (a writer clock ahead would
     * keep a dropped table's row, one behind would remove a table rebuilt after the drop) — no later than the run's
     * {@code started_at} (every plane stamps it
     * before the drop; its {@code created_at} when absent). A success is redelivered (Pulsar is at-least-once, and
     * {@code finished_at} moves on each time), and an aggregate rebuilt after the drop keeps its row. Not
     * {@code updated_at} alone: a STALE marking moves it, and a source written while the deletion ran would keep a
     * dropped table's row. A redelivered success may mark STALE again what was built since — the safe direction.
     */
    public static final String MARK_STALE_AFTER_RUN = """
            WITH RECURSIVE run AS (
                SELECT %5$s AS tenant_id, r.target_id, r.schema_name, r.table_name, r.job_kind IN %2$s AS dropped,
                       COALESCE(r.started_at, r.created_at) AS started
                FROM jobs.ingestion_table_runs r
                WHERE r.table_run_id = :tableRunId AND r.status = 'SUCCEEDED' AND r.tenant_id = :%1$s
            ), forgotten AS (
                DELETE FROM jobs.aggregate_catalog c
                USING run
                WHERE run.dropped
                  AND c.tenant_id = run.tenant_id AND c.target_id = run.target_id
                  AND c.schema_name = run.schema_name AND c.table_name = run.table_name
                  AND CASE WHEN c.kind = '%4$s' THEN c.registered_at
                           ELSE COALESCE(c.built_at, c.updated_at) END <= run.started
            ), %3$s
            UPDATE jobs.aggregate_catalog c
            SET status = 'STALE', updated_at = NOW()
            FROM affected a, run
            WHERE c.tenant_id = a.tenant_id AND c.target_id = a.target_id
              AND c.schema_name = a.schema_name AND c.table_name = a.table_name
              AND c.status IN ('READY', 'BUILDING')
              AND NOT (run.dropped AND c.target_id = run.target_id
                       AND c.schema_name = run.schema_name AND c.table_name = run.table_name)\
            """.formatted(TenantScopedSql.TENANT_BIND, DELETION_KINDS, stalenessReach("""
                    SELECT c.tenant_id, c.target_id, c.schema_name, c.table_name
                    FROM jobs.aggregate_catalog c, run
                    WHERE c.tenant_id = run.tenant_id AND c.source_id = run.target_id
                      AND c.source_schema_name = run.schema_name AND c.source_table_name = run.table_name
                      AND c.status IN ('READY', 'BUILDING')
                      AND NOT (run.dropped AND c.target_id = run.target_id
                               AND c.schema_name = run.schema_name AND c.table_name = run.table_name)"""), EXTERNAL, CATALOG_TENANT);

    /**
     * The catalog rows built from one source, every column a reader needs, in the caller's tenant
     * ({@link TenantScopedSql#TENANT_BIND}). Binds: {@code sourceId, sourceSchemaName, sourceTableName}.
     */
    public static final String BY_SOURCE = TenantScopedSql.andTenant("SELECT " + ENTRY_COLUMNS + """

            FROM jobs.aggregate_catalog
            WHERE source_id = :sourceId AND source_schema_name = :sourceSchemaName
              AND source_table_name = :sourceTableName""") + " ORDER BY target_id, schema_name, table_name";

    /**
     * ONE row, by its relation, in the caller's tenant ({@link TenantScopedSql#TENANT_BIND}): what a reader is given,
     * plus {@code previous_status} — non-null while an Iron-Flow build that began on the row has not settled. What an
     * outside write that changed nothing is classified from (never from a snapshot the write itself read). Binds:
     * {@code targetId, schemaName, tableName}.
     */
    public static final String ONE = TenantScopedSql.andTenant("SELECT " + ENTRY_COLUMNS + """
            , previous_status
            FROM jobs.aggregate_catalog
            WHERE target_id = :targetId AND schema_name = :schemaName AND table_name = :tableName""");

    /**
     * The row an outside write may change: EXTERNAL, and no Iron-Flow build begun on it and not yet settled
     * ({@link #BEGIN} sets BUILDING and remembers the previous status until the build settles) — an Iron-Flow build
     * that takes the relation over owns its row from its BEGIN on.
     */
    private static final String OUTSIDE_WRITABLE =
            "c.kind = '" + EXTERNAL + "' AND c.status <> '" + BUILDING + "' AND c.previous_status IS NULL";

    /**
     * Registers (or updates) an aggregate built OUTSIDE Iron-Flow — kind {@value #EXTERNAL}, no table run — in the
     * caller's tenant ({@link TenantScopedSql#TENANT_BIND}). One statement: PostgreSQL
     * judges the {@code ON CONFLICT … WHERE} against the latest committed row, so no interleaving lets it change a row
     * of another kind, one an Iron-Flow build has begun on, or a newer build's.
     * <ul>
     *   <li>no row: inserted READY;</li>
     *   <li>an outside row of an OLDER build: replaced, READY again (only a strictly newer build un-marks STALE);</li>
     *   <li>an outside row of the SAME build with other content: its description replaced, its status kept;</li>
     *   <li>anything else — the same content, a newer build, another kind, a build in flight: nothing written, and
     *       no row returned ({@link #ONE} tells which).</li>
     * </ul>
     * A build that replaced the table — a new row, or a strictly newer {@code built_at} — makes every READY or
     * BUILDING aggregate built from it STALE, transitively ({@link #stalenessReach}; as an
     * Iron-Flow build's {@link #MARK_STALE_AFTER_RUN} does): the relation's own row excepted, so a cycle back to it
     * leaves it as written. The server stamps {@code registered_at} on such a build (the deletion guard's clock).
     * Returns {@code inserted}, the row as a reader sees it, and {@code marked} — the relations made STALE, a JSON
     * array of {@code {datasourceId, schema, table}} (null when none). Binds: {@code targetId, schemaName, tableName,
     * sourceId, sourceSchemaName, sourceTableName, groupKeys, measures} (the two lists as JSON text, sorted by column,
     * so equal descriptions are equal JSONB), {@code timeGrain} (nullable), {@code rowCount, sourceRowCount,
     * sourceVersion, builtAt}.
     */
    public static final String REGISTER_EXTERNAL = """
            WITH RECURSIVE prior AS (
                SELECT p.built_at FROM jobs.aggregate_catalog p
                WHERE p.tenant_id = :%1$s AND p.target_id = :targetId AND p.schema_name = :schemaName
                  AND p.table_name = :tableName
            ), written AS (
                INSERT INTO jobs.aggregate_catalog AS c (tenant_id, target_id, schema_name, table_name, source_id,
                    source_schema_name, source_table_name, kind, group_keys, time_grain, measures, row_count,
                    source_row_count, source_version, built_at, registered_at, status, previous_status, table_run_id,
                    updated_at)
                VALUES (:%1$s, :targetId, :schemaName, :tableName, :sourceId, :sourceSchemaName, :sourceTableName,
                    '%2$s', CAST(:groupKeys AS JSONB), :timeGrain, CAST(:measures AS JSONB), :rowCount,
                    :sourceRowCount, :sourceVersion, :builtAt, NOW(), 'READY', NULL, NULL, NOW())
                ON CONFLICT (tenant_id, target_id, schema_name, table_name) DO UPDATE
                SET source_id = EXCLUDED.source_id, source_schema_name = EXCLUDED.source_schema_name,
                    source_table_name = EXCLUDED.source_table_name, group_keys = EXCLUDED.group_keys,
                    time_grain = EXCLUDED.time_grain, measures = EXCLUDED.measures, row_count = EXCLUDED.row_count,
                    source_row_count = EXCLUDED.source_row_count, source_version = EXCLUDED.source_version,
                    status = CASE WHEN EXCLUDED.built_at > c.built_at THEN 'READY' ELSE c.status END,
                    registered_at = CASE WHEN EXCLUDED.built_at > c.built_at THEN NOW() ELSE c.registered_at END,
                    built_at = EXCLUDED.built_at, table_run_id = NULL, updated_at = NOW()
                WHERE %3$s
                  AND c.built_at <= EXCLUDED.built_at
                  AND (c.built_at < EXCLUDED.built_at
                       OR (c.source_id, c.source_schema_name, c.source_table_name, c.group_keys, c.time_grain,
                           c.measures, c.row_count, c.source_row_count, c.source_version)
                          IS DISTINCT FROM (EXCLUDED.source_id, EXCLUDED.source_schema_name,
                           EXCLUDED.source_table_name, EXCLUDED.group_keys, EXCLUDED.time_grain, EXCLUDED.measures,
                           EXCLUDED.row_count, EXCLUDED.source_row_count, EXCLUDED.source_version))
                RETURNING (c.xmax = 0) AS inserted, %4$s
            ), rebuilt AS (
                SELECT w.target_id, w.schema_name, w.table_name FROM written w
                WHERE w.inserted OR w.built_at > COALESCE((SELECT p.built_at FROM prior p), '-infinity')
            ), %5$s, marked AS (
                UPDATE jobs.aggregate_catalog c
                SET status = 'STALE', updated_at = NOW()
                FROM affected a
                WHERE c.tenant_id = a.tenant_id AND c.target_id = a.target_id
                  AND c.schema_name = a.schema_name AND c.table_name = a.table_name
                  AND c.status IN ('READY', 'BUILDING')
                  AND NOT (c.target_id = :targetId AND c.schema_name = :schemaName AND c.table_name = :tableName)
                RETURNING c.target_id, c.schema_name, c.table_name
            )
            SELECT w.*, (SELECT CAST(json_agg(json_build_object('datasourceId', m.target_id, 'schema', m.schema_name,
                    'table', m.table_name) ORDER BY m.target_id, m.schema_name, m.table_name) AS TEXT)
                    FROM marked m) AS marked
            FROM written w""".formatted(TenantScopedSql.TENANT_BIND, EXTERNAL, OUTSIDE_WRITABLE, ENTRY_COLUMNS,
            stalenessReach("""
                    SELECT c.tenant_id, c.target_id, c.schema_name, c.table_name
                    FROM jobs.aggregate_catalog c JOIN rebuilt r ON c.source_id = r.target_id
                        AND c.source_schema_name = r.schema_name AND c.source_table_name = r.table_name
                    WHERE c.tenant_id = :%s AND c.status IN ('READY', 'BUILDING')""".formatted(
                    TenantScopedSql.TENANT_BIND)));

    /**
     * An outside aggregate was dropped: its row goes — only an EXTERNAL row no Iron-Flow build has begun on, in the
     * caller's tenant ({@link TenantScopedSql#TENANT_BIND}). Zero rows: there was none, or it is not the outside
     * writer's ({@link #ONE} tells which). Binds: {@code targetId, schemaName, tableName}.
     */
    public static final String RETIRE_EXTERNAL = """
            DELETE FROM jobs.aggregate_catalog c
            WHERE c.tenant_id = :%1$s AND c.target_id = :targetId AND c.schema_name = :schemaName
              AND c.table_name = :tableName AND %2$s""".formatted(TenantScopedSql.TENANT_BIND, OUTSIDE_WRITABLE);

    /**
     * A load changed a source, and says so ({@code markAggregatesStale}): every aggregate
     * of it — of ANY kind — that is READY or BUILDING and was built from another version of it
     * ({@code source_version IS DISTINCT FROM}: an unknown one included) becomes STALE, and so, transitively, does
     * every READY or BUILDING aggregate built from those ({@link #stalenessReach}). A BUILDING row marked STALE settles
     * STALE (the source changed while it built — {@link #READY_AFTER_BUILD}). STALE rows stay; nothing becomes READY;
     * content is untouched. Re-checked under each row's lock, so a newer build of the announced version that landed
     * meanwhile is left READY. In the caller's tenant ({@link TenantScopedSql#TENANT_BIND}). Binds:
     * {@code sourceId, sourceSchemaName, sourceTableName, sourceVersion}.
     *
     * <p>One row: {@code of_source} — every aggregate cataloged for the source, whatever its status (0 reads "nothing
     * is known of this source", not "all current") — and {@code marked}, the relations made STALE as a JSON array of
     * {@code {datasourceId, schema, table}} (null when none).
     */
    public static final String MARK_STALE_EXTERNAL = """
            WITH RECURSIVE %2$s, marked AS (
                UPDATE jobs.aggregate_catalog c
                SET status = 'STALE', updated_at = NOW()
                FROM affected a
                WHERE c.tenant_id = a.tenant_id AND c.target_id = a.target_id
                  AND c.schema_name = a.schema_name AND c.table_name = a.table_name
                  AND c.status IN ('READY', 'BUILDING')
                  AND ((c.source_id, c.source_schema_name, c.source_table_name)
                          IS DISTINCT FROM (:sourceId, :sourceSchemaName, :sourceTableName)
                       OR c.source_version IS DISTINCT FROM :sourceVersion)
                RETURNING c.target_id, c.schema_name, c.table_name
            )
            SELECT (SELECT count(*) FROM jobs.aggregate_catalog s
                    WHERE s.tenant_id = :%1$s AND s.source_id = :sourceId AND s.source_schema_name = :sourceSchemaName
                      AND s.source_table_name = :sourceTableName) AS of_source,
                   (SELECT CAST(json_agg(json_build_object('datasourceId', m.target_id, 'schema', m.schema_name,
                                'table', m.table_name) ORDER BY m.target_id, m.schema_name, m.table_name) AS TEXT)
                    FROM marked m) AS marked""".formatted(TenantScopedSql.TENANT_BIND, stalenessReach("""
                    SELECT c.tenant_id, c.target_id, c.schema_name, c.table_name
                    FROM jobs.aggregate_catalog c
                    WHERE c.tenant_id = :%s AND c.source_id = :sourceId AND c.source_schema_name = :sourceSchemaName
                      AND c.source_table_name = :sourceTableName AND c.status IN ('READY', 'BUILDING')
                      AND c.source_version IS DISTINCT FROM :sourceVersion""".formatted(TenantScopedSql.TENANT_BIND)));

    private AggregateCatalogSql() {}
}
