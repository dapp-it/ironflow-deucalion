// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads a text of PostgreSQL and answers one question: does the tenant's condition hold for every row the text reads or writes? It
 * changes nothing. {@link TenantScopedSql} asks it for every statement it lets through, and what this cannot read it refuses.
 *
 * <p>The tenant's condition is {@code {tenant}}, {@code tenant_id = {tenantId}} or {@code tenant_id = :__tenant}, with or without a table's
 * name before it. The text holds its rows to one tenant when
 * <ul>
 *   <li>every query, {@code UPDATE} and {@code DELETE} has the condition in its own {@code WHERE}, as one of the parts that {@code AND}
 *       joins: not beside an {@code OR}, not behind a {@code NOT}, not inside a larger expression. The same goes for each half of a
 *       {@code UNION}, each statement of several, each query under {@code WITH} and each query in a {@code FROM};</li>
 *   <li>or it reads no table itself: only queries that do have it, functions, {@code dual}, or nothing;</li>
 *   <li>an {@code INSERT} names {@code tenant_id} among its columns and gives {@code {tenantId}} for it in every row; one that updates on a
 *       conflict finds the row by its tenant, and no {@code UPDATE} gives a row to another tenant.</li>
 * </ul>
 *
 * <p>Not judged, and the author's to get right: a sub-select inside an expression of a query that has the condition (its rows are never
 * answered, only what it makes of them), and which table of a join the condition names.
 */
final class TenantStatement {

    /** The kinds of thing a text holds. Spaces and comments are none; {@code GROUP} is a pair of brackets, {@code CASE} a CASE ... END. */
    private enum Kind { WORD, NAME, LITERAL, NUMBER, SYMBOL, PARAMETER, PLACEHOLDER, PREDICATE, VALUE, GROUP, CASE }

    /** One thing of the text: a word in upper case, a name as PostgreSQL folds it, a symbol as it stands; {@code from} and {@code to} in the text. */
    private record Node(Kind kind, String text, int from, int to, List<Node> inside) {

        boolean is(String word) {
            return kind == Kind.WORD && text.equals(word);
        }

        boolean symbol(String symbol) {
            return kind == Kind.SYMBOL && text.equals(symbol);
        }

        boolean round() {
            return kind == Kind.GROUP && text.equals("(");
        }

        boolean named() {
            return kind == Kind.WORD || kind == Kind.NAME;
        }

        /** A name as the database compares it: a word that is not quoted is in lower case. */
        String name() {
            return kind == Kind.WORD ? fold(text, 'A', 'a') : text;
        }

        boolean tenantColumn() {
            return named() && name().equals(TenantScopedSql.TENANT_COLUMN);
        }

        /** The tenant itself, as a marker or as the parameter that carries it. */
        boolean tenant() {
            return kind == Kind.VALUE || kind == Kind.PARAMETER && text.equals(TenantScopedSql.TENANT_BIND);
        }
    }

    /** Why a text is refused; {@link TenantScopedSql} says it with the text. */
    static final class Refused extends RuntimeException {
        private Refused(String reason) {
            super(reason, null, false, false);
        }
    }

    private static final int DEEPEST = 100;

    private static final List<String> SELECT_CLAUSES = List.of("SELECT", "FROM", "WHERE", "GROUP", "HAVING", "WINDOW", "ORDER", "LIMIT");
    private static final List<String> UPDATE_CLAUSES = List.of("UPDATE", "SET", "FROM", "WHERE", "RETURNING");
    private static final List<String> DELETE_CLAUSES = List.of("DELETE", "FROM", "USING", "WHERE", "RETURNING");
    /** What ends a SELECT, in any order and more than once: one clause, {@code LIMIT}. */
    private static final Set<String> ENDS = Set.of("LIMIT", "OFFSET", "FETCH", "FOR");
    private static final Set<String> SET_OPERATORS = Set.of("UNION", "INTERSECT", "EXCEPT");
    private static final Set<String> QUERIES = Set.of("SELECT", "WITH", "VALUES", "TABLE", "INSERT", "UPDATE", "DELETE", "MERGE");
    private static final Set<String> JOINS = Set.of("JOIN", "LEFT", "RIGHT", "FULL", "INNER", "CROSS", "NATURAL");
    /** A word no CASE holds at its own level: with one, its CASE or its END was a name and not a keyword. */
    private static final Set<String> NEVER_IN_A_CASE = Set.of("SELECT", "WHERE", "GROUP", "HAVING", "WINDOW", "ORDER", "LIMIT", "OFFSET",
            "FETCH", "FOR", "UNION", "INTERSECT", "EXCEPT", "SET", "VALUES", "RETURNING", "JOIN", "ON", "USING", "INTO");

    private final String sql;
    private final List<Node> flat = new ArrayList<>();
    private final List<Node> tree;
    /** The tenant's conditions that stand where they hold; any other one is refused. */
    private final Set<Node> holding = Collections.newSetFromMap(new IdentityHashMap<>());

