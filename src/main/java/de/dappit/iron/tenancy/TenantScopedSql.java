// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

/**
 * Central primitive for row-level multi-tenancy (isolation model: a row-level tenant
 * key). Every tenant-scoped row carries a {@value #TENANT_COLUMN} column; every
 * read filters by it and every write stamps it. Routing all tenant predicates through this one helper
 * (a) keeps the bind name + predicate consistent and (b) makes the build-time bypass guard a simple
 * grep — the mitigation for the row-level model's blast-radius risk (a single missed filter is a
 * cross-tenant leak).
 *
 * <p>Pure string composition — no SQL driver / vendor type. The current tenant is resolved by
 * {@code TenantContextPort.currentTenant()} (default {@code iron-flow} → single-tenant is byte-identical
 * because every row defaults to {@code iron-flow}).
 */
public final class TenantScopedSql {

    /** The column carrying the tenant on every tenant-scoped row. */
    public static final String TENANT_COLUMN = "tenant_id";

    /** Bind name for the current tenant in tenant-scoped SQL. */
    public static final String TENANT_BIND = "__tenant";

    /** Predicate appended to a query that already contains a {@code WHERE} clause. */
    public static final String AND_TENANT = " AND " + TENANT_COLUMN + " = :" + TENANT_BIND;

    private TenantScopedSql() {}

    /**
     * Append the tenant predicate to a query that ends in its {@code WHERE} clause (including the {@code WHERE 1=1} idiom). Throws unless
     * the predicate then holds for every row the query reads or writes: a query without a {@code WHERE} of its own, one that goes on
     * behind it, one with an {@code OR} beside the predicate, one that ends in a comment, one half of a {@code UNION}. What may stand in
     * the text is said once, at {@link #named}.
     *
     * @throws IllegalArgumentException for a query this cannot hold to one tenant, or cannot read
     */
    public static String andTenant(String sqlWithWhere) {
        if (sqlWithWhere == null || sqlWithWhere.isBlank()) {
            throw new IllegalArgumentException("tenant-scoped query must contain a WHERE clause: " + sqlWithWhere);
        }
        String scoped = sqlWithWhere + AND_TENANT;
        try {
            new TenantStatement(scoped).requireOneTenant();
        } catch (TenantStatement.Refused refused) {
            throw new IllegalArgumentException("tenant-scoped query must end in a WHERE clause that takes the tenant's condition ("
                    + refused.getMessage() + ") — refusing to run unscoped: " + sqlWithWhere);
        }
        return scoped;
    }

    // ── Positional (JDBC) half ────────────────────────────────────────────────────────────────────────
    // The R2DBC repositories above bind by NAME (:__tenant). A store on a blocking JdbcTemplate has
    // POSITIONAL ? parameters, where a tenant predicate must be spliced at the right INDEX — appending the
    // predicate and the value independently is how an argument list silently goes out of order.

    /** Marker an author writes where the tenant PREDICATE belongs, e.g. {@code WHERE {tenant} AND id = ?}. */
    public static final String TENANT_MARKER = "{tenant}";

    /**
     * Marker for the tenant as a VALUE rather than a predicate — what an INSERT needs.
     *
     * <p>An INSERT has no WHERE, so {@link #TENANT_MARKER} has nowhere to go: a predicate spliced into a
     * value list is a syntax error, and one spliced into a {@code SELECT … WHERE} with no FROM refers to a
     * column that is not in scope. This expands to a bare {@code ?} bound to the current tenant, so a write
     * STAMPS its tenant instead of filtering by it: {@code INSERT INTO t (…, tenant_id) VALUES (?, …, {tenantId})}.
     *
     * <p>It counts as a marker for the fail-closed check, which is the point — an INSERT that names no
     * marker is refused exactly like a SELECT that names none, rather than silently landing in whatever
     * tenant the column DEFAULT happens to say.
     */
    public static final String TENANT_VALUE_MARKER = "{tenantId}";

    /** What {@link #TENANT_MARKER} expands to. */
    private static final String TENANT_PREDICATE = TENANT_COLUMN + " = ?";

    /**
     * The result of splicing: the rewritten SQL and its arguments, in the order the driver will read them.
     */
    public record Spliced(String sql, Object[] args) {}

