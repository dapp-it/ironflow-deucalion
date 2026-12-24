// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * {@link TargetType#fromDatabaseType} is the ONE database-type vocabulary — the registry's write rule, the product's
 * routing and the dialect of a SQL step all read a Vault entry's {@code databaseType} through it — so
 * it must answer the same on every JVM. It upper-cased with the DEFAULT locale: under a Turkish one {@code "iceberg"}
 * became {@code "İCEBERG"} and was no type at all.
 */
class TargetTypeDatabaseTypeTest {

    @Test
    void theExplicitTypeIsCaseInsensitiveTrimmedAndAliased_unknownIsNone() {
        assertThat(TargetType.fromDatabaseType("POSTGRESQL")).isEqualTo(TargetType.POSTGRESQL);
        assertThat(TargetType.fromDatabaseType(" postgres ")).isEqualTo(TargetType.POSTGRESQL);
        assertThat(TargetType.fromDatabaseType("MySQL")).isEqualTo(TargetType.MYSQL);
        assertThat(TargetType.fromDatabaseType("StarRocks")).isEqualTo(TargetType.STARROCKS);
        assertThat(TargetType.fromDatabaseType("iceberg")).isEqualTo(TargetType.ICEBERG);
        assertThat(TargetType.fromDatabaseType("ORACLE")).isNull();
        assertThat(TargetType.fromDatabaseType(" ")).isNull();
        assertThat(TargetType.fromDatabaseType(null)).isNull();
    }

    @Test
    void theAnswerDoesNotDependOnTheJvmsLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertThat(TargetType.fromDatabaseType("iceberg")).isEqualTo(TargetType.ICEBERG);
            assertThat(TargetType.fromDatabaseType("Iceberg")).isEqualTo(TargetType.ICEBERG);
        } finally {
            Locale.setDefault(before);
        }
    }

    // ---- the type of an entry ------------------------------------------------------------------------

    @Test
    void anEntryWhoseTypeNobodyKnowsIsRefusedByName_neverReadAsWhatItsUrlLooksLike() {
        for (String url : new String[] {"jdbc:oracle:thin:@//db:1521/x", "jdbc:postgresql://db:5432/x", "jdbc:mysql://fe:9030/x", null}) {
            assertThatThrownBy(() -> TargetType.resolveType(entry("ORACLE", url))).as(String.valueOf(url))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("unknown database type 'ORACLE' (one of [POSTGRESQL, MYSQL, ICEBERG, STARROCKS])");
        }
    }

    @Test
    void anEntryThatNamesNoTypeIsStillReadByItsUrl_andANamedTypeWinsOverTheUrl() {
        for (String none : new String[] {null, "", "  "}) {
            assertThat(TargetType.resolveType(entry(none, "jdbc:mysql://fe:9030/x"))).isEqualTo(TargetType.STARROCKS);
            assertThat(TargetType.resolveType(entry(none, "jdbc:mysql://db:3306/x"))).isEqualTo(TargetType.MYSQL);
            assertThat(TargetType.resolveType(entry(none, "jdbc:postgresql://db:5432/x"))).isEqualTo(TargetType.POSTGRESQL);
        }
        assertThat(TargetType.resolveType(entry(" postgres ", "jdbc:mysql://db:3306/x"))).isEqualTo(TargetType.POSTGRESQL);
        assertThat(TargetType.resolveType(null)).isEqualTo(TargetType.POSTGRESQL);
    }

    private static DatasourceRegistryEntry entry(String type, String url) {
        return new DatasourceRegistryEntry(type, url, "reader", "pw");
    }
}