    /** @throws Refused for a text this cannot read */
    TenantStatement(String sql) {
        this.sql = sql;
        lex();
        this.tree = tree();
    }

    /** What {@link TenantScopedSql} puts in the place of each marker, and what it does at each positional placeholder. */
    interface Expansion {
        String predicate();

        String value();

        void placeholder();
    }

    /** The text with each marker replaced by what {@code expansion} answers, each {@code ?} reported in order, everything else as it stands. */
    String expanded(Expansion expansion) {
        StringBuilder out = new StringBuilder(sql.length() + 24);
        int copied = 0;
        for (Node node : flat) {
            if (node.kind() == Kind.PLACEHOLDER) {
                expansion.placeholder();
            } else if (node.kind() == Kind.PREDICATE || node.kind() == Kind.VALUE) {
                out.append(sql, copied, node.from()).append(node.kind() == Kind.PREDICATE ? expansion.predicate() : expansion.value());
                copied = node.to();
            }
        }
        return out.append(sql, copied, sql.length()).toString();
    }

    boolean hasMarker() {
        return flat.stream().anyMatch(node -> node.kind() == Kind.PREDICATE || node.kind() == Kind.VALUE);
    }

    /** @throws Refused unless the tenant's condition holds for every row, by what is in its way */
    void requireOneTenant() {
        boolean any = false;
        for (List<Node> statement : split(tree, ";")) {
            if (!statement.isEmpty()) {
                any = true;
                statement(statement, Set.of(), true, -1);
            }
        }
        if (!any) {
            throw new Refused("the text holds no statement");
        }
    }

    // ── what the text holds ──────────────────────────────────────────────────────────────────────────

    private void lex() {
        int at = 0;
        boolean escapes = false;    // the token before is a literal with backslash escapes
        while (at < sql.length()) {
            char c = sql.charAt(at);
            int from = at;
            boolean escaped = escapes;
            if (c == ' ' || c >= '\t' && c <= '\r') {
                at++;
                continue;
            }
            if (sql.startsWith("--", at)) {
                while (at < sql.length() && sql.charAt(at) != '\n' && sql.charAt(at) != '\r') {
                    at++;
                }
                continue;
            }
            if (sql.startsWith("/*", at)) {
                at = afterComment(at);
                continue;
            }
            escapes = false;
            if (c == '\'') {
                if (escaped) {
                    throw new Refused("a literal with escapes goes on in a second one, at character " + (at + 1));
                }
                at = afterQuoted(at, false);
                add(Kind.LITERAL, "", from, at);
            } else if (c == '"') {
                at = afterQuoted(at, false);
                add(Kind.NAME, sql.substring(from + 1, at - 1).replace("\"\"", "\""), from, at);
            } else if (nameStart(c)) {
                at = afterName(at);
                String word = fold(sql.substring(from, at), 'a', 'A');
                if (word.equals("E") && sql.startsWith("'", at)) {
                    at = afterQuoted(at, true);
                    escapes = true;
                    add(Kind.LITERAL, "", from, at);
                } else if (word.equals("U") && (sql.startsWith("&\"", at) || sql.startsWith("&'", at))) {
                    throw new Refused("a name or a literal written U& with escaped characters is not read, at character " + (from + 1));
                } else {
                    Node before = flat.isEmpty() ? null : flat.getLast();
                    boolean name = before != null && (before.symbol(".") || before.is("AS"));    // whatever else the word may mean
                    add(name ? Kind.NAME : Kind.WORD, name ? fold(word, 'A', 'a') : word, from, at);
                }
            } else if (digit(c)) {
                at = afterNumber(at);
                add(Kind.NUMBER, sql.substring(from, at), from, at);
            } else if (c == '$') {
                at = afterDollar(at);
                add(sql.charAt(at - 1) == '$' ? Kind.LITERAL : Kind.SYMBOL, "$", from, at);
            } else if (sql.startsWith(TenantScopedSql.TENANT_VALUE_MARKER, at)) {
                at += TenantScopedSql.TENANT_VALUE_MARKER.length();
                add(Kind.VALUE, "", from, at);
            } else if (sql.startsWith(TenantScopedSql.TENANT_MARKER, at)) {
                at += TenantScopedSql.TENANT_MARKER.length();
                add(Kind.PREDICATE, "", from, at);
            } else if (c == '?') {
                at++;
                add(Kind.PLACEHOLDER, "?", from, at);
            } else if (sql.startsWith("::", at)) {
                at += 2;
                add(Kind.SYMBOL, "::", from, at);
            } else if (c == ':' && at + 1 < sql.length() && nameStart(sql.charAt(at + 1))) {
                at = afterName(at + 1);
                add(Kind.PARAMETER, sql.substring(from + 1, at), from, at);
            } else if (c > ' ' && c < 0x7f && c != '{' && c != '}' && c != '\\' && c != '`'
                    && !(c == '.' && !flat.isEmpty() && flat.getLast().kind() == Kind.NUMBER)) {
                at++;
                add(Kind.SYMBOL, String.valueOf(c), from, at);
            } else {
                throw new Refused("the character U+" + String.format("%04X", (int) c) + " at character " + (at + 1) + " is not read");
            }
        }
    }

