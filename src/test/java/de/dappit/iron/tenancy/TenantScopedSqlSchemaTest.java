// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * The rule both tenant chokepoints (the JDBC one and the reactive one) apply to a statement
 * that runs WITHOUT a tenant, once, here (the two used to carry their own copies, and only the
 * reactive one had been hardened against a schema statement that reads).
 */
class TenantScopedSqlSchemaTest {

    @Test
    void ordinarySchemaStatementsPass() {
        for (String sql : new String[] {
                "CREATE TABLE IF NOT EXISTS t (x INT NOT NULL, label VARCHAR(16) DEFAULT 'none')",
                "  create index i on t (x)",
                "ALTER TABLE t ADD COLUMN y VARCHAR(8)",
                "DROP INDEX i",
                "COMMENT ON TABLE t IS 'a table'",
                "CREATE SCHEMA IF NOT EXISTS app"}) {
            assertThatCode(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql).doesNotThrowAnyException();
        }
    }

    @Test
    void aDataStatementOrNothingIsRefusedAsNotASchemaStatement() {
        for (String sql : new String[] {"SELECT * FROM t", "INSERT INTO t VALUES (1)", "UPDATE t SET x = 1",
                "DELETE FROM t", "DROP TABLE t", "TRUNCATE t", "", "   ", null}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(String.valueOf(sql))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("schema statements only");
        }
    }

    @Test
    void aSchemaStatementThatReadsDataIsRefused() {
        // a schema prefix and a cross-tenant copy in one: CREATE TABLE ... AS SELECT lands every tenant's rows in a table
        // nobody scoped
        for (String sql : new String[] {
                "CREATE TABLE copy AS SELECT * FROM t",
                "create table copy as\n  select x from t",
                "CREATE VIEW everyone AS SELECT tenant_id, x FROM t",
                "ALTER TABLE t ADD COLUMN y INT DEFAULT (SELECT 1)"}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reads data");
        }
    }

    @Test
    void anyFormOfCreateAsAQueryIsRefusedNotOnlyTheOneWithTheWordSelect() {
        // CREATE TABLE ... AS has more bodies than SELECT: TABLE src (H2 and PostgreSQL), VALUES, WITH, EXECUTE; and a column list
        // may sit between the name and the AS. A top-level AS in a CREATE is a query that copies rows.
        for (String sql : new String[] {
                "CREATE TABLE copy AS TABLE src",
                "create table copy as table src",
                "CREATE TABLE copy AS VALUES (1), (2)",
                "CREATE TABLE copy AS WITH x AS (VALUES (1)) TABLE x",
                "CREATE TEMP TABLE copy AS TABLE src",
                "CREATE UNLOGGED TABLE copy AS TABLE src",
                "CREATE TABLE copy (a, b) AS TABLE src",
                "CREATE TABLE copy AS (TABLE src)",
                "CREATE TABLE copy\nAS\nTABLE src",
                "CREATE TABLE IF NOT EXISTS copy AS EXECUTE prepared",
                "CREATE VIEW everyone AS TABLE src",
                "CREATE MATERIALIZED VIEW everyone AS TABLE src"}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("production schema shapes");
        }
    }

    @Test
    void aCreateThatCouldDesynchroniseTheLexerIsRefusedWhateverItHides() {
        // The scan once skipped a block comment at the FIRST */, so a nested comment (PostgreSQL nests them) and
        // H2's // comment hid a stray quote that turned the real AS into a "literal". Dollar quotes and backslash escapes
        // (E'\'') desynchronise it the same way. No caller's DDL needs any of them, so a CREATE holding one is refused outright.
        for (String sql : new String[] {
                "CREATE TABLE IF NOT EXISTS app.copied /* /* */ ' */ AS TABLE app.settings",
                "CREATE TABLE c // '\nAS TABLE src",
                "CREATE TABLE c (x TEXT DEFAULT $$'$$) AS TABLE src",
                "CREATE TABLE c (x TEXT DEFAULT E'\\'') AS TABLE src",
                "CREATE TABLE c /* harmless */ (x INT)",
                "CREATE TABLE c -- a comment PostgreSQL ends at the carriage return\rAS TABLE src"}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void anAlterThatRewritesRowsWithUsingIsRefused() {
        // ALTER COLUMN tenant_id TYPE ... USING 'acme' moved every tenant's rows to one tenant (H2 probe).
        for (String sql : new String[] {
                "ALTER TABLE app.settings ALTER COLUMN tenant_id TYPE VARCHAR(128) USING 'acme'",
                "alter table t alter column x type int using (x + 1)"}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("production schema shapes");
        }
        assertThatCode(() -> TenantScopedSql.requireSchemaStatement("CREATE INDEX IF NOT EXISTS i ON t USING gin (doc)"))
                .doesNotThrowAnyException();
    }

    @Test
    void anAsInsideALiteralOrAWordIsNotACreateAsAQuery_andAnExpressionColumnIsNoProductionShape() {
        for (String sql : new String[] {
                "CREATE TABLE t (note VARCHAR(32) DEFAULT 'as it is', label VARCHAR(8))",
                "CREATE TABLE IF NOT EXISTS aspects (x INT, alias VARCHAR(8))",
                "CREATE INDEX t_x ON t (x)"}) {
            assertThatCode(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql).doesNotThrowAnyException();
        }
        // the denylist accepted these (an AS inside parentheses is a column's own); no production caller writes an expression
        // column or a quoted identifier, so the allowlist refuses them, and a caller that one day needs one adds the shape
        for (String sql : new String[] {
                "CREATE TABLE t (x INT, y INT GENERATED ALWAYS AS (x + 1) STORED)",
                "CREATE TABLE \"as\" (x INT)",
                "ALTER TABLE t ADD COLUMN z INT GENERATED ALWAYS AS (x * 2) STORED"}) {
            assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(sql)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("production schema shapes");
        }
    }

    @Test
    void moreThanOneStatementIsRefused() {
        assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement("CREATE TABLE a (x INT); DELETE FROM t"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("one statement");
        assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement("CREATE TABLE a (x INT);"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("one statement");
    }

    @Test
    void aTenantSpanningStatementMustStateItsReason() {
        for (String reason : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> TenantScopedSql.requireReason(reason)).as(String.valueOf(reason))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reason");
        }
        assertThat(TenantScopedSql.requireReason("the review sweep finds a request by its id"))
                .isEqualTo("the review sweep finds a request by its id");
    }
}
