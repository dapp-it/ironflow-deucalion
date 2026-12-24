// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The ONLY schema statements a {@code ddl()} door runs (replacing a denylist that each of three review rounds
 * had to widen). {@code ddl()} runs with NO tenant bound, so a statement that copies, moves or exposes rows, or reaches
 * outside the schema, must never get through, and a list of what is refused is a list somebody has not finished: a form
 * nobody thought of is accepted. This is the other way round. A statement is one of the shapes below, written from tokens
 * and nothing else, or it is refused:
 *
 * <pre>
 *   CREATE SCHEMA [IF NOT EXISTS] name
 *   CREATE TABLE [IF NOT EXISTS] name ( column definition | PRIMARY KEY (...) | UNIQUE (...) , ... )      nothing after ")"
 *   CREATE [UNIQUE] INDEX [IF NOT EXISTS] name ON table [USING btree|hash|gin|gist|brin] ( column [ASC|DESC], ... )
 *   ALTER TABLE name ADD [COLUMN] [IF NOT EXISTS] column definition
 *               | ADD CONSTRAINT name (PRIMARY KEY | UNIQUE) (...) | DROP CONSTRAINT [IF EXISTS] name
 *               | ALTER [COLUMN] name DROP DEFAULT | DROP NOT NULL | SET NOT NULL
 *   DROP INDEX [IF EXISTS] name
 *   COMMENT ON TABLE|COLUMN name IS 'literal'
 * </pre>
 *
 * <p>A column definition is a name, a type (a fixed list), and any of {@code NOT NULL}, {@code NULL}, {@code DEFAULT} a
 * literal (a string, an integer, TRUE, FALSE, NULL, CURRENT_TIMESTAMP, NOW()), {@code PRIMARY KEY}, {@code UNIQUE},
 * {@code GENERATED ALWAYS|BY DEFAULT AS IDENTITY}. That is every statement the production callers write (the stores that
 * make their own tables, and the tenant column's own); a test of Iron-Flow's build
 * judges every one of them against this class, so a caller's real schema is never refused and a new shape is a line added
 * here, in a diff someone reads.
 *
 * <p>What follows from reading tokens: a statement is {@code CREATE TABLE ... AS <query>} or carries a second statement,
 * a comment, a dollar quote, a backtick, a bracket, a quoted identifier, an expression, a {@code CHECK}, a {@code USING}, a
 * {@code REFERENCES} or any keyword that is not in the grammar, by NOT being in the grammar, whatever quoting or separator
 * hides it: there is no quoting style to enumerate, because no character outside the lexicon is accepted at all (letters,
 * digits, underscore, space, tab, line feed, {@code ( ) , .} and a single-quoted literal of printable ASCII without a
 * backslash).
 */
public final class SchemaStatementAllowlist {

    /** Longest statement judged: a table with hundreds of columns is not a schema statement a store writes. */
    static final int MAX_LENGTH = 20_000;
    private static final int MAX_NAME = 63;

    private static final Set<String> INDEX_METHODS = Set.of("BTREE", "HASH", "GIN", "GIST", "BRIN");
    private static final Pattern SELECT_WORD = Pattern.compile("\\bSELECT\\b", Pattern.CASE_INSENSITIVE);

    private SchemaStatementAllowlist() {}

    /** One lexical token: its kind, and its text (an identifier or keyword upper-cased aside; a literal without its quotes). */
    private record Token(Kind kind, String text, int at) {
        enum Kind { WORD, NUMBER, PUNCT, LITERAL }
    }

    /**
     * Refuses a statement that is not one of the allowlisted shapes.
     *
     * @throws IllegalArgumentException the statement, and the first thing in it that no shape allows
     */
    public static void require(String sql) {
        String reason;
        try {
            new Parser(lex(sql)).statement();
            return;
        } catch (Refused refused) {
            reason = refused.getMessage();
        }
        String shown = sql == null ? "null" : sql.length() > 200 ? sql.substring(0, 200) + "..." : sql;
        String head = sql == null ? "" : sql.stripLeading().toUpperCase(Locale.ROOT);
        if (head.isEmpty() || !(head.startsWith("CREATE ") || head.startsWith("ALTER ") || head.startsWith("DROP INDEX")
                || head.startsWith("COMMENT ON"))) {
            throw new IllegalArgumentException("ddl() runs schema statements only — a data statement must go through a tenant-scoped "
                    + "method so it carries its tenant predicate: " + shown);
        }
        if (SELECT_WORD.matcher(sql).find()) {
            throw new IllegalArgumentException("ddl() refuses a schema statement that reads data (SELECT): " + shown);
        }
        if (sql.stripTrailing().contains(";")) {
            throw new IllegalArgumentException("ddl() runs one statement, and a semicolon makes it more: " + shown);
        }
        throw new IllegalArgumentException("ddl() runs only the production schema shapes (SchemaStatementAllowlist), and this is "
                + "none of them: " + reason + ": " + shown);
    }

    /** A statement outside the shapes, with what stopped the reading. */
    private static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message, null, false, false);
        }
    }

    // ── the lexicon ──────────────────────────────────────────────────────────────

    private static List<Token> lex(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new Refused("blank statement");
        }
        if (sql.length() > MAX_LENGTH) {
            throw new Refused("longer than " + MAX_LENGTH + " characters");
        }
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n') {
                i++;
            } else if (isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (isLetter(sql.charAt(i)) || isDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                if (i - start > MAX_NAME) {
                    throw new Refused("a name longer than " + MAX_NAME + " characters at " + start);
                }
                tokens.add(new Token(Token.Kind.WORD, sql.substring(start, i), start));
            } else if (isDigit(c)) {
                int start = i;
                while (i < n && isDigit(sql.charAt(i))) {
                    i++;
                }
                if (i < n && (isLetter(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    throw new Refused("a word starting with a digit at " + start);
                }
                tokens.add(new Token(Token.Kind.NUMBER, sql.substring(start, i), start));
            } else if (c == '(' || c == ')' || c == ',' || c == '.') {
                tokens.add(new Token(Token.Kind.PUNCT, String.valueOf(c), i));
                i++;
            } else if (c == '\'') {
                int start = i;
                StringBuilder literal = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < n) {
                    char d = sql.charAt(i);
                    if (d == '\'') {
                        if (i + 1 < n && sql.charAt(i + 1) == '\'') {
                            literal.append('\'');
                            i += 2;
                            continue;
                        }
                        closed = true;
                        i++;
                        break;
                    }
                    if (d < 0x20 || d > 0x7e || d == '\\') {
                        throw new Refused("a character in a literal that no shape allows (a backslash, a control or a "
                                + "non-ASCII character) at " + i);
                    }
                    literal.append(d);
                    i++;
                }
                if (!closed) {
                    throw new Refused("a literal that never closes, from " + start);
                }
                tokens.add(new Token(Token.Kind.LITERAL, literal.toString(), start));
            } else {
                throw new Refused("the character U+" + String.format("%04X", (int) c) + " at " + i + " is in no shape (no "
                        + "comment, separator, quote, operator or expression is)");
            }
        }
        return tokens;
    }

    private static boolean isLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    // ── the shapes ───────────────────────────────────────────────────────────────

    private static final class Parser {
        private final List<Token> tokens;
        private int at;

        Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        void statement() {
            if (word("CREATE")) {
                if (word("SCHEMA")) {
                    ifNotExists();
                    name();
                } else if (word("TABLE")) {
                    createTable();
                } else {
                    boolean unique = word("UNIQUE");
                    expectWord("INDEX", unique ? "CREATE UNIQUE" : "CREATE");
                    createIndex();
                }
            } else if (word("ALTER")) {
                expectWord("TABLE", "ALTER");
                qualified(2);
                alterAction();
            } else if (word("DROP")) {
                expectWord("INDEX", "DROP");
                if (word("IF")) {
                    expectWord("EXISTS", "DROP INDEX IF");
                }
                qualified(2);
            } else if (word("COMMENT")) {
                expectWord("ON", "COMMENT");
                if (!word("TABLE") && !word("COLUMN")) {
                    throw refused("COMMENT ON is allowed for TABLE and COLUMN only");
                }
                qualified(3);
                expectWord("IS", "COMMENT ON ...");
                if (!is(Token.Kind.LITERAL)) {
                    throw refused("COMMENT ON ... IS takes a string literal");
                }
                at++;
            } else {
                throw refused("it is none of CREATE SCHEMA, CREATE TABLE, CREATE INDEX, ALTER TABLE, DROP INDEX, COMMENT ON");
            }
            if (at != tokens.size()) {
                throw refused("something follows the statement: '" + tokens.get(at).text() + "'");
            }
        }

        // CREATE TABLE [IF NOT EXISTS] name ( element, ... ) — and NOTHING after the parenthesis
        private void createTable() {
            ifNotExists();
            qualified(2);
            punct("(");
            do {
                tableElement();
            } while (punctIf(","));
            punct(")");
        }

        private void tableElement() {
            if (is("CONSTRAINT") || is("PRIMARY") || is("UNIQUE")) {
                tableConstraint();
            } else {
                columnDefinition();
            }
        }

        // [CONSTRAINT name] PRIMARY KEY (cols) | UNIQUE (cols)
        private void tableConstraint() {
            if (word("CONSTRAINT")) {
                name();
            }
            if (word("PRIMARY")) {
                expectWord("KEY", "PRIMARY");
            } else if (!word("UNIQUE")) {
                throw refused("a table constraint is PRIMARY KEY or UNIQUE");
            }
            punct("(");
            do {
                name();
            } while (punctIf(","));
            punct(")");
        }

        // name type constraint*
        private void columnDefinition() {
            name();
            type();
            while (true) {
                if (word("NOT")) {
                    expectWord("NULL", "NOT");
                } else if (word("NULL")) {
                    continue;
                } else if (word("DEFAULT")) {
                    defaultValue();
                } else if (word("PRIMARY")) {
                    expectWord("KEY", "PRIMARY");
                } else if (word("UNIQUE")) {
                    continue;
                } else if (word("GENERATED")) {
                    if (!word("ALWAYS")) {
                        expectWord("BY", "GENERATED");
                        expectWord("DEFAULT", "GENERATED BY");
                    }
                    expectWord("AS", "GENERATED ...");
                    expectWord("IDENTITY", "GENERATED ... AS");
                } else {
                    return;
                }
            }
        }

        private void type() {
            if (word("VARCHAR")) {
                punct("(");
                number();
                punct(")");
            } else if (word("NUMERIC")) {
                punct("(");
                number();
                if (punctIf(",")) {
                    number();
                }
                punct(")");
            } else if (word("TIMESTAMP")) {
                if (word("WITH") || word("WITHOUT")) {
                    expectWord("TIME", "TIMESTAMP WITH");
                    expectWord("ZONE", "TIMESTAMP WITH TIME");
                }
            } else if (word("DOUBLE")) {
                expectWord("PRECISION", "DOUBLE");
            } else if (!(word("TEXT") || word("INT") || word("INTEGER") || word("BIGINT") || word("SMALLINT")
                    || word("BOOLEAN") || word("DATE") || word("UUID") || word("JSONB") || word("BYTEA")
                    || word("TIMESTAMPTZ"))) {
                throw refused("a column type is one of VARCHAR(n), NUMERIC(p, s), TEXT, INT, INTEGER, BIGINT, SMALLINT, BOOLEAN, "
                        + "DATE, UUID, JSONB, BYTEA, TIMESTAMP [WITH|WITHOUT TIME ZONE], TIMESTAMPTZ, DOUBLE PRECISION");
            }
        }

        // a literal, never an expression: a string, an integer, TRUE, FALSE, NULL, CURRENT_TIMESTAMP, NOW()
        private void defaultValue() {
            if (is(Token.Kind.LITERAL) || is(Token.Kind.NUMBER)) {
                at++;
            } else if (word("TRUE") || word("FALSE") || word("NULL") || word("CURRENT_TIMESTAMP")) {
                return;
            } else if (word("NOW")) {
                punct("(");
                punct(")");
            } else {
                throw refused("a DEFAULT is a literal (a string, an integer, TRUE, FALSE, NULL, CURRENT_TIMESTAMP, NOW()), "
                        + "never an expression");
            }
        }

        // CREATE [UNIQUE] INDEX [IF NOT EXISTS] name ON table [USING method] ( column [ASC|DESC], ... )
        private void createIndex() {
            ifNotExists();
            name();
            expectWord("ON", "CREATE INDEX name");
            qualified(2);
            if (word("USING")) {
                Token method = peek();
                if (method == null || method.kind() != Token.Kind.WORD
                        || !INDEX_METHODS.contains(method.text().toUpperCase(Locale.ROOT))) {
                    throw refused("an index method is one of btree, hash, gin, gist, brin");
                }
                at++;
            }
            punct("(");
            do {
                name();
                if (!word("ASC")) {
                    word("DESC");
                }
            } while (punctIf(","));
            punct(")");
        }

        private void alterAction() {
            if (word("ADD")) {
                if (word("CONSTRAINT")) {
                    name();
                    if (word("PRIMARY")) {
                        expectWord("KEY", "PRIMARY");
                    } else if (!word("UNIQUE")) {
                        throw refused("ADD CONSTRAINT is PRIMARY KEY or UNIQUE");
                    }
                    punct("(");
                    do {
                        name();
                    } while (punctIf(","));
                    punct(")");
                } else {
                    word("COLUMN");
                    ifNotExists();
                    columnDefinition();
                }
            } else if (word("DROP")) {
                expectWord("CONSTRAINT", "ALTER TABLE ... DROP");
                if (word("IF")) {
                    expectWord("EXISTS", "DROP CONSTRAINT IF");
                }
                name();
            } else if (word("ALTER")) {
                word("COLUMN");
                name();
                if (word("DROP")) {
                    if (!word("DEFAULT")) {
                        expectWord("NOT", "ALTER COLUMN ... DROP");
                        expectWord("NULL", "DROP NOT");
                    }
                } else if (word("SET")) {
                    expectWord("NOT", "ALTER COLUMN ... SET");
                    expectWord("NULL", "SET NOT");
                } else {
                    throw refused("ALTER COLUMN is DROP DEFAULT, DROP NOT NULL or SET NOT NULL");
                }
            } else {
                throw refused("ALTER TABLE is ADD COLUMN, ADD CONSTRAINT, DROP CONSTRAINT or ALTER COLUMN (DROP DEFAULT, DROP NOT "
                        + "NULL, SET NOT NULL)");
            }
        }

        // ── token helpers ───────────────────────────────────────────

        private Token peek() {
            return at < tokens.size() ? tokens.get(at) : null;
        }

        private boolean is(Token.Kind kind) {
            Token t = peek();
            return t != null && t.kind() == kind;
        }

        private boolean is(String keyword) {
            Token t = peek();
            return t != null && t.kind() == Token.Kind.WORD && t.text().equalsIgnoreCase(keyword);
        }

        private boolean word(String keyword) {
            if (is(keyword)) {
                at++;
                return true;
            }
            return false;
        }

        private void expectWord(String keyword, String after) {
            if (!word(keyword)) {
                throw refused(keyword + " must follow " + after);
            }
        }

        private void ifNotExists() {
            if (word("IF")) {
                expectWord("NOT", "IF");
                expectWord("EXISTS", "IF NOT");
            }
        }

        private void name() {
            if (!is(Token.Kind.WORD)) {
                throw refused("a name is expected");
            }
            at++;
        }

        /** A name of up to {@code parts} dot-separated parts: {@code table}, {@code schema.table}. */
        private void qualified(int parts) {
            name();
            int seen = 1;
            while (punctIf(".")) {
                if (++seen > parts) {
                    throw refused("a name of at most " + parts + " parts");
                }
                name();
            }
        }

        private void number() {
            if (!is(Token.Kind.NUMBER)) {
                throw refused("a number is expected");
            }
            at++;
        }

        private void punct(String symbol) {
            if (!punctIf(symbol)) {
                throw refused("'" + symbol + "' is expected");
            }
        }

        private boolean punctIf(String symbol) {
            Token t = peek();
            if (t != null && t.kind() == Token.Kind.PUNCT && t.text().equals(symbol)) {
                at++;
                return true;
            }
            return false;
        }

        private Refused refused(String reason) {
            Token t = peek();
            return new Refused(reason + (t == null ? " (at the end of the statement)" : " (at '" + t.text() + "', character "
                    + t.at() + ")"));
        }
    }
}