    private void add(Kind kind, String text, int from, int to) {
        flat.add(new Node(kind, text, from, to, List.of()));
    }

    /** A comment of PostgreSQL holds others. */
    private int afterComment(int from) {
        int depth = 0;
        int at = from;
        while (at < sql.length()) {
            if (sql.startsWith("/*", at)) {
                depth++;
                at += 2;
            } else if (sql.startsWith("*/", at)) {
                depth--;
                at += 2;
                if (depth == 0) {
                    return at;
                }
            } else {
                at++;
            }
        }
        throw new Refused("a comment is not closed, from character " + (from + 1));
    }

    /** Behind the closing quote of what opens at {@code from}: a doubled quote is one of the text's, with {@code escapes} a backslash takes the next. */
    private int afterQuoted(int from, boolean escapes) {
        char quote = sql.charAt(from);
        int at = from + 1;
        while (at < sql.length()) {
            char c = sql.charAt(at);
            if (escapes && c == '\\') {
                at += 2;
            } else if (c != quote) {
                at++;
            } else if (at + 1 < sql.length() && sql.charAt(at + 1) == quote) {
                at += 2;
            } else {
                return at + 1;
            }
        }
        throw new Refused("a quote is not closed, from character " + (from + 1));
    }

    /** Behind {@code $1}, or behind the text that {@code $$} or {@code $tag$} opens. */
    private int afterDollar(int from) {
        int at = from + 1;
        while (at < sql.length() && digit(sql.charAt(at))) {
            at++;
        }
        if (at > from + 1) {
            return at;
        }
        if (at < sql.length() && nameStart(sql.charAt(at))) {
            while (at < sql.length() && (nameStart(sql.charAt(at)) || digit(sql.charAt(at)))) {
                at++;
            }
        }
        if (at < sql.length() && sql.charAt(at) == '$') {
            String tag = sql.substring(from, at + 1);
            int close = sql.indexOf(tag, at + 1);
            if (close > 0) {
                return close + tag.length();
            }
        }
        throw new Refused("a dollar quote is not closed, from character " + (from + 1));
    }

    /** Behind a number as PostgreSQL 16 writes one: {@code 1_000.25}, {@code 1.}, {@code 1e-3}, {@code 0x1F}, {@code 0o17}, {@code 0b101}. */
    private int afterNumber(int from) {
        int radix = sql.startsWith("0x", from) || sql.startsWith("0X", from) ? 16
                : sql.startsWith("0o", from) || sql.startsWith("0O", from) ? 8
                : sql.startsWith("0b", from) || sql.startsWith("0B", from) ? 2 : 10;
        int at = afterDigits(radix == 10 ? from : from + 2, radix);
        if (radix == 10) {
            if (at < sql.length() && sql.charAt(at) == '.') {
                at = digitAt(at + 1, 10) ? afterDigits(at + 1, 10) : at + 1;
            }
            if (at < sql.length() && (sql.charAt(at) == 'e' || sql.charAt(at) == 'E')) {
                at += at + 1 < sql.length() && (sql.charAt(at + 1) == '-' || sql.charAt(at + 1) == '+') ? 2 : 1;
                at = digitAt(at, 10) ? afterDigits(at, 10) : at;
            }
        }
        char last = sql.charAt(at - 1);
        char next = at < sql.length() ? sql.charAt(at) : ' ';
        if (!digitAt(at - 1, radix) && last != '.' || nameStart(next) || digit(next) || next == '.') {
            throw new Refused("a number that is none, from character " + (from + 1));
        }
        return at;
    }

    /** Behind the digits at {@code from}; one {@code _} may stand before each but the first, and before that one behind a 0x, 0o or 0b. */
    private int afterDigits(int from, int radix) {
        int at = from;
        while (digitAt(at, radix) || at < sql.length() && sql.charAt(at) == '_' && digitAt(at + 1, radix)) {
            at++;
        }
        return at;
    }

    private boolean digitAt(int at, int radix) {
        return at < sql.length() && sql.charAt(at) < 0x7f && Character.digit(sql.charAt(at), radix) >= 0;
    }

    private int afterName(int from) {
        int at = from;
        while (at < sql.length() && (nameStart(sql.charAt(at)) || digit(sql.charAt(at)) || sql.charAt(at) == '$')) {
            at++;
        }
        return at;
    }

    /** A letter of a name; one outside ASCII is one too, a space or a control character there is not. */
    private static boolean nameStart(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_'
                || c > 0x7f && !Character.isWhitespace(c) && !Character.isSpaceChar(c) && !Character.isISOControl(c)
                && Character.getType(c) != Character.FORMAT;
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    /** {@code text} with the ASCII letters of one case in the other, as PostgreSQL folds a name: no other letter becomes one. */
    private static String fold(String text, char first, char target) {
        StringBuilder out = new StringBuilder(text);
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (c >= first && c < first + 26) {
                out.setCharAt(i, (char) (c - first + target));
            }
        }
        return out.toString();
    }

