// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A table's description as the explorer shows it carries no column's default, and counts the ones it withheld. */
class SourceTableDetailsShownTest {

    private static final SourceForeignKey CUSTOMER = new SourceForeignKey("sales", "customers", List.of("customer_id"), List.of("id"));
    private static final SourceTableDetails READ = new SourceTableDetails("src", "shop", "sales", "orders", List.of(
            new SourceColumn("id", "bigint", false, 1, "nextval('orders_id_seq'::regclass)"),
            new SourceColumn("note", "text", true, 2, "'secret-literal'::text"),
            new SourceColumn("customer_id", "bigint", true, 3, null)), List.of("id"), List.of(CUSTOMER));

    @Test
    void everyDefaultIsWithheldAndCounted_everythingElseIsAsRead() {
        SourceTableDetailsShown shown = SourceTableDetailsShown.of(READ);

        assertThat(shown.defaultsWithheld()).isEqualTo(2);
        assertThat(shown.columns()).extracting(SourceColumn::defaultValue).containsOnlyNulls();
        assertThat(shown.toString()).doesNotContain("secret-literal").doesNotContain("nextval");
        assertThat(shown.columns())
                .extracting(SourceColumn::name, SourceColumn::dataType, SourceColumn::nullable, SourceColumn::ordinalPosition)
                .containsExactly(
                        tuple("id", "bigint", false, 1),
                        tuple("note", "text", true, 2),
                        tuple("customer_id", "bigint", true, 3));
        assertThat(List.of(shown.sourceId(), shown.database(), shown.schema(), shown.table()))
                .containsExactly("src", "shop", "sales", "orders");
        assertThat(shown.primaryKey()).containsExactly("id");
        assertThat(shown.foreignKeys()).containsExactly(CUSTOMER);
    }

    @Test
    void aTableWithoutDefaultsWithholdsNothing_andNoColumnsAreNoColumns() {
        SourceTableDetails plain = new SourceTableDetails("src", null, "sales", "t", List.of(new SourceColumn("a", "int", true, 1, null)),
                List.of(), List.of());
        assertThat(SourceTableDetailsShown.of(plain).defaultsWithheld()).isZero();
        SourceTableDetails none = new SourceTableDetails("src", null, "sales", "t", null, List.of(), List.of());
        assertThat(SourceTableDetailsShown.of(none).columns()).isEmpty();
    }

    @Test
    void aDescriptionThatStillCarriesADefaultIsNeverShown_failClosed() {
        assertThatThrownBy(() -> new SourceTableDetailsShown(READ, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("withheld until the platform's private-data scan exists");
        assertThatThrownBy(() -> new SourceTableDetailsShown(null, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
