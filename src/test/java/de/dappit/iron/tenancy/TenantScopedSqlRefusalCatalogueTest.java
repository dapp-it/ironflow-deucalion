// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A catalogue of schema statements, judged against {@link TenantScopedSql#requireSchemaStatement}, which is now the {@link SchemaStatementAllowlist}
 * (the denylist this catalogue was written against had its three lists, and the gaps it recorded are refused now). The
 * guard sits in front of {@code ddl()}, the door that runs a schema statement with NO tenant bound, so a statement that copies,
 * moves or exposes table rows must be refused there. The existing {@code TenantScopedSqlSchemaTest} pins the cases the re-verifies
 * found; this one asks the question the other way round: every form of the dangerous statements, behind every comment, quoting and
 * whitespace style, and every DDL that reaches rows WITHOUT an {@code AS}. It has three lists, and a form belongs to exactly one:
 *
 * <ol>
 *   <li><b>Refused</b> (green): the guard refuses it. {@code CREATE ... AS} with each body (SELECT, TABLE, VALUES, WITH, EXECUTE)
 *       behind each separator style; the quoting styles PostgreSQL and H2 accept; SELECT INTO; semicolons; ALTER ... USING.</li>
 *   <li><b>Allowed, harmless</b> (green): the guard accepts it, and it cannot copy, move or expose rows. Each carries its reason, so
 *       the guard's silence is a judgement on record, and a later tightening cannot quietly refuse legitimate DDL.</li>
 *   <li><b>Harmful, and once accepted</b>: the forms the denylist let through. The allowlist refuses each of them, and
 *       {@link #everyGapTheDenylistLeftIsRefused} holds it, with the reason that names the form.</li>
 * </ol>
 *
 * <p>Evidence is marked. {@code [H2 run]}: executed on H2 2.4.240 (every compatibility mode for the quoting forms; the repository uses
 * H2 in its default mode in tests and PostgreSQL in production). {@code [PG docs]}: from the PostgreSQL documentation and not run;
 * a judgement, not a measurement. Printable names escape control characters, so a form feed in a name cannot break a test report.
 */
class TenantScopedSqlRefusalCatalogueTest {

    // ── helpers ─────────────────────────────────────────────────────────────────────────────────────────────────────────

    private static void assertRefused(String sql) {
        assertThatThrownBy(() -> TenantScopedSql.requireSchemaStatement(sql)).as(show(sql))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertAccepted(String sql) {
        assertThatCode(() -> TenantScopedSql.requireSchemaStatement(sql)).as(show(sql)).doesNotThrowAnyException();
    }

    private static void assertAllRefused(String... forms) {
        for (String sql : forms) {
            assertRefused(sql);
        }
    }

    /** A statement as one readable line: control and non-ASCII characters escaped, so a name never carries a raw CR or form feed. */
    static String show(String sql) {
        if (sql == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder();
        for (char c : sql.toCharArray()) {
            switch (c) {
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\f' -> out.append("\\f");
                case 0x0b -> out.append("\\v");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    // ── 1. REFUSED ──────────────────────────────────────────────────────────────────────────────────────────────────────

    /** Every body a {@code CREATE ... AS} can have: SELECT, TABLE, VALUES, WITH and EXECUTE. */
    private static final String[] BODIES = {"SELECT * FROM src", "TABLE src", "VALUES (1)", "WITH c AS (VALUES (1)) TABLE c", "EXECUTE p"};

    /** Every CREATE form that takes an {@code AS <query>}. */
    private static final String[] FRAMES = {"CREATE TABLE t", "CREATE TABLE t (a, b)", "CREATE VIEW v", "CREATE MATERIALIZED VIEW m",
            "CREATE TEMP TABLE t", "CREATE TABLE IF NOT EXISTS t", "CREATE OR REPLACE VIEW v", "CREATE UNLOGGED TABLE t"};

    /** What can stand on either side of the AS: whitespace of every kind PostgreSQL or H2 reads, and every comment style. */
    private static final Map<String, String> SEPARATORS = new LinkedHashMap<>();

    static {
        SEPARATORS.put("space", " ");
        SEPARATORS.put("tab", "\t");
        SEPARATORS.put("line feed", "\n");
        SEPARATORS.put("carriage return", "\r");
        SEPARATORS.put("CRLF", "\r\n");
        SEPARATORS.put("form feed", "\f");
        SEPARATORS.put("vertical tab", "\u000b");
        SEPARATORS.put("block comment", " /* c */ ");
        SEPARATORS.put("nested block comment", " /* /* n */ */ ");
        SEPARATORS.put("// comment (H2)", " // c\n");
        SEPARATORS.put("-- comment ended by LF", " -- c\n");
        SEPARATORS.put("-- comment ended by CR", " -- c\r");
        SEPARATORS.put("dollar quote", " $$ x $$ ");
    }

    static Stream<Arguments> createAsBehindEverySeparator() {
        List<Arguments> forms = new ArrayList<>();
        for (String body : BODIES) {
            for (String frame : FRAMES) {
                for (Map.Entry<String, String> sep : SEPARATORS.entrySet()) {
                    forms.add(Arguments.of(body + " | " + frame + " | " + sep.getKey(),
                            frame + sep.getValue() + "AS" + sep.getValue() + body));
                }
            }
        }
        return forms.stream();
    }

    /** Quoting styles around the name or in a default, each a way to make a lexer lose its place before the AS. */
    private static Map<String, String> quotingStyles(String body) {
        Map<String, String> styles = new LinkedHashMap<>();
        styles.put("doubled quote in a quoted identifier", "CREATE TABLE \"a\"\"b\" AS " + body);
        styles.put("paren in a quoted identifier", "CREATE TABLE \"a(\" AS " + body);
        styles.put("U&\"..\" UESCAPE", "CREATE TABLE U&\"d!0061t\" UESCAPE '!' AS " + body);
        styles.put("U&\"..\" with a backslash escape", "CREATE TABLE U&\"d\\0061t\" AS " + body);
        styles.put("U&'..' UESCAPE", "CREATE TABLE t (c TEXT DEFAULT U&'!0041' UESCAPE '!') AS " + body);
        styles.put("E'..' string", "CREATE TABLE t (c TEXT DEFAULT E'x') AS " + body);
        styles.put("E'..' with a backslash quote", "CREATE TABLE t (c TEXT DEFAULT E'\\'') AS " + body);
        styles.put("E'..' with a doubled quote", "CREATE TABLE t (c TEXT DEFAULT E'it''s') AS " + body);
        styles.put("dollar quote holding a quote", "CREATE TABLE t (c TEXT DEFAULT $$'$$) AS " + body);
        styles.put("tagged dollar quote", "CREATE TABLE t (c TEXT DEFAULT $q$'$q$) AS " + body);
        styles.put("AS straight after a paren", "CREATE TABLE t (a INT)AS " + body);
        styles.put("AS straight before a paren", "CREATE TABLE t AS(" + body + ")");
        return styles;
    }

    static Stream<Arguments> createAsBehindEveryQuotingStyle() {
        List<Arguments> forms = new ArrayList<>();
        for (String body : BODIES) {
            quotingStyles(body).forEach((style, sql) -> forms.add(Arguments.of(body + " | " + style, sql)));
        }
        return forms.stream();
    }

    /** Statements refused for a reason other than the AS scan: not a schema statement, a read, a second statement, USING, no AS at all. */
    static Stream<Arguments> otherRefusedForms() {
        return Stream.of(
                // SELECT INTO, in every leading shape the prefix check could be argued out of
                Arguments.of("SELECT INTO", "SELECT * INTO copy FROM src"),
                Arguments.of("SELECT INTO behind leading spaces", "   SELECT * INTO copy FROM src"),
                Arguments.of("SELECT INTO behind a leading comment", "/* c */ SELECT * INTO copy FROM src"),
                Arguments.of("SELECT INTO behind a form feed", "\fSELECT * INTO copy FROM src"),
                Arguments.of("SELECT INTO under a WITH", "WITH c AS (SELECT 1) SELECT * INTO copy FROM c"),
                Arguments.of("INSERT ... SELECT", "INSERT INTO t SELECT * FROM src"),
                Arguments.of("COPY ... TO", "COPY t TO '/tmp/x'"),
                Arguments.of("TABLE as a statement", "TABLE src"),
                Arguments.of("VALUES as a statement", "VALUES (1)"),
                Arguments.of("a SELECT word in a mixed-case CREATE", "CREATE TABLE t AS sElEcT 1"),
                Arguments.of("a SELECT word inside a comment", "CREATE TABLE t (c INT) -- select\n"),
                // anything with a semicolon
                Arguments.of("a second statement", "CREATE TABLE a (x INT); DELETE FROM t"),
                Arguments.of("a second statement on its own line", "CREATE TABLE a (x INT)\n;\nDROP TABLE t"),
                Arguments.of("a trailing semicolon", "CREATE TABLE a (x INT);"),
                Arguments.of("a semicolon in a comment", "CREATE TABLE t (c INT) -- a;b\n"),
                // CREATE RULE always carries an AS ... ON, so the AS scan refuses it whatever it does
                Arguments.of("CREATE RULE ... DO ALSO INSERT", "CREATE RULE r AS ON INSERT TO t DO ALSO INSERT INTO copy VALUES (NEW.a)"),
                Arguments.of("CREATE OR REPLACE RULE", "CREATE OR REPLACE RULE r AS ON UPDATE TO t DO ALSO NOTIFY x"),
                Arguments.of("CREATE RULE ... DO INSTEAD SELECT", "CREATE RULE r AS ON SELECT TO t DO INSTEAD SELECT * FROM src"),
                // a policy and a trigger are refused here for the AS they carry (the forms without one are the last list below)
                Arguments.of("CREATE POLICY ... AS PERMISSIVE", "CREATE POLICY p ON t AS PERMISSIVE USING (true)"),
                Arguments.of("CREATE TRIGGER ... REFERENCING ... AS", "CREATE TRIGGER trg AFTER INSERT ON t REFERENCING NEW TABLE AS n FOR EACH STATEMENT EXECUTE FUNCTION f()"),
                // ALTER ... USING rewrites rows: it moves every tenant's rows to one
                Arguments.of("ALTER ... TYPE ... USING 'acme'", "ALTER TABLE t ALTER COLUMN tenant_id TYPE VARCHAR(8) USING 'acme'"),
                Arguments.of("alter ... using, lower case", "alter table t alter column x type int using x"),
                Arguments.of("ALTER ... USING behind a comment", "ALTER TABLE t ALTER COLUMN x TYPE int /* c */ USING 'acme'"),
                Arguments.of("ALTER POLICY ... USING (true)", "ALTER POLICY p ON t USING (true)"),
                // not a schema statement at all
                Arguments.of("a comment before the CREATE", "/* c */ CREATE TABLE t (x INT)"),
                Arguments.of("a line comment before the CREATE", "-- c\nCREATE TABLE t (x INT)"),
                Arguments.of("a no-break space before the CREATE", " CREATE TABLE t (x INT)"),
                Arguments.of("an INSERT", "INSERT INTO t VALUES (1)"),
                Arguments.of("a DELETE", "DELETE FROM t"),
                Arguments.of("a DROP TABLE", "DROP TABLE t"),
                Arguments.of("a TRUNCATE", "TRUNCATE t"),
                Arguments.of("a GRANT", "GRANT ALL ON t TO PUBLIC"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("createAsBehindEverySeparator")
    void aCreateAsQueryIsRefusedBehindEverySeparator(String id, String sql) {
        assertRefused(sql);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("createAsBehindEveryQuotingStyle")
    void aCreateAsQueryIsRefusedBehindEveryQuotingStyle(String id, String sql) {
        assertRefused(sql);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("otherRefusedForms")
    void everyOtherDangerousFormIsRefused(String id, String sql) {
        assertRefused(sql);
    }

    @Test
    void theCatalogueIsNotVacuous() {
        assertThat(createAsBehindEverySeparator().count()).as("AS bodies x frames x separators")
                .isEqualTo((long) BODIES.length * FRAMES.length * SEPARATORS.size());
        assertThat(createAsBehindEveryQuotingStyle().count()).as("bodies x quoting styles").isEqualTo((long) BODIES.length * 12);
        assertThat(otherRefusedForms().count()).as("other refused forms").isGreaterThan(30);
        assertThat(show("a\r\nb\f\u000b ")).as("a name never carries a raw control character").isEqualTo("a\\r\\nb\\f\\v\\u00a0");
    }

    // ── 2. ACCEPTED (the allowlisted shapes) and what the denylist used to accept (no production shape: refused now) ────────────────────────────────────────────────────────────────────────────────────────────

    /** A form with the reason it is accepted, or the reason it was once judged harmless. */
    private record Harmless(String sql, String reason) {}

    private static final List<Harmless> ACCEPTED = List.of(
            new Harmless("CREATE TABLE t (x INT NOT NULL, tenant_id VARCHAR(64) NOT NULL)", "defines an empty table"),
            new Harmless("CREATE INDEX i ON t (x)", "an index holds its own structure over the rows; nothing leaves the table"),
            new Harmless("CREATE SCHEMA IF NOT EXISTS app", "an empty schema"),
            new Harmless("COMMENT ON TABLE t IS 'a table'", "metadata"),
            new Harmless("DROP INDEX i", "drops an index; the rows stay"),
            new Harmless("ALTER TABLE t ADD COLUMN y VARCHAR(8)", "adds a column"),
            new Harmless("create table t (x int)", "keywords are not case sensitive"),
            new Harmless("CREATE TABLE t (c TEXT DEFAULT 'select')", "a literal is data: the word SELECT inside it runs nothing (the lexer reads it as a string, the grammar admits it only after DEFAULT)"),
            new Harmless("CREATE TABLE t (c TEXT DEFAULT 'a;b')", "a semicolon inside a literal is no separator: the literal is one token"),
            new Harmless("CREATE\nTABLE t (x INT)", "any whitespace separates tokens: a text block that breaks the line after CREATE is the same statement"),
            new Harmless("CREATE INDEX i ON t USING gin (doc)", "an index with a method from the fixed list (btree, hash, gin, gist, brin); an index method is not an ALTER ... USING that rewrites rows"));

    /**
     * Forms the DENYLIST accepted as harmless (each carries the reason it was): none is a shape a production caller writes, so the
     * allowlist refuses them all. A shape a caller one day needs is added to {@link SchemaStatementAllowlist} with that caller, in a
     * diff someone reads; until then the door stays shut, which is the point of an allowlist.
     */
    private static final List<Harmless> NOT_A_PRODUCTION_SHAPE = List.of(
            new Harmless("CREATE TABLE copy (LIKE src INCLUDING ALL)", "copies src's STRUCTURE (columns, defaults, indexes), never its rows [PG docs]"),
            new Harmless("CREATE TABLE child () INHERITS (parent)", "an EMPTY child; the rows an INHERIT exposes are the ALTER's (a known gap below) [PG docs]"),
            new Harmless("CREATE TABLE child PARTITION OF parent FOR VALUES IN ('acme')", "an empty partition; PostgreSQL refuses it when the default partition already holds rows for it, it does not move them [PG docs]"),
            new Harmless("CREATE TABLE child PARTITION OF parent DEFAULT", "an empty default partition [PG docs]"),
            new Harmless("CREATE TABLE t (x INT) PARTITION BY RANGE (x)", "defines an empty partitioned table"),
            new Harmless("CREATE UNIQUE INDEX i ON t (x) WHERE x > 0", "a partial index"),
            new Harmless("CREATE SCHEMA s AUTHORIZATION other", "an empty schema with an owner; the owner has no table in it [PG docs]"),
            new Harmless("CREATE SEQUENCE s", "a counter"),
            new Harmless("CREATE EXTENSION IF NOT EXISTS pg_trgm", "installs objects from the server's own extension directory; moves no existing row [PG docs]"),
            new Harmless("CREATE SERVER s FOREIGN DATA WRAPPER postgres_fdw OPTIONS (host 'x')", "defines access to REMOTE data; sending local rows out needs an INSERT or COPY, and this door refuses both [PG docs]"),
            new Harmless("CREATE FOREIGN TABLE f (a int) SERVER s", "a window onto remote rows; moves no local row [PG docs]"),
            new Harmless("CREATE USER MAPPING FOR CURRENT_USER SERVER s OPTIONS (user 'u')", "credentials for a remote server; moves no row [PG docs]"),
            new Harmless("CREATE LINKED TABLE l ('org.h2.Driver', 'jdbc:h2:mem:x', 'sa', '', 'T')", "a link to remote rows; moves no local row [H2 docs; the run could not reach a remote]"),
            new Harmless("CREATE EVENT TRIGGER e ON ddl_command_end EXECUTE FUNCTION f()", "fires on DDL events, not on rows [PG docs]"),
            new Harmless("CREATE ALIAS EXEC FOR \"java.lang.System.currentTimeMillis\"", "defines a callable and runs nothing until a statement calls it; every other door's statements are authored in code [H2 run: accepted, creates no rows]"),
            new Harmless("CREATE ROLE leaker LOGIN PASSWORD 'x' BYPASSRLS", "BYPASSRLS alone reads nothing: the role holds no table privilege, and GRANT is refused at this door [PG docs]"),
            new Harmless("DROP INDEX CONCURRENTLY i", "drops an index; the rows stay [PG docs]"),
            new Harmless("ALTER TABLE t ADD COLUMN z INT GENERATED ALWAYS AS (x * 2) STORED", "a generated column cannot read another row [PG docs]"),
            new Harmless("ALTER TABLE t ALTER COLUMN x TYPE BIGINT", "a cast in place; with USING it would be refused"),
            new Harmless("ALTER TABLE t DROP COLUMN tenant_id", "destroys the scoping column: every scoped statement then fails LOUDLY; moves and exposes nothing (an integrity matter, not this rule)"),
            new Harmless("ALTER TABLE t RENAME COLUMN tenant_id TO owner_id", "same: every scoped statement fails loudly; no row moves"),
            new Harmless("ALTER TABLE t RENAME TO u", "the rows follow the name [H2 run: 2 rows under the new name, none under the old]"),
            new Harmless("ALTER TABLE t REPLICA IDENTITY FULL", "changes what a publication would carry; there is none until a CREATE PUBLICATION (a known gap) [PG docs]"),
            new Harmless("ALTER TABLE t SET TABLESPACE other", "moves the files, not the rows' visibility [PG docs]"),
            new Harmless("ALTER SEQUENCE s RESTART WITH 5", "a counter"),
            new Harmless("ALTER TABLE t DISABLE TRIGGER ALL", "weakens integrity checks; moves and exposes no row [PG docs]"),
            new Harmless("ALTER TABLE t ENABLE ROW LEVEL SECURITY", "tightens row-level security [PG docs]"),
            new Harmless("ALTER TABLE t FORCE ROW LEVEL SECURITY", "tightens it: the owner is subject too [PG docs]"),
            new Harmless("ALTER TABLE parent DETACH PARTITION child", "removes the child's rows from the parent's view and exposes nothing: a loud data loss, not a leak [PG docs]"),
            new Harmless("ALTER TABLE child NO INHERIT parent", "same, for inheritance [PG docs]"),
            new Harmless("ALTER VIEW v SET SCHEMA other", "moves a view DEFINITION; no row is in it [PG docs]"),
            new Harmless("CREATE TABLE t -- c\f AS -- c\f TABLE src", "a -- comment runs to LF or CR, a form feed does not end it, so the AS is INSIDE the comment on both engines [H2 run: an EMPTY table t is created in every mode]"),
            new Harmless("CREATE TABLE t # '\n AS TABLE src", "# is not a comment in any H2 mode nor in PostgreSQL [H2 run: a syntax error in all nine modes]"),
            new Harmless("CREATE TABLE t (c INT)； DROP TABLE t", "U+FF1B is not a statement separator [H2 run: a syntax error in three modes, the victim table intact]"),
            new Harmless("CREATE TABLE t (c INT); DROP TABLE t", "U+037E (Greek question mark) is not a statement separator [H2 run: a syntax error in three modes, the victim table intact]"),
            new Harmless("\fCREATE TABLE t (x INT)", "leading form feed is whitespace; the prefix is judged after stripLeading"),
            new Harmless("\u000bCREATE TABLE t (x INT)", "leading vertical tab is whitespace"));

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedForms")
    void anAllowlistedShapeIsAccepted(String shown, String reason, String sql) {
        assertAccepted(sql);
    }

    static Stream<Arguments> acceptedForms() {
        return ACCEPTED.stream().map(h -> Arguments.of(show(h.sql()), h.reason(), h.sql()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("notProductionShapes")
    void aFormThatIsNoProductionShapeIsRefused(String shown, String reason, String sql) {
        assertRefused(sql);
    }

    static Stream<Arguments> notProductionShapes() {
        return NOT_A_PRODUCTION_SHAPE.stream().map(h -> Arguments.of(show(h.sql()), h.reason(), h.sql()));
    }

    // ── 3. HARMFUL, ONCE ACCEPTED: the gaps the denylist left ────────────────────────────────────────────────────────────────────────────

    private static final String BACKTICK_TABLE = "CREATE TABLE `a(` AS TABLE src";
    private static final String BACKTICK_QUOTE = "CREATE TABLE `a'` AS TABLE src";
    private static final String BACKTICK_VIEW = "CREATE VIEW `v(` AS TABLE src";
    private static final String BRACKET_TABLE = "CREATE TABLE [a(] AS TABLE src";
    private static final String TRIGGER_FUNCTION = "CREATE TRIGGER trg AFTER INSERT ON t FOR EACH ROW EXECUTE FUNCTION f()";
    private static final String TRIGGER_PROCEDURE = "CREATE TRIGGER trg AFTER INSERT ON t FOR EACH ROW EXECUTE PROCEDURE f()";
    private static final String TRIGGER_H2_CALL = "CREATE TRIGGER trg AFTER INSERT ON t FOR EACH ROW CALL \"Spy\"";
    private static final String POLICY_USING = "CREATE POLICY p ON t USING (true)";
    private static final String POLICY_PUBLIC = "CREATE POLICY p ON t FOR ALL TO PUBLIC USING (true) WITH CHECK (true)";
    private static final String ALTER_POLICY_PUBLIC = "ALTER POLICY p ON t TO PUBLIC";
    private static final String RLS_DISABLE = "ALTER TABLE t DISABLE ROW LEVEL SECURITY";
    private static final String RLS_NO_FORCE = "ALTER TABLE t NO FORCE ROW LEVEL SECURITY";
    private static final String ATTACH_PARTITION = "ALTER TABLE parent ATTACH PARTITION child FOR VALUES IN ('acme')";
    private static final String ATTACH_DEFAULT = "ALTER TABLE parent ATTACH PARTITION child DEFAULT";
    private static final String INHERIT = "ALTER TABLE child INHERIT parent";
    private static final String SET_SCHEMA = "ALTER TABLE app.settings SET SCHEMA public";
    private static final String OWNER_TO = "ALTER TABLE t OWNER TO other";
    private static final String DEFAULT_PRIVILEGES = "ALTER DEFAULT PRIVILEGES GRANT ALL ON TABLES TO PUBLIC";
    private static final String PUBLICATION_TABLE = "CREATE PUBLICATION pub FOR TABLE t";
    private static final String PUBLICATION_ALL = "CREATE PUBLICATION pub FOR ALL TABLES";
    private static final String ALTER_PUBLICATION = "ALTER PUBLICATION pub ADD TABLE t";
    private static final String SUBSCRIPTION = "CREATE SUBSCRIPTION sub CONNECTION 'host=x' PUBLICATION pub";
    private static final String ALTER_ROLE_BYPASSRLS = "ALTER ROLE app BYPASSRLS";
    private static final String ALTER_USER_SUPERUSER = "ALTER USER app WITH SUPERUSER";
    private static final String CREATE_ROLE_SUPERUSER = "CREATE ROLE leaker LOGIN SUPERUSER";
    private static final String CREATE_USER_ADMIN = "CREATE USER leaker PASSWORD 'x' ADMIN";

    /** Every harmful form the DENYLIST left accepted, with why it is harmful and the evidence: the allowlist refuses each (none is a shape). */
    private static final List<Harmless> KNOWN_GAPS = List.of(
            new Harmless(BACKTICK_TABLE, "H2 reads a backtick as an identifier quote in EVERY mode, the guard does not lex it, sees the ( and misses the AS [H2 run: 2 rows copied into a new table, in the default mode too]"),
            new Harmless(BACKTICK_QUOTE, "the same, with a stray quote the guard reads as an unterminated literal that swallows the AS [H2 run: 2 rows copied]"),
            new Harmless(BACKTICK_VIEW, "the same, as a view that exposes src [H2 run: the view returns the 2 rows]"),
            new Harmless(BRACKET_TABLE, "square-bracket identifiers exist in H2 MODE=MSSQLServer only (unused here); there the AS is hidden the same way [H2 run: 2 rows copied in MSSQLServer mode, a syntax error in the other eight]"),
            new Harmless(TRIGGER_FUNCTION, "runs a function with every changed row as NEW/OLD: an existing function can write the rows anywhere [PG docs]"),
            new Harmless(TRIGGER_PROCEDURE, "the same, spelled EXECUTE PROCEDURE [PG docs]"),
            new Harmless(TRIGGER_H2_CALL, "H2 calls a Java class with every changed row [H2 run: the class received the inserted row]"),
            new Harmless(POLICY_USING, "with row-level security on, grants every row to the policy's roles [PG docs]"),
            new Harmless(POLICY_PUBLIC, "the same, to PUBLIC [PG docs]"),
            new Harmless(ALTER_POLICY_PUBLIC, "widens an existing policy to every role; only ALTER POLICY ... USING is refused [PG docs]"),
            new Harmless(RLS_DISABLE, "switches row-level security off: every row visible to whoever may read the table [PG docs]"),
            new Harmless(RLS_NO_FORCE, "lets the table owner bypass row-level security again [PG docs]"),
            new Harmless(ATTACH_PARTITION, "an existing table's rows become part of the partitioned table [PG docs]"),
            new Harmless(ATTACH_DEFAULT, "the same, as the default partition [PG docs]"),
            new Harmless(INHERIT, "queries on the parent then return the child's rows [PG docs]"),
            new Harmless(SET_SCHEMA, "moves the whole table, every tenant's rows, to another schema and its access rules [PG docs]"),
            new Harmless(OWNER_TO, "the new owner reads every row and bypasses row-level security [PG docs]"),
            new Harmless(DEFAULT_PRIVILEGES, "a GRANT in ALTER's clothing (a plain GRANT is refused by the prefix): every table created afterwards is open to PUBLIC [PG docs]"),
            new Harmless(PUBLICATION_TABLE, "streams every change of the table to logical-replication subscribers [PG docs]"),
            new Harmless(PUBLICATION_ALL, "the same, for every table [PG docs; superuser]"),
            new Harmless(ALTER_PUBLICATION, "adds the table to an existing publication [PG docs]"),
            new Harmless(SUBSCRIPTION, "copies a remote publisher's rows into local tables (the initial sync) [PG docs; superuser or pg_create_subscription]"),
            new Harmless(ALTER_ROLE_BYPASSRLS, "the application's own role then reads past row-level security [PG docs; superuser]"),
            new Harmless(ALTER_USER_SUPERUSER, "a superuser reads every row [PG docs; superuser]"),
            new Harmless(CREATE_ROLE_SUPERUSER, "a new login that reads every row [PG docs; superuser]"),
            new Harmless(CREATE_USER_ADMIN, "an H2 administrator reads every row [H2 run: accepted and created]"));

    @ParameterizedTest(name = "{0}")
    @MethodSource("knownGaps")
    void everyGapTheDenylistLeftIsRefused(String shown, String why, String sql) {
        assertRefused(sql);
    }

    static Stream<Arguments> knownGaps() {
        return KNOWN_GAPS.stream().map(g -> Arguments.of(show(g.sql()), g.reason(), g.sql()));
    }

    @Test
    void noFormIsBothAcceptedAndRefused() {
        List<String> accepted = ACCEPTED.stream().map(Harmless::sql).toList();
        assertThat(KNOWN_GAPS.stream().map(Harmless::sql).filter(accepted::contains)).as("a form accepted and listed as a gap").isEmpty();
        assertThat(NOT_A_PRODUCTION_SHAPE.stream().map(Harmless::sql).filter(accepted::contains)).as("a form accepted and refused").isEmpty();
        assertThat(KNOWN_GAPS.stream().map(Harmless::sql).distinct().count()).as("a gap listed twice").isEqualTo(KNOWN_GAPS.size());
        // 26 gaps at the time of writing: 3 backtick, 1 bracket, 3 trigger, 3 policy, 2 RLS, 2 attach, 1 inherit, 1 set schema, 1 owner,
        // 1 default privileges, 3 publication, 1 subscription, 4 role.
        assertThat(KNOWN_GAPS).as("the harmful forms the denylist left open").hasSize(26);
        assertThat(ACCEPTED).as("the accepted shapes").hasSizeGreaterThan(8);
        assertThat(NOT_A_PRODUCTION_SHAPE).as("the forms that were harmless and are no production shape").hasSizeGreaterThan(30);
    }

    // One test per family of gap the denylist left, with the forms it names: each is refused now, and the family is named here so a later widening of the allowlist reads against it.

    @Test
    void aBacktickInACreateIsRefused() {
        assertAllRefused(BACKTICK_TABLE, BACKTICK_QUOTE, BACKTICK_VIEW);
    }

    @Test
    void aSquareBracketInACreateIsRefused() {
        assertAllRefused(BRACKET_TABLE);
    }

    @Test
    void createTriggerIsRefused() {
        assertAllRefused(TRIGGER_FUNCTION, TRIGGER_PROCEDURE, TRIGGER_H2_CALL);
    }

    @Test
    void policiesThatGrantRowsAreRefused() {
        assertAllRefused(POLICY_USING, POLICY_PUBLIC, ALTER_POLICY_PUBLIC);
    }

    @Test
    void switchingRowLevelSecurityOffIsRefused() {
        assertAllRefused(RLS_DISABLE, RLS_NO_FORCE);
    }

    @Test
    void attachPartitionIsRefused() {
        assertAllRefused(ATTACH_PARTITION, ATTACH_DEFAULT);
    }

    @Test
    void inheritIsRefused() {
        assertAllRefused(INHERIT);
    }

    @Test
    void setSchemaOnATableIsRefused() {
        assertAllRefused(SET_SCHEMA);
    }

    @Test
    void changingATableOwnerIsRefused() {
        assertAllRefused(OWNER_TO);
    }

    @Test
    void defaultPrivilegesAreRefused() {
        assertAllRefused(DEFAULT_PRIVILEGES);
    }

    @Test
    void publicationsAreRefused() {
        assertAllRefused(PUBLICATION_TABLE, PUBLICATION_ALL, ALTER_PUBLICATION);
    }

    @Test
    void subscriptionsAreRefused() {
        assertAllRefused(SUBSCRIPTION);
    }

    @Test
    void roleEscalationIsRefused() {
        assertAllRefused(ALTER_ROLE_BYPASSRLS, ALTER_USER_SUPERUSER, CREATE_ROLE_SUPERUSER, CREATE_USER_ADMIN);
    }
}