    // ── what belongs together ────────────────────────────────────────────────────────────────────────

    private List<Node> tree() {
        List<Node> root = new ArrayList<>();
        List<Node> open = new ArrayList<>();
        List<Node> level = root;
        for (Node node : flat) {
            boolean opens = node.symbol("(") || node.symbol("[") || node.is("CASE");
            if (opens) {
                if (open.size() == DEEPEST) {
                    throw new Refused("brackets more than " + DEEPEST + " deep");
                }
                Node group = new Node(node.is("CASE") ? Kind.CASE : Kind.GROUP, node.text(), node.from(), node.to(), new ArrayList<>());
                level.add(group);
                open.add(group);
                level = group.inside();
            } else if (node.symbol(")") || node.symbol("]") || node.is("END")) {
                String opened = node.symbol(")") ? "(" : node.symbol("]") ? "[" : "CASE";
                if (open.isEmpty() || !open.getLast().text().equals(opened)) {
                    throw new Refused("a " + node.text() + " closes nothing, at character " + node.to());
                }
                Node closed = open.removeLast();
                if (closed.kind() == Kind.CASE) {
                    requireACase(closed);
                }
                level = open.isEmpty() ? root : open.getLast().inside();
            } else {
                level.add(node);
            }
        }
        if (!open.isEmpty()) {
            throw new Refused("a " + open.getLast().text() + " is not closed, from character " + (open.getLast().from() + 1));
        }
        return root;
    }

    private static void requireACase(Node node) {
        List<Node> inside = node.inside();
        boolean when = inside.stream().anyMatch(each -> each.is("WHEN"));
        for (int i = 0; i < inside.size(); i++) {
            Node each = inside.get(i);
            if (each.symbol(",") || each.symbol(";") || each.is("FROM") && !insideAnExpression(inside, i)
                    || each.kind() == Kind.WORD && NEVER_IN_A_CASE.contains(each.text()) && !insideAnExpression(inside, i)) {
                when = false;
            }
        }
        if (!when) {
            throw new Refused("a CASE that is none, from character " + (node.from() + 1));
        }
    }

    private static List<List<Node>> split(List<Node> nodes, String symbol) {
        List<List<Node>> parts = new ArrayList<>();
        parts.add(new ArrayList<>());
        for (Node node : nodes) {
            if (node.symbol(symbol)) {
                parts.add(new ArrayList<>());
            } else {
                parts.getLast().add(node);
            }
        }
        return parts;
    }

