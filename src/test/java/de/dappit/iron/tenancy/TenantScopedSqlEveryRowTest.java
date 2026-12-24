// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A marker in a statement says that its author thought of the tenant, not that the statement is held to one. Each text here names the
 * tenant and still reads or writes another tenant's rows, or cannot be read; each is refused, whichever way it comes in. The texts below
 * them are held to one tenant and go through unchanged.
 */
class TenantScopedSqlEveryRowTest {

    private static final String REFUSED = "refusing to run unscoped";

    @ParameterizedTest
    @ValueSource(strings = {
            // an OR beside the predicate: AND binds first, so the other side is free of it
            "SELECT * FROM t WHERE a = 1 OR b = 2",
            // the predicate ends up in the comment
            "SELECT * FROM t WHERE a = 1 -- note",
            "SELECT * FROM t WHERE a = 1 /* note",
            // no WHERE at all, or one that is not the statement's own
            "SELECT * FROM t",
            "SELECT x AS nowhere FROM t",
            "SELECT 'where' FROM t",
            "SELECT * FROM t -- where",
            "SELECT \"where\" FROM t",
            "SELECT * FROM t JOIN (SELECT id FROM u WHERE a = 1) x ON x.id = t.id",
            "SELECT * FROM t LEFT JOIN (SELECT id FROM u WHERE a = 1) x ON x.id = t.id",
            "SELECT * FROM t LEFT JOIN u ON u.id = (SELECT max(id) FROM u WHERE a = 1) AND u.b = t.b",
            // only the last half, or the last statement, would be scoped
            "SELECT * FROM t WHERE a = 1 UNION SELECT * FROM t WHERE b = 2",
            "DELETE FROM t WHERE a = 1; DELETE FROM u WHERE b = 2",
            "SELECT * FROM t WHERE a = 1;",
            // the predicate would be part of something else
            "SELECT * FROM t WHERE a = 1 ORDER BY b",
            "SELECT * FROM t WHERE a = 1 LIMIT 5",
            "SELECT * FROM t WHERE a = 1 GROUP BY b HAVING count(*) > 1",
            "SELECT * FROM t WHERE a BETWEEN 1",
            "SELECT * FROM t WHERE (a = 1",
            "SELECT * FROM t WHERE a = 'x",
            "SELECT * FROM t WHERE",
            "UPDATE t SET a = 1 WHERE b = 2 RETURNING a"})
    void andTenantRefusesAQueryItCannotHoldToOneTenant(String sql) {
        assertThatThrownBy(() -> TenantScopedSql.andTenant(sql)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM t WHERE 1=1",
            "select * from t where a = 1",
            "SELECT * FROM t WHERE (a = 1 OR b = 2)",
            "SELECT * FROM t WHERE CASE WHEN a = 1 OR b = 2 THEN TRUE ELSE FALSE END",
            "SELECT count(*) FILTER (WHERE a = 1 OR b = 2) AS n FROM t WHERE c = 'a OR b -- c'",
            "SELECT * FROM t WHERE a BETWEEN 1 AND 2",
            "SELECT * FROM t WHERE a = 'it''s' /* OR /* nested */ here */",
            "SELECT * FROM t WHERE a = 1 -- OR\n",
            "SELECT t.from, a AS end FROM t WHERE \"or\" = 1 AND t.or = 1 AND t.case = 2",
            "SELECT * FROM t WHERE a = $$ OR ' $$ AND b = $x$ $$ $x$",
            "SELECT * FROM t WHERE a = E'\\' OR 1=1 --' AND b IS NOT DISTINCT FROM 2",
            "SELECT * FROM t LEFT JOIN u ON u.id = t.id OR u.b = 1 WHERE t.a = 1",
            "SELECT * FROM t WHERE EXISTS (SELECT 1 FROM u WHERE u.a = t.a OR u.b = 1)",
            "UPDATE t SET a = 1 WHERE b = 2",
            "DELETE FROM t WHERE b = 2"})
    void andTenantAppendsToAQueryThatItHoldsToOneTenant(String sql) {
        assertThat(TenantScopedSql.andTenant(sql)).isEqualTo(sql + " AND tenant_id = :__tenant");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM t WHERE {tenant} OR TRUE",
            "SELECT * FROM t WHERE TRUE OR {tenant}",
            "SELECT * FROM t WHERE a = 1 AND {tenant} OR b = 2",
            "SELECT * FROM t WHERE a = 1 OR b = 2 AND {tenant}",
            "SELECT * FROM t WHERE ({tenant} OR TRUE)",
            "SELECT * FROM t WHERE (a = 1 AND ({tenant})) OR b = 2",
            "SELECT * FROM t WHERE {tenant} AND a = 1 OR b = 2",
            "SELECT * FROM t WHERE ({tenant}) AND a = 1 OR b = 2",
            "SELECT * FROM t WHERE tenant_id = {tenantId} OR TRUE",
            "SELECT * FROM t WHERE {tenant} AND a = 1OR b = 2",
            "SELECT * FROM t WHERE {tenant} AND a = 1.OR b = 2",
            "SELECT * FROM t WHERE {tenant} /* */OR/* */ TRUE",
            "SELECT * FROM t WHERE {tenant} AND a = E'\\'' OR b = ''",
            "SELECT * FROM t WHERE NOT {tenant}",
            "SELECT * FROM t WHERE NOT ({tenant})",
            "SELECT * FROM t WHERE NOT (a = 1 AND {tenant})",
            "SELECT * FROM t WHERE a = 1 AND NOT tenant_id = {tenantId}",
            "SELECT * FROM t WHERE {tenant} AND a IN (SELECT a FROM u WHERE coalesce({tenant}, TRUE))",
            "SELECT * FROM t WHERE {tenant} IS NULL",
            "SELECT * FROM t WHERE ({tenant}) = FALSE",
            "SELECT * FROM t WHERE coalesce({tenant}, TRUE)",
            "SELECT * FROM t WHERE CASE WHEN {tenant} THEN TRUE ELSE TRUE END",
            "SELECT * FROM t WHERE a BETWEEN FALSE AND {tenant}",
            "SELECT * FROM t WHERE tenant_id <> {tenantId}",
            "SELECT * FROM t WHERE tenant_id >= {tenantId}",
            "SELECT * FROM t WHERE tenant_id = {tenantId} || a",
            "SELECT * FROM t WHERE owner_id = {tenantId}",
            "SELECT {tenant} FROM t",
            "SELECT {tenantId} AS tenant_id FROM t",
            "SELECT * FROM t WHERE a = {tenantId}",
            "SELECT * FROM t ORDER BY {tenant}",
            "SELECT count(*) FILTER (WHERE {tenant}) FROM t",
            "SELECT count(*) FROM t WHERE a = within GROUP BY b AND {tenant}",
            "SELECT a FROM t GROUP BY a, tenant_id HAVING {tenant}"})
    void aMarkerThatDoesNotHoldForEveryRowIsRefused(String sql) {
        refused(sql);
    }

    /** A number ends where PostgreSQL ends it, so the word behind it is the word it is: the point of {@code 1_000.} makes no name of an OR. */
    @ParameterizedTest
    @ValueSource(strings = {"1", "10", "1.", ".5", "1.5", "1_000", "1_000.", "1_000.25", "1e5", "1.e5", "1.5E-3", "2e+1_0", "0x1F", "0X_1_f", "0o17", "0b101"})
    void anOrBehindANumberIsSeen_andTheNumberIsRead(String number) {
        refused("SELECT * FROM t WHERE {tenant} AND a = " + number + " OR TRUE");
        refused("DELETE FROM t WHERE {tenant} AND a = " + number + "/**/OR TRUE");
        refused("SELECT * FROM t WHERE {tenant} AND a = " + number + "OR TRUE");
        aStatementHeldToOneTenantGoesThroughAsItStands("SELECT c[" + number + ":2] FROM t WHERE a IN (" + number + ", -" + number + ") AND {tenant}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1_", "1__0", "1._5", "1..2", "1.5.2", "1e", "1e+", "1e_5", "0x", "0xg", "0x1F.", "0o8", "0o78", "0b12", "1a", "1 .", "1\u0661"})
    void whatIsNoNumberIsRefused(String text) {
        refused("SELECT * FROM t WHERE {tenant} AND a = " + text + " OR TRUE");
        refused("SELECT * FROM t WHERE {tenant} AND (a = " + text + " OR TRUE)");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM t WHERE id IN (SELECT id FROM u WHERE {tenant})",
            "SELECT * FROM t WHERE (SELECT TRUE FROM u WHERE a = 1 AND {tenant})",
            "SELECT * FROM t LEFT JOIN u ON u.id = t.id AND u.{tenant}",
            "SELECT * FROM t LEFT JOIN u ON u.id = t.id AND u.{tenant} WHERE t.a = 1",
            "SELECT * FROM t JOIN (SELECT * FROM u WHERE {tenant}) x ON x.id = t.id",
            "SELECT * FROM t, (SELECT * FROM u WHERE {tenant}) x",
            "SELECT * FROM (SELECT * FROM t) x WHERE a IN (SELECT a FROM u WHERE {tenant})",
            "SELECT * FROM (t JOIN u USING (id)) JOIN (SELECT * FROM u WHERE {tenant}) x USING (id)",
            "SELECT * FROM t WHERE {tenant} UNION SELECT * FROM t",
            "SELECT a case FROM t WHERE b = 1 UNION SELECT c end FROM t WHERE {tenant}",
            "SELECT a case, b when FROM t UNION SELECT c, d end FROM t WHERE {tenant}",
            "SELECT * FROM t UNION ALL SELECT * FROM t WHERE {tenant}",
            "SELECT * FROM t WHERE {tenant} EXCEPT (SELECT * FROM t WHERE a = 1)",
            "(SELECT * FROM t) INTERSECT (SELECT * FROM t WHERE {tenant})",
            "SELECT * FROM t WHERE {tenant} UNION TABLE t",
            "(SELECT * FROM t WHERE {tenant}) x, t",
            "WITH q AS (SELECT * FROM t) SELECT * FROM q JOIN u USING (id) WHERE {tenant}",
            "WITH q AS (SELECT * FROM t WHERE {tenant}) SELECT * FROM t",
            "WITH q AS (SELECT * FROM t WHERE {tenant}) SELECT * FROM q, public.q",
            "WITH public AS (SELECT * FROM t WHERE {tenant}) SELECT * FROM public.t",
            "WITH q AS (DELETE FROM t RETURNING *) SELECT * FROM q WHERE {tenant}",
            "SELECT * FROM t WHERE {tenant}; DELETE FROM t",
            "DELETE FROM t; SELECT * FROM t WHERE {tenant}",
            "UPDATE t SET a = 1",
            "UPDATE t SET a = (SELECT max(a) FROM t WHERE {tenant})",
            "UPDATE t SET a = 1 FROM (SELECT id FROM u WHERE {tenant}) x WHERE x.id = t.id",
            "UPDATE t SET tenant_id = {tenantId} WHERE a = 1",
            "UPDATE t SET tenant_id = 'other' WHERE {tenant}",
            "UPDATE t SET a = 1, (b, tenant_id) = (1, 'other') WHERE {tenant}",
            "DELETE FROM t USING (SELECT id FROM u WHERE {tenant}) x WHERE x.id = t.id"})
    void aReadOrAWriteBesideTheScopedOneIsRefused(String sql) {
        refused(sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO t (id, name) VALUES (?, {tenantId})",
            "INSERT INTO t VALUES (?, {tenantId})",
            "INSERT INTO t (id, tenant_id) VALUES ({tenantId}, ?)",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}), (?, 'other')",
            "INSERT INTO t (id, tenant_id) VALUES (?, coalesce(?, {tenantId}))",
            "INSERT INTO t (id, tenant_id) SELECT id, {tenantId} FROM t",
            "INSERT INTO t (id, tenant_id) SELECT id, tenant_id FROM t WHERE a = {tenantId}",
            "INSERT INTO t (id, tenant_id) SELECT u.*, {tenantId} FROM u WHERE {tenant}",
            "INSERT INTO t (id, tenant_id) SELECT id, {tenantId} FROM u WHERE {tenant} UNION ALL SELECT id, 'other' FROM u WHERE {tenant}",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT (id) DO UPDATE SET a = 1",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT ON CONSTRAINT t_pk DO UPDATE SET a = 1",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT (id) DO UPDATE SET a = 1 WHERE EXCLUDED.{tenant}",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT (id) DO UPDATE SET a = 1 WHERE t.{tenant} OR t.b",
            "INSERT INTO t (id, tenant_id) SELECT 1, {tenantId} FROM (SELECT 1) a JOIN (SELECT 1) b ON conflict = 1 JOIN u ON TRUE "
                    + "ON CONFLICT DO NOTHING",
            "INSERT INTO t (id, tenant_id) SELECT 1, {tenantId} FROM (SELECT 1) a JOIN (SELECT 1) b ON conflict(1) WHERE TRUE "
                    + "UNION SELECT id, {tenantId} FROM u ON CONFLICT DO NOTHING",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT (tenant_id)",
            "INSERT INTO t (id, tenant_id) VALUES (?, {tenantId}) ON CONFLICT (tenant_id) DO UPDATE SET a = 1 FROM u"})
    void anInsertThatDoesNotStampEveryRow_orUpdatesAnotherTenantsIsRefused(String sql) {
        refused(sql);
    }

    /** What the reader does not know is refused too: it does not guess what the database makes of it. */
    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM t WHERE {tenant} AND a = 'x",
            "SELECT * FROM t WHERE {tenant} /* /* */",
            "SELECT * FROM t WHERE {tenant} AND a = $x$ $y$",
            "SELECT * FROM t WHERE {tenant} AND \"a = 1",
            "SELECT * FROM t WHERE {tenant} AND a = E'x'\n'\\' AND b = ' OR TRUE --'",
            "SELECT * FROM t WHERE ({tenant}",
            "SELECT * FROM t WHERE {tenant})",
            "SELECT * FROM t WHERE ({tenant}]",
            "SELECT * FROM t WHERE {tenant} AND CASE a = 1",
            "SELECT * FROM t WHERE {tenant} AND a = 1 END",
            "SELECT * FROM t WHERE {tenant} AND `a` = 1",
            "SELECT * FROM t WHERE {tenant} AND a = \\1",
            "SELECT * FROM t WHERE {tenant} AND a = {other}",
            "SELECT * FROM t WHERE {tenant} AND a = 1\u00a0OR TRUE",
            "SELECT * FROM t WHERE {tenant} AND a = 1\u200bOR TRUE",
            "SELECT * FROM t WHERE {tenant} AND",
            "SELECT * FROM t WHERE {tenant} WHERE TRUE",
            "SELECT * FROM t WHERE a = 1 AND WHERE {tenant}",
            "SELECT * FROM WHERE {tenant}",
            "SELECT * INTO copy FROM t WHERE {tenant}",
            "MERGE INTO t USING u ON t.id = u.id AND {tenant} WHEN MATCHED THEN DELETE",
            "TRUNCATE t -- {tenant}\n, {tenant}",
            "WITH q (SELECT 1) SELECT * FROM t WHERE {tenant}",
            "{tenant}",
            "; {tenant}"})
    void whatCannotBeReadIsRefused(String sql) {
        refused(sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM t WHERE {tenant}",
            "SELECT * FROM t WHERE {tenant};",
            "-- why\nSELECT * FROM t WHERE {tenant} AND (a = 1 OR b = 2) ORDER BY a DESC LIMIT 1 FOR UPDATE SKIP LOCKED",
            "SELECT * FROM t WHERE ((a = 1 AND ({tenant})) AND b BETWEEN 1 AND 2)",
            "SELECT * FROM t AS x WHERE x.a = 1 AND x.{tenant}",
            "SELECT * FROM t x WHERE {tenantId} = x.tenant_id AND NOT a",
            "SELECT * FROM t WHERE TENANT_ID = {tenantId}",
            "SELECT * FROM t WHERE {tenant} AND c & \"d\" = 1 AND u & \"d\" = 1 AND U & 'd' = '' AND menu&\"d\" = 1",
            "SELECT * FROM t WHERE \"tenant_id\" = {tenantId}",
            "SELECT * FROM a.t JOIN a.u ON u.id = t.id OR u.b = 1 LEFT JOIN v USING (id) WHERE t.{tenant}",
            "SELECT * FROM t LEFT JOIN u ON u.{tenant} AND u.id = t.id AND left(u.a, 1) = 'x' WHERE t.{tenant}",
            "SELECT * FROM t WHERE {tenant} UNION ALL (SELECT * FROM t WHERE {tenant} ORDER BY a) ORDER BY b",
            "SELECT * FROM (SELECT * FROM t WHERE {tenant}) x JOIN LATERAL (SELECT * FROM u WHERE {tenant}) y ON TRUE",
            "SELECT * FROM unnest(ARRAY[1, 2]) WITH ORDINALITY AS n(id, at) JOIN (SELECT * FROM t WHERE {tenant}) x USING (id)",
            "SELECT EXISTS (SELECT 1 FROM t WHERE {tenant}) AS there, coalesce((SELECT max(a) FROM t WHERE {tenant}), 0)",
            "SELECT count(*) FILTER (WHERE a OR b), percentile_cont(0.5) WITHIN GROUP (ORDER BY a), sum(a) OVER w FROM t WHERE {tenant} "
                    + "GROUP BY c HAVING count(*) > 1 WINDOW w AS (ORDER BY a)",
            "SELECT CASE WHEN a THEN percentile_cont(0.5) WITHIN GROUP (ORDER BY b) END FROM t WHERE {tenant}",
            "((SELECT * FROM t WHERE {tenant}) LIMIT 1) OFFSET 1",
            "SELECT a, (SELECT max(b) FROM u WHERE u.id = t.id) FROM t WHERE {tenant}",
            "WITH q AS (SELECT * FROM t WHERE {tenant}), r AS NOT MATERIALIZED (SELECT * FROM q) SELECT * FROM q JOIN r USING (id)",
            "WITH RECURSIVE q (id) AS (SELECT id FROM t WHERE {tenant} UNION ALL SELECT t.id FROM t JOIN q ON t.up = q.id WHERE t.{tenant}) "
                    + "SELECT * FROM q",
            "WITH q AS (UPDATE t SET a = 1 WHERE {tenant} RETURNING *) SELECT * FROM q",
            "UPDATE t SET a = 1, tenant_id = {tenantId} FROM u WHERE u.id = t.id AND t.{tenant} RETURNING t.a",
            "DELETE FROM t USING u WHERE u.id = t.id AND t.{tenant}",
            "INSERT INTO t (id, tenant_id) VALUES (:a, {tenantId}), (:b, {tenantId}) RETURNING id",
            "INSERT INTO s.t AS x (tenant_id, id) SELECT {tenantId} AS tenant_id, id FROM u WHERE {tenant}",
            "INSERT INTO t (id, tenant_id) SELECT :a, {tenantId} WHERE NOT EXISTS (SELECT 1 FROM t WHERE {tenant} AND id = :a)",
            "INSERT INTO t (id, tenant_id) VALUES (:a, {tenantId}) ON CONFLICT DO NOTHING",
            "INSERT INTO t (id, tenant_id) VALUES (:a, {tenantId}) ON CONFLICT (tenant_id, id) WHERE a = 1 DO UPDATE SET b = EXCLUDED.b "
                    + "WHERE t.c < EXCLUDED.c RETURNING id",
            "INSERT INTO t (id, tenant_id) VALUES (:a, {tenantId}) ON CONFLICT (id) DO UPDATE SET b = EXCLUDED.b WHERE t.{tenant}"})
    void aStatementHeldToOneTenantGoesThroughAsItStands(String sql) {
        String positional = sql.replaceAll("(?<!:):[ab]\\b", "?");
        Object[] args = positional.chars().filter(c -> c == '?').mapToObj(c -> "arg").toArray();

        assertThat(TenantScopedSql.named(sql)).isEqualTo(sql.replace("{tenantId}", ":__tenant").replace("{tenant}", "tenant_id = :__tenant"));
        assertThat(TenantScopedSql.splice(positional, "acme", args).sql())
                .isEqualTo(positional.replace("{tenantId}", "?").replace("{tenant}", "tenant_id = ?"));
    }

    /** {@code U&"tenant\\005fid"} is {@code tenant_id} to PostgreSQL: a name nobody here compares may not stand in a statement. */
    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE t SET U&\"tenant\\005fid\" = 'other' WHERE {tenant}",
            "UPDATE t SET u&\"tenant\\005fid\" = 'other' WHERE {tenant}",
            "UPDATE t SET U&\"tenant!005fid\" UESCAPE '!' = 'other' WHERE {tenant}",
            "INSERT INTO t (id, U&\"tenant\\005fid\") VALUES (:id, {tenantId})",
            "INSERT INTO t (tenant_id, U&\"n\\0061me\") VALUES ({tenantId}, :name)",
            "SELECT * FROM U&\"t\\0061ble\" WHERE {tenant}",
            "SELECT * FROM t WHERE {tenant} AND a = U&'d\\0061ta'"
    })
    void aNameOrALiteralWithEscapedCharactersIsRefused(String sql) {
        refused(sql);
        assertThatThrownBy(() -> TenantScopedSql.named(sql)).hasMessageContaining("written U& with escaped characters is not read");
    }

    private static void refused(String sql) {
        Object[] args = sql.chars().filter(c -> c == '?').mapToObj(c -> "arg").toArray();
        assertThatThrownBy(() -> TenantScopedSql.named(sql)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(REFUSED);
        assertThatThrownBy(() -> TenantScopedSql.splice(sql, "acme", args)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(REFUSED);
    }
}