    /**
     * Replace every {@link #TENANT_MARKER} with {@code tenant_id = ?} and insert the tenant value at the
     * matching argument position.
     *
     * <p><b>This is the fail-closed point of the whole scheme.</b> SQL containing no marker THROWS rather
     * than executing unscoped, and so does SQL whose marker does not hold for every row it reads or writes
     * (see {@link #named}), so a statement whose author forgot the tenant dies the first time it runs
     * instead of quietly returning another tenant's rows. That is the one failure mode row-level tenancy
     * cannot afford, and it is why the marker is mandatory rather than an opt-in helper.
     *
     * <p>Splicing is positional, not textual: the scan walks the statement once, counting the {@code ?}
     * placeholders emitted so far, and inserts the tenant value at exactly that index. A query with the
     * marker in the middle, or with two markers (a sub-select plus its outer query), therefore gets its
     * arguments in the order the driver expects — which is the thing that goes wrong when the predicate is
     * appended and the value is added to the end of the list.
     *
     * <p>String literals and comments are skipped, so {@code '{tenant}'} is data and {@code -- {tenant}} is
     * a note. Without that, a marker mentioned in either would consume an argument slot that has no
     * placeholder, and every later argument would land one position to the left.
     */
    public static Spliced splice(String sql, String tenant, Object... args) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL must not be blank");
        }
        if (tenant == null || tenant.isBlank()) {
            throw new IllegalArgumentException("tenant must not be blank");
        }
        Object[] original = args == null ? new Object[0] : args;
        java.util.List<Object> spliced = new java.util.ArrayList<>(original.length + 2);
        int[] nextOriginal = {0};
        String out = scan(sql, new TenantStatement.Expansion() {
            @Override
            public String predicate() {
                spliced.add(tenant);
                return TENANT_PREDICATE;
            }

            @Override
            public String value() {
                spliced.add(tenant);
                return "?";
            }

            @Override
            public void placeholder() {
                if (nextOriginal[0] >= original.length) {
                    throw new IllegalArgumentException("SQL has more ? placeholders than arguments supplied: " + sql);
                }
                spliced.add(original[nextOriginal[0]++]);
            }
        });
        if (nextOriginal[0] != original.length) {
            throw new IllegalArgumentException("supplied " + original.length + " arguments but SQL has "
                    + nextOriginal[0] + " ? placeholders: " + sql);
        }
        return new Spliced(out, spliced.toArray());
    }

    /**
     * The NAMED half, for R2DBC statements that bind by name: every {@link #TENANT_MARKER} becomes
     * {@code tenant_id = :__tenant} and every {@link #TENANT_VALUE_MARKER} {@code :__tenant} — the caller binds
     * {@link #TENANT_BIND} once. Unlike {@link #andTenant}, which can only APPEND, a marker scopes a statement that
     * continues after its WHERE ({@code ORDER BY}, {@code FOR UPDATE}, {@code RETURNING}) and stamps an INSERT. The
     * same scan and the same fail-closed rule as {@link #splice}: no marker throws; literals and comments are data.
     *
     * <p>The text is read as PostgreSQL reads it and refused unless the tenant's condition holds for every row: {@code {tenant}} (or
     * {@code tenant_id = {tenantId}}) is one of the parts {@code AND} joins in the {@code WHERE} of every query that reads a table, of
     * every {@code UPDATE} and {@code DELETE}, of each half of a {@code UNION} and of each query in a {@code FROM} or a {@code WITH}, and an
     * INSERT gives {@code {tenantId}} for its {@code tenant_id} in every row. An {@code OR} belongs in brackets. What this cannot read it
     * refuses. Two things are the author's to get right: a sub-select inside an expression of a query that has the condition, and which
     * table of a join the condition names.
     *
     * @throws IllegalArgumentException for a statement that names no marker, that this cannot hold to one tenant, or that it cannot read
     */
    public static String named(String sql) {
        return scan(sql, new TenantStatement.Expansion() {
            @Override
            public String predicate() {
                return NAMED_PREDICATE;
            }

            @Override
            public String value() {
                return ":" + TENANT_BIND;
            }

            @Override
            public void placeholder() {
                // a named statement has no positional arguments to keep in order
            }
        });
    }

    /** What {@link #TENANT_MARKER} expands to in a named statement. */
    private static final String NAMED_PREDICATE = TENANT_COLUMN + " = :" + TENANT_BIND;

    // ── The rule for a statement that runs WITHOUT a tenant ───────────────────────────────────────────
    // Both chokepoints (the JDBC one and the reactive one) have a schema door and an audited escape hatch,
    // and the rule for each lives here, once. They used to carry a copy apiece, and only one copy had been hardened.

    /**
     * Refuses a statement that may not run through a schema door, which runs with no tenant (the audited allowlist is
     * {@link SchemaStatementAllowlist}: the statement is one of the production schema shapes, written from tokens and nothing
     * else, or it is refused; there is no list of what is refused to finish). The door must not become a way around the
     * tenant requirement: {@code ddl("SELECT ...")} would be an unscoped read, {@code CREATE TABLE t AS SELECT ...} copies every
     * tenant's rows into a table nobody scoped, and a second statement after a separator runs without a predicate.
     */
    public static void requireSchemaStatement(String sql) {
        SchemaStatementAllowlist.require(sql);
    }

    /**
     * A statement that spans tenants, or runs bound to a tenant its caller names, states WHY, and the reason reaches the
     * log line. Returns the reason, so a caller can use it where it logs.
     */
    public static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("a tenant-bound or cross-tenant statement must state its reason");
        }
        return reason;
    }

    /**
     * The ONE walk both halves share: the text is read once, judged ({@link TenantStatement}), and each marker replaced by what
     * {@code expansion} answers, each {@code ?} reported in order. A statement with no marker throws.
     */
    private static String scan(String sql, TenantStatement.Expansion expansion) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL must not be blank");
        }
        TenantStatement statement;
        try {
            statement = new TenantStatement(sql);
            if (statement.hasMarker()) {
                statement.requireOneTenant();
            }
        } catch (TenantStatement.Refused refused) {
            throw new IllegalArgumentException("tenant-scoped statement is not held to one tenant (" + refused.getMessage()
                    + ") — refusing to run unscoped: " + sql);
        }
        if (!statement.hasMarker()) {
            throw new IllegalArgumentException(
                    "tenant-scoped statement must contain " + TENANT_MARKER + " or " + TENANT_VALUE_MARKER
                            + " — refusing to run unscoped: " + sql);
        }
        return statement.expanded(expansion);
    }
}
