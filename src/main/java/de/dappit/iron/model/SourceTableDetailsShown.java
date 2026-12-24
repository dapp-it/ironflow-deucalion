// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.ArrayList;
import java.util.List;

/**
 * A table's description as the explorer may show it before the platform's private-data scan exists.
 * A column's default is free text of the source: a literal can hold a name, an e-mail address or a key, and nothing classifies it yet.
 * So no default is in the answer: every column comes without one, and {@code defaultsWithheld} counts the ones left out. Every
 * door of {@code sourceTableDetails} answers through {@link #of}; the description the engine reads for a transfer is not this answer.
 * When the scan exists, it judges what this leaves out.
 *
 * <p>The accessors below the factory are the fields of GraphQL's {@code SourceTableDetails}, read from the description (graphql-java reads
 * a record-like accessor), so the answer keeps its shape and adds the count.
 */
public record SourceTableDetailsShown(SourceTableDetails details, int defaultsWithheld) {

    /** Fails closed: a description that still carries a default is never shown; {@link #of} is the way in. */
    public SourceTableDetailsShown {
        if (details == null) {
            throw new IllegalArgumentException("a table's description is shown from what was read");
        }
        if (details.columns() != null && details.columns().stream().anyMatch(c -> c.defaultValue() != null)) {
            throw new IllegalArgumentException(
                    "a column's default is withheld until the platform's private-data scan exists: show a description through of(read)");
        }
    }

    /** {@code read} without any column's default, and how many it carried. */
    public static SourceTableDetailsShown of(SourceTableDetails read) {
        List<SourceColumn> columns = new ArrayList<>();
        int withheld = 0;
        for (SourceColumn c : read.columns() == null ? List.<SourceColumn>of() : read.columns()) {
            withheld += c.defaultValue() == null ? 0 : 1;
            columns.add(new SourceColumn(c.name(), c.dataType(), c.nullable(), c.ordinalPosition(), null));
        }
        return new SourceTableDetailsShown(new SourceTableDetails(read.sourceId(), read.database(), read.schema(), read.table(),
                List.copyOf(columns), read.primaryKey(), read.foreignKeys()), withheld);
    }

    public String sourceId() {
        return details.sourceId();
    }

    public String database() {
        return details.database();
    }

    public String schema() {
        return details.schema();
    }

    public String table() {
        return details.table();
    }

    public List<SourceColumn> columns() {
        return details.columns();
    }

    public List<String> primaryKey() {
        return details.primaryKey();
    }

    public List<SourceForeignKey> foreignKeys() {
        return details.foreignKeys();
    }
}
