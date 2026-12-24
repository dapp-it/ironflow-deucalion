// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.api.MendableRefusal;
import de.dappit.iron.util.OneLine;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * The one rule that keeps two sources from writing the same target.
 *
 * <p><b>The defect it closes.</b> A JDBC target (a StarRocks hub, a PostgreSQL warehouse) takes the SOURCE's
 * schema name: {@code JdbcClassicTransferEngine} copies {@code <schema>.<table>} to {@code <schema>.<table>} of the
 * target. Two projects that both use the schema {@code sales} therefore write one target database and the same table
 * names; under {@code TRUNCATE_THEN_INSERT} the second run empties the first project's copy and fills it with its
 * own rows. Nothing refused it, and nothing logged it: a data-isolation leak across projects that looked like two
 * green jobs.
 *
 * <p><b>The rule.</b> A target schema ({@code targetId} + {@code schema}, inside one tenant and org) belongs to the
 * first source that wrote it, until a tracked {@link JobKind#DELETE_SCHEMA} job removed it from the target. A job from
 * another source is REFUSED at enqueue, naming both sources and the target. There is no silent rename: a rename would
 * move one project's tables to a name its dashboards do not know, which is the same silence turned inside out.
 *
 * <p><b>What counts as a claim.</b> An ingestion job that is waiting to write (QUEUED, RUNNING, AWAITING_APPROVAL),
 * or that knew its tables ({@code total_tables > 0}), whatever its end state: a FAILED or CANCELLED run has often
 * truncated the target already. A job that failed in discovery, before it knew a table, wrote nothing and claims
 * nothing, so a first attempt with a wrong source id does not lock the right one out. Both persistence planes read the
 * claims with {@link #OTHER_SOURCES_SQL} and the boot scan with {@link #COLLIDED_TARGETS_SQL}, so the definition lives in
 * one place.
 *
 * <p><b>The claim is atomic.</b> "Read the claims, then insert the job" is check-then-act: two FIRST
 * enqueues of different sources onto one target schema, at the same moment, both read "no claim" and both insert, and
 * their data mixes. Both planes therefore run the claim read and the job insert in ONE transaction that first takes a
 * transaction-scoped advisory lock on the target schema ({@link #LOCK_SQL}, key {@link #lockKey}). The second enqueue
 * waits for the lock, and because it reads the claims AFTER it holds the lock, it sees the first one's committed job
 * and is refused with the same named 400 as a late enqueue. The lock is released by the commit or the rollback, so
 * a crashed enqueue cannot leave a target locked. A unique index cannot say this: a claim is "another source", it
 * ends with a later successful schema deletion, and the same source may enqueue as often as it likes.
 */
public final class TargetCollision {

    private TargetCollision() {}

    /**
     * Raised when a job would write a target schema another source already owns. An
     * {@link IllegalArgumentException} so both planes' controllers answer it as the caller's refusal (4xx), as for every
     * other invalid enqueue request.
     */
    public static final class Refused extends IllegalArgumentException implements MendableRefusal {
        private static final long serialVersionUID = 1L;

        public Refused(String message) {
            super(message);
        }

        @Override
        public Kind refusalKind() {
            return Kind.PRECONDITION;
        }

        @Override
        public String sentence() {
            return getMessage();
        }
    }

    /** First key of the advisory lock: this feature's namespace, so no other advisory-lock user can share a key. */
    public static final int LOCK_NAMESPACE = 0x7A3C1047;

    /**
     * Takes the transaction-scoped advisory lock that serialises every enqueue onto one target schema (binds
     * {@code :lockNamespace} = {@link #LOCK_NAMESPACE} and {@code :lockKey} = {@link #lockKey}). It waits, never
     * skips: a caller that did not get the lock must not go on to read the claims.
     */
    public static final String LOCK_SQL = "SELECT pg_advisory_xact_lock(:lockNamespace, :lockKey)";

    /**
     * The second advisory-lock key of one target schema: its tenant, org ({@code null} or empty = the default org),
     * target and schema, exactly the scope of a claim. A hash collision between two different schemas only makes
     * their enqueues take turns; it can never let a collision through.
     */
    public static int lockKey(String tenantId, String orgId, String targetId, String schema) {
        char unitSeparator = '\u001f';
        return (Objects.requireNonNull(tenantId, "tenantId") + unitSeparator + (orgId == null ? "" : orgId)
                + unitSeparator + Objects.requireNonNull(targetId, "targetId")
                + unitSeparator + Objects.requireNonNull(schema, "schema")).hashCode();
    }

    /**
     * The claim, as a predicate over {@code jobs.ingestion_jobs} aliased {@code j}: an ingestion job that wrote, or is
     * about to write, and that no LATER successful {@code DELETE_SCHEMA} of the same target schema released.
     */
    static final String CLAIM_PREDICATE = """
            j.job_kind = 'INGESTION'
              AND (j.status IN ('QUEUED', 'RUNNING', 'AWAITING_APPROVAL') OR j.total_tables > 0)
              AND NOT EXISTS (
                    SELECT 1 FROM jobs.ingestion_jobs d
                    WHERE d.job_kind = 'DELETE_SCHEMA' AND d.status = 'SUCCEEDED'
                      AND d.target_id = j.target_id AND d.schema_name = j.schema_name
                      AND d.tenant_id = j.tenant_id AND COALESCE(d.org_id, '') = COALESCE(j.org_id, '')
                      AND d.created_at > j.created_at)
            """;

    /**
     * The other sources that hold a claim on {@code :targetId} + {@code :schemaName} for {@code :orgId} ('' = the default
     * org), in the tenant bound as {@code :__tenant}. {@code :sourceId} is the asking source and is left out.
     */
    public static final String OTHER_SOURCES_SQL = """
            SELECT DISTINCT j.source_id
            FROM jobs.ingestion_jobs j
            WHERE j.target_id = :targetId AND j.schema_name = :schemaName
              AND j.source_id <> :sourceId
              AND COALESCE(j.org_id, '') = :orgId
              AND j.tenant_id = :__tenant
              AND\s""" + CLAIM_PREDICATE + """
            ORDER BY j.source_id
            """;

    /**
     * Every target schema that already has two or more sources holding a claim, in EVERY tenant: the boot scan is
     * the one place that must see them all (it reports each row under its own tenant and org).
     */
    public static final String COLLIDED_TARGETS_SQL = """
            SELECT j.tenant_id AS tenant_id, COALESCE(j.org_id, '') AS org_id, j.target_id AS target_id,
                   j.schema_name AS schema_name,
                   array_agg(DISTINCT j.source_id ORDER BY j.source_id) AS sources
            FROM jobs.ingestion_jobs j
            WHERE\s""" + CLAIM_PREDICATE + """
            GROUP BY j.tenant_id, COALESCE(j.org_id, ''), j.target_id, j.schema_name
            HAVING COUNT(DISTINCT j.source_id) > 1
            ORDER BY j.tenant_id, j.target_id, j.schema_name
            """;

    /** One target schema found with several owners by the boot scan. */
    public record Collided(String tenantId, String orgId, String targetId, String schema, List<String> sources) {
        public Collided {
            sources = List.copyOf(sources);
        }

        public String message() {
            return describe(targetId, schema, sources) + " Existing collision found at startup: its queued jobs are "
                    + "refused until the schema is deleted from the target or one source is given its own schema.";
        }
    }

    /**
     * Refuses {@code sourceId} when another source already holds the target schema.
     *
     * @param otherSourceIds the sources, other than {@code sourceId}, that hold a claim; null or empty means free
     * @throws Refused naming every source involved and the target
     */
    public static void require(String sourceId, String targetId, String schema, Collection<String> otherSourceIds) {
        if (otherSourceIds == null || otherSourceIds.isEmpty()) {
            return;
        }
        TreeSet<String> sources = new TreeSet<>(otherSourceIds);
        sources.remove(sourceId);
        if (sources.isEmpty()) {
            return;
        }
        sources.add(sourceId);
        throw new Refused(OneLine.of("Refused: " + describe(targetId, schema, sources)));
    }

    /** The sentence both the enqueue refusal and the boot report carry: who, where, why, and what to do. */
    static String describe(String targetId, String schema, Collection<String> sources) {
        Objects.requireNonNull(sources, "sources");
        return "sources " + String.join(", ", sources.stream().map(s -> "'" + s + "'").toList())
                + " would all write schema '" + schema + "' of target '" + targetId + "'. A target takes the source's "
                + "schema name, so their tables would overwrite or mix. Give each source its own schema name or its own "
                + "target; to hand this schema to another source, delete it from the target first.";
    }
}
