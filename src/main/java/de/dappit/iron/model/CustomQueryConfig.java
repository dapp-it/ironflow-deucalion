// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

/**
 * ONE saved custom query: custom queries are pinned to NO datasource or
 * schema — many can be configured and saved, each carrying its own SQL template, discovery gate,
 * and placeholder defaults. {@link #discoverTables} names the tables (each with optional required
 * columns) that must exist in the schema a run targets — the enqueue gate refuses schemas where
 * discovery fails. {@link #placeholders} configures default {@code [name] → value} substitutions
 * the operator may override per run (replacing the legacy fixed {@code [self-schema]}/{@code
 * [self-table]}/{@code [target-schema]} set, which remain as low-priority back-compat defaults,
 * alongside {@code [source_namespace]}/{@code [target_namespace]} resolved from the datasources).
 *
 * @param name           unique name of the saved query (the settings-list key)
 * @param sqlTemplate    the saved SQL template ({@code [token]} placeholders); ignored when
 *                       {@link #templateName} is set
 * @param templateName   optional reference to a shared {@link CustomQueryTemplate}; when set, the
 *                       referenced template's SQL is authoritative for this query (the shared body is
 *                       resolved at run time, so editing the template updates every referencing query)
 * @param discoverTables tables (+ required columns) that must exist in the executed schema; empty ⇒ no gate.
 *                       {@code table} is a full-match regex of the table name (a plain name matches itself)
 * @param placeholders   default placeholder values ({@code name → identifier-safe value}); each has a value
 * @param schemaPattern  optional full-match regex the executed schema must match; null/blank ⇒ any schema.
 *                       Non-matching schemas are excluded from readiness and refused at enqueue
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CustomQueryConfig(
        String name,
        String sqlTemplate,
        String templateName,
        List<DiscoverTable> discoverTables,
        Map<String, String> placeholders,
        String schemaPattern
) {
    public CustomQueryConfig {
        discoverTables = whole(discoverTables, "custom query '" + name + "': discoverTables");
        placeholders = placeholders == null ? Map.of() : placeholders;
        for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
            if (placeholder.getKey() == null) {
                throw new IllegalArgumentException(OneLine.of("custom query '" + name + "': a placeholder has no name"));
            }
            if (placeholder.getValue() == null) {
                throw new IllegalArgumentException(OneLine.of("custom query '" + name + "': placeholder '"
                        + placeholder.getKey() + "' has no value"));
            }
        }
        placeholders = Map.copyOf(placeholders);
    }

    /** Pre-template-reference shape (inline SQL only) — keeps existing construction sites source-compatible. */
    public CustomQueryConfig(String name, String sqlTemplate,
            List<DiscoverTable> discoverTables, Map<String, String> placeholders, String schemaPattern) {
        this(name, sqlTemplate, null, discoverTables, placeholders, schemaPattern);
    }

    /** Pre-schemaPattern shape (any schema) — keeps existing construction sites source-compatible. */
    public CustomQueryConfig(String name, String sqlTemplate,
            List<DiscoverTable> discoverTables, Map<String, String> placeholders) {
        this(name, sqlTemplate, discoverTables, placeholders, null);
    }

    /**
     * A table that must exist in the executed schema, with 0..n columns that must exist on it.
     * {@code table} is a full-match regex of the table name (e.g. {@code orders_\d{4}}); a plain
     * table name is a valid regex matching exactly itself.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DiscoverTable(String table, List<String> requiredColumns) {
        public DiscoverTable {
            requiredColumns = whole(requiredColumns, "discover table '" + table + "': requiredColumns");
        }
    }

    /** The list as an unmodifiable copy, none for null; a place in it that is null is refused by its number. */
    private static <T> List<T> whole(List<T> list, String what) {
        if (list == null) {
            return List.of();
        }
        int at = 0;
        for (T one : list) {
            if (one == null) {
                throw new IllegalArgumentException(what + "[" + at + "] is null");
            }
            at++;
        }
        return List.copyOf(list);
    }
}