    /** {@code nodes} by the clause each stands in. Every clause once and in the order of {@code clauses}; what stands before the first is refused. */
    private static Map<String, List<Node>> clauses(List<Node> nodes, List<String> clauses) {
        Map<String, List<Node>> found = new LinkedHashMap<>();
        int last = -1;
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            String word = node.kind() != Kind.WORD ? "" : clauses == SELECT_CLAUSES && ENDS.contains(node.text()) ? "LIMIT" : node.text();
            int clause = clauses.indexOf(word);
            if (insideAnExpression(nodes, i)) {
                clause = -1;
            }
            if (clause < 0) {
                if (last < 0 || node.is("INTO") || node.symbol(";")) {
                    throw new Refused("'" + shown(node) + "' at character " + (node.from() + 1) + " is not read there");
                }
                found.get(clauses.get(last)).add(node);
            } else if (clause < last || clause == last && !word.equals("LIMIT")) {
                throw new Refused("a second " + word + " in one query, or one out of its place, at character " + (node.from() + 1));
            } else {
                last = clause;
                found.computeIfAbsent(word, any -> new ArrayList<>());
            }
        }
        return found;
    }

    /** Whether the word at {@code i} opens no clause: the FROM of {@code IS [NOT] DISTINCT FROM}, the GROUP of {@code WITHIN GROUP (...)}. */
    private static boolean insideAnExpression(List<Node> nodes, int i) {
        return nodes.get(i).is("FROM") && i > 1 && nodes.get(i - 1).is("DISTINCT") && (nodes.get(i - 2).is("IS") || nodes.get(i - 2).is("NOT"))
                || nodes.get(i).is("GROUP") && i > 0 && nodes.get(i - 1).is("WITHIN") && i + 1 < nodes.size() && nodes.get(i + 1).round();
    }

    // ── what each part of it reads ───────────────────────────────────────────────────────────────────

    /**
     * One statement or query, with the queries it names first.
     *
     * @param names  the queries under WITH that may be read here; each has been judged
     * @param demand whether its rows must be one tenant's; false for a sub-select in an expression of a query that has the condition
     * @param stamp  for the rows of an INSERT, the place of {@code tenant_id} among its columns, else -1
     */
    private void statement(List<Node> nodes, Set<String> names, boolean demand, int stamp) {
        Set<String> known = names;
        List<Node> body = nodes;
        if (nodes.getFirst().is("WITH")) {
            known = new HashSet<>(names);
            body = nodes.subList(with(nodes, known, demand), nodes.size());
        }
        Node first = body.isEmpty() ? nodes.getFirst() : body.getFirst();
        switch (first.kind() == Kind.WORD ? first.text() : first.round() ? "(" : "") {
            case "SELECT", "VALUES", "(" -> halves(body, known, demand, stamp);
            case "INSERT" -> insert(body, known);
            case "UPDATE" -> update(clauses(body, UPDATE_CLAUSES), known);
            case "DELETE" -> delete(clauses(body, DELETE_CLAUSES), known);
            default -> throw new Refused("a statement that begins with '" + shown(first) + "' is not read (SELECT, INSERT, UPDATE and DELETE are)");
        }
    }

    /** Judges the queries of a WITH and adds their names to {@code known}; answers where the statement itself begins. */
    private int with(List<Node> nodes, Set<String> known, boolean demand) {
        int at = 1;
        boolean recursive = at < nodes.size() && nodes.get(at).is("RECURSIVE");
        at += recursive ? 1 : 0;
        List<List<Node>> bodies = new ArrayList<>();
        List<String> added = new ArrayList<>();
        while (true) {
            int start = at;
            boolean named = at < nodes.size() && nodes.get(at).named();
            at++;
            at += at < nodes.size() && nodes.get(at).round() ? 1 : 0;
            named &= at < nodes.size() && nodes.get(at).is("AS");
            at++;
            while (at < nodes.size() && nodes.get(at).named() && Set.of("not", "materialized").contains(nodes.get(at).name())) {
                at++;
            }
            if (!named || at >= nodes.size() || !isQuery(nodes.get(at))) {
                throw new Refused("a WITH that is not read, at character " + (nodes.get(Math.min(start, nodes.size() - 1)).from() + 1));
            }
            added.add(nodes.get(start).name());
            bodies.add(nodes.get(at).inside());
            at++;
            if (at >= nodes.size() || !nodes.get(at).symbol(",")) {
                break;
            }
            at++;
        }
        if (recursive) {
            known.addAll(added);
        }
        for (int i = 0; i < bodies.size(); i++) {
            Set<String> before = new HashSet<>(known);
            statement(bodies.get(i), before, demand, -1);
            known.add(added.get(i));
        }
        return at;
    }

    /** Each half of a UNION, an INTERSECT or an EXCEPT; most queries have one. */
    private void halves(List<Node> nodes, Set<String> names, boolean demand, int stamp) {
        List<Node> half = new ArrayList<>();
        for (int i = 0; i <= nodes.size(); i++) {
            if (i < nodes.size() && !(nodes.get(i).kind() == Kind.WORD && SET_OPERATORS.contains(nodes.get(i).text()))) {
                half.add(nodes.get(i));
                continue;
            }
            if (half.isEmpty()) {
                throw new Refused("half of a UNION, an INTERSECT or an EXCEPT is missing");
            }
            half(half, names, demand, stamp);
            half = new ArrayList<>();
            i += i + 1 < nodes.size() && (nodes.get(i + 1).is("ALL") || nodes.get(i + 1).is("DISTINCT")) ? 1 : 0;
        }
    }

    private void half(List<Node> nodes, Set<String> names, boolean demand, int stamp) {
        Node first = nodes.getFirst();
        if (first.round() && isQuery(first)) {
            Node next = nodes.size() == 1 ? null : nodes.get(1);
            if (next != null && !next.is("ORDER") && !(next.kind() == Kind.WORD && ENDS.contains(next.text()))) {
                throw new Refused("'" + shown(next) + "' behind a query in brackets is not read, at character " + (next.from() + 1));
            }
            statement(first.inside(), names, demand, stamp);
            expressions(nodes.subList(1, nodes.size()), names, demand);
        } else if (first.is("VALUES")) {
            for (List<Node> row : split(nodes.subList(1, nodes.size()), ",")) {
                if (row.size() != 1 || !row.getFirst().round()) {
                    throw new Refused("a row of VALUES that is not read, at character " + (first.from() + 1));
                }
                if (stamp >= 0) {
                    requireStamp(split(row.getFirst().inside(), ","), stamp, false);
                }
            }
            expressions(nodes, names, demand);
        } else if (first.is("SELECT")) {
            Map<String, List<Node>> clauses = clauses(nodes, SELECT_CLAUSES);
            if (stamp >= 0) {
                requireStamp(split(clauses.get("SELECT"), ","), stamp, true);
            }
            boolean own = rows(clauses, names, demand);
            sources("FROM", clauses, names, demand, own);
        } else {
            throw new Refused("a query that begins with '" + shown(first) + "' is not read");
        }
    }

    /** The conditions and the expressions of a query's clauses; whether its WHERE holds its rows to one tenant. */
    private boolean rows(Map<String, List<Node>> clauses, Set<String> names, boolean demand) {
        boolean own = clauses.containsKey("WHERE") && condition(clauses.get("WHERE"));
        if (clauses.containsKey("HAVING")) {
            condition(clauses.get("HAVING"));
        }
        clauses.forEach((clause, nodes) -> {
            if (!clause.equals("FROM") && !clause.equals("USING")) {
                expressions(nodes, names, demand && !own);
            }
        });
        return own;
    }

    /** An INSERT stamps every row, and one that updates on a conflict finds the row by its tenant. */
    private void insert(List<Node> nodes, Set<String> names) {
        int columns = 0;
        while (columns < nodes.size() && !nodes.get(columns).round() && !(columns > 1 && QUERIES.contains(nodes.get(columns).text()))) {
            columns++;
        }
        if (columns < 3 || columns == nodes.size() || !nodes.get(1).is("INTO") || !nodes.get(columns).round() || isQuery(nodes.get(columns))) {
            throw new Refused("an INSERT names its columns, " + TenantScopedSql.TENANT_COLUMN + " among them");
        }
        List<List<Node>> named = split(nodes.get(columns).inside(), ",");
        int stamp = -1;
        for (int i = 0; i < named.size(); i++) {
            if (named.get(i).size() == 1 && named.get(i).getFirst().tenantColumn()) {
                stamp = i;
            }
        }
        if (stamp < 0) {
            throw new Refused("an INSERT whose columns leave " + TenantScopedSql.TENANT_COLUMN + " out");
        }
        int from = columns + 1;
        from += from < nodes.size() && nodes.get(from).is("OVERRIDING") ? 3 : 0;
        int conflict = nodes.size();
        int end = nodes.size();
        for (int i = nodes.size() - 1; i >= from; i--) {
            if (nodes.get(i).is("RETURNING")) {
                end = i;
                conflict = i;
            } else if (nodes.get(i).is("ON") && i + 1 < nodes.size() && nodes.get(i + 1).is("CONFLICT")) {
                conflict = i;
            }
        }
        if (from >= conflict) {
            throw new Refused("an INSERT without rows");
        }
        statement(nodes.subList(from, conflict), names, true, stamp);
        if (conflict < end) {
            onConflict(nodes.subList(conflict, end), names);
        }
        expressions(nodes.subList(end, nodes.size()), names, true);
    }

    /** {@code ON CONFLICT [(columns) [WHERE ...] | ON CONSTRAINT name] DO NOTHING | DO UPDATE SET ... [WHERE ...]}, and nothing else. */
    private void onConflict(List<Node> nodes, Set<String> names) {
        int action = 2;
        while (action < nodes.size() && !nodes.get(action).is("DO")) {
            action++;
        }
        List<Node> target = nodes.subList(2, action);
        List<Node> then = nodes.subList(Math.min(action + 1, nodes.size()), nodes.size());
        boolean nothing = then.size() == 1 && then.getFirst().is("NOTHING");
        Map<String, List<Node>> clauses = nothing ? Map.of() : clauses(then, UPDATE_CLAUSES);
        // a second ON CONFLICT behind this one: this was a JOIN's condition on a column of that name, with more of the query behind it
        if (!nothing && clauses.isEmpty() || clauses.containsKey("FROM") || target.stream().skip(2).anyMatch(node -> node.is("ON"))) {
            throw new Refused("an ON CONFLICT that is not read");
        }
        expressions(target, names, true);
        if (nothing) {
            return;
        }
        stamps(clauses.getOrDefault("SET", List.of()));
        boolean own = rows(clauses, names, false);
        boolean byTenant = !target.isEmpty() && split(target.getFirst().inside(), ",").stream()
                .anyMatch(column -> column.size() == 1 && column.getFirst().tenantColumn());
        if (!own && !byTenant) {
            throw new Refused("an ON CONFLICT DO UPDATE that does not find the row by its " + TenantScopedSql.TENANT_COLUMN
                    + " updates another tenant's");
        }
    }

    private void update(Map<String, List<Node>> clauses, Set<String> names) {
        stamps(clauses.getOrDefault("SET", List.of()));
        boolean own = rows(clauses, names, true);
        requireOwn(own, clauses, "an UPDATE");
        sources("FROM", clauses, names, true, true);
    }

    private void delete(Map<String, List<Node>> clauses, Set<String> names) {
        boolean own = rows(clauses, names, true);
        requireOwn(own, clauses, "a DELETE");
        sources("FROM", clauses, names, true, true);
        sources("USING", clauses, names, true, true);
    }

    private static void requireOwn(boolean own, Map<String, List<Node>> clauses, String what) {
        if (!own) {
            throw new Refused(what + (clauses.containsKey("WHERE") ? " whose WHERE has no condition on the tenant" : " without a WHERE of its own"));
        }
    }

    /** {@code SET tenant_id = {tenantId}} gives a value and is no condition; any other value gives the row to another tenant. */
    private void stamps(List<Node> assignments) {
        for (List<Node> each : split(assignments, ",")) {
            if (each.size() == 3 && each.getFirst().tenantColumn() && each.get(1).symbol("=") && each.get(2).tenant()) {
                holding.add(each.get(2));
            } else if (!each.isEmpty() && (each.getFirst().tenantColumn() || each.getFirst().inside().stream().anyMatch(Node::tenantColumn))) {
                throw new Refused("an UPDATE that sets " + TenantScopedSql.TENANT_COLUMN + " to anything but "
                        + TenantScopedSql.TENANT_VALUE_MARKER);
            }
        }
    }

    /** The row or the select list {@code items} gives the tenant for {@code tenant_id}, at {@code stamp}. */
    private static void requireStamp(List<List<Node>> items, int stamp, boolean labels) {
        boolean sure = stamp < items.size();
        for (int i = 0; sure && i < stamp; i++) {
            sure = items.get(i).isEmpty() || !items.get(i).getLast().symbol("*") || items.get(i).size() > 1 && !items.get(i).get(items.get(i).size() - 2).symbol(".");
        }
        List<Node> item = sure ? new ArrayList<>(items.get(stamp)) : new ArrayList<>();
        if (labels && stamp == 0 && !item.isEmpty() && (item.getFirst().is("ALL") || item.getFirst().is("DISTINCT"))) {
            item.removeFirst();
        }
        boolean label = labels && item.size() > 1 && item.getLast().named() && item.size() == (item.get(1).is("AS") ? 3 : 2);
        if (item.isEmpty() || !item.getFirst().tenant() || item.size() > 1 && !label) {
            throw new Refused("an INSERT with a row that does not give " + TenantScopedSql.TENANT_VALUE_MARKER + " for its "
                    + TenantScopedSql.TENANT_COLUMN);
        }
    }

    private void sources(String clause, Map<String, List<Node>> clauses, Set<String> names, boolean demand, boolean own) {
        if (clauses.containsKey(clause)) {
            sources(clauses.get(clause), names, demand, own);
        }
    }

    /**
     * What a FROM reads. A query in it is judged on its own; a table needs the condition of the query it stands in.
     *
     * @param own whether that query has it
     */
    private void sources(List<Node> nodes, Set<String> names, boolean demand, boolean own) {
        boolean source = true;
        for (int at = 0; at < nodes.size(); at++) {
            Node node = nodes.get(at);
            if (!source) {
                if (node.symbol(",") || node.is("JOIN")) {
                    source = true;
                } else if (node.is("ON")) {
                    int end = at + 1;
                    while (end < nodes.size() && !nodes.get(end).symbol(",") && !nodes.get(end).is("ON") && !joins(nodes, end)) {
                        end++;
                    }
                    condition(nodes.subList(at + 1, end));
                    expressions(nodes.subList(at + 1, end), names, demand && !own);
                    at = end - 1;
                } else {
                    expressions(List.of(node), names, demand && !own);
                }
                continue;
            }
            if (node.is("LATERAL") || node.is("ONLY")) {
                continue;
            }
            source = false;
            if (node.round() && isQuery(node)) {
                statement(node.inside(), names, demand, -1);
            } else if (node.round()) {
                sources(node.inside(), names, demand, own);
            } else if (node.named()) {
                int from = at;
                while (at + 2 < nodes.size() && nodes.get(at + 1).symbol(".") && nodes.get(at + 2).named()) {
                    at += 2;
                }
                boolean function = at + 1 < nodes.size() && nodes.get(at + 1).round();
                boolean judged = from == at && (names.contains(node.name()) || node.name().equals("dual"));
                if (demand && !own && !function && !judged) {
                    throw new Refused("a query that reads " + sql.substring(node.from(), nodes.get(at).to())
                            + " without the tenant's condition in a WHERE of its own");
                }
            } else {
                throw new Refused("'" + shown(node) + "' in a FROM is not read, at character " + (node.from() + 1));
            }
        }
        if (source) {
            throw new Refused("a FROM or a JOIN that names nothing");
        }
    }

    private static boolean joins(List<Node> nodes, int at) {
        return nodes.get(at).kind() == Kind.WORD && JOINS.contains(nodes.get(at).text())
                && !(at + 1 < nodes.size() && nodes.get(at + 1).round() && !nodes.get(at).is("JOIN"));    // left(...) is a function
    }

    /** Whether the tenant's condition is one of the parts {@code AND} joins in {@code nodes}, directly or in brackets that join it so. */
    private boolean condition(List<Node> nodes) {
        List<List<Node>> parts = new ArrayList<>();
        parts.add(new ArrayList<>());
        boolean or = false;
        int between = 0;
        for (Node node : nodes) {
            or |= node.is("OR");
            between += node.is("BETWEEN") ? 1 : 0;
            if (node.is("AND") && between == 0) {
                parts.add(new ArrayList<>());
            } else {
                between -= node.is("AND") ? 1 : 0;
                parts.getLast().add(node);
            }
        }
        if (between > 0 || parts.stream().anyMatch(List::isEmpty)) {
            throw new Refused("a condition with a part missing beside an AND");
        }
        if (or && mentions(nodes)) {
            throw new Refused("an OR beside the tenant's condition lets other tenants' rows through (put the OR in brackets)");
        }
        boolean holds = false;
        for (List<Node> part : parts) {
            Node condition = tenantCondition(part);
            if (condition != null) {
                holding.add(condition);
                holds = true;
            } else if (part.size() == 1 && part.getFirst().round() && !isQuery(part.getFirst())) {
                holds |= condition(part.getFirst().inside());
            } else if (part.getFirst().is("NOT") && mentions(part)) {
                throw new Refused("a NOT before the tenant's condition keeps every other tenant's rows");
            }
        }
        return holds;
    }

    /** The marker (or the parameter) of {@code part} when the part is the tenant's condition and nothing else, or null. */
    private static Node tenantCondition(List<Node> part) {
        if (part.stream().anyMatch(node -> node.named() && node.name().equals("excluded"))) {
            return null;    // the row an INSERT brings, not the one it finds
        }
        int at = 0;
        while (at + 2 < part.size() && part.get(at).named() && part.get(at + 1).symbol(".")) {
            at += 2;
        }
        int left = part.size() - at;
        if (left == 1 && part.get(at).kind() == Kind.PREDICATE) {
            return part.get(at);
        }
        if (left == 3 && part.get(at).tenantColumn() && part.get(at + 1).symbol("=") && part.get(at + 2).tenant()) {
            return part.get(at + 2);
        }
        if (part.size() > 2 && part.getFirst().tenant() && part.get(1).symbol("=") && part.getLast().tenantColumn()) {
            for (int i = 2; i < part.size(); i++) {
                if (i % 2 == 0 ? !part.get(i).named() : !part.get(i).symbol(".")) {
                    return null;
                }
            }
            return part.size() % 2 == 1 ? part.getFirst() : null;
        }
        return null;
    }

    /** Whether the tenant's condition stands in {@code nodes}, in brackets or a CASE too; what a sub-select holds is its own. */
    private static boolean mentions(List<Node> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            if (conditionAt(nodes, i) || !isQuery(nodes.get(i)) && mentions(nodes.get(i).inside())) {
                return true;
            }
        }
        return false;
    }

    /** Whether the marker (or the parameter) at {@code i} is a condition: {@code {tenant}}, or the tenant compared with {@code tenant_id}. */
    private static boolean conditionAt(List<Node> nodes, int i) {
        Node node = nodes.get(i);
        if (node.kind() == Kind.PREDICATE) {
            return true;
        }
        if (!node.tenant()) {
            return false;
        }
        boolean before = i > 1 && nodes.get(i - 1).symbol("=") && nodes.get(i - 2).tenantColumn();
        int column = i + 2;
        while (column + 2 < nodes.size() && nodes.get(column + 1).symbol(".")) {
            column += 2;
        }
        return before || column < nodes.size() && nodes.get(i + 1).symbol("=") && nodes.get(column).tenantColumn();
    }

    /** The sub-selects in {@code nodes}, each judged on its own; a tenant's condition that stands in no WHERE as a part of its own is refused. */
    private void expressions(List<Node> nodes, Set<String> names, boolean demand) {
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            if (conditionAt(nodes, i) && !holding.contains(node)) {
                throw new Refused("the tenant's condition at character " + (node.from() + 1) + " is no part of a WHERE that holds for every row");
            }
            if (isQuery(node)) {
                statement(node.inside(), names, demand, -1);
            } else if (node.round() && !node.inside().isEmpty() && node.inside().getFirst().is("WHERE")) {    // FILTER (WHERE ...)
                List<Node> filter = node.inside().subList(1, node.inside().size());
                condition(filter);
                expressions(filter, names, demand);
            } else {
                expressions(node.inside(), names, demand);
            }
        }
    }

    /** Whether {@code node} is a query in brackets; more brackets around it, and a UNION of such ones, are one too. */
    private static boolean isQuery(Node node) {
        if (!node.round() || node.inside().isEmpty()) {
            return false;
        }
        Node first = node.inside().getFirst();
        if (first.kind() == Kind.WORD) {
            return QUERIES.contains(first.text());
        }
        Node second = node.inside().size() == 1 ? null : node.inside().get(1);
        return isQuery(first) && (second == null || second.kind() == Kind.WORD
                && (SET_OPERATORS.contains(second.text()) || ENDS.contains(second.text()) || second.is("ORDER")));
    }

    private static String shown(Node node) {
        return node.kind() == Kind.LITERAL ? "a literal" : node.text().isEmpty() ? "a marker" : node.text();
    }
}
