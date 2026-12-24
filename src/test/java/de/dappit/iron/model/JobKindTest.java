// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * The kind contract: every flow has a value that identifies it, "any aggregation" is one shared
 * definition, and its SQL form can never be built from anything but enum constant names.
 */
class JobKindTest {

    @Test
    void everyFlowHasItsOwnIdentifiableKind() {
        // The two aggregation flows and the custom query are distinct from each other AND from ingestion —
        // the defect this guards is a job whose kind does not name what it is, which the UI reads as "Ingest".
        assertThat(Arrays.asList(JobKind.values())).contains(
                JobKind.INGESTION, JobKind.TIME_AGGREGATION, JobKind.DIMENSION_AGGREGATION,
                JobKind.CUSTOM_QUERY, JobKind.DELETE_SCHEMA, JobKind.DELETE_TABLE);
        assertThat(JobKind.TIME_AGGREGATION).isNotEqualTo(JobKind.DIMENSION_AGGREGATION);
        assertThat(JobKind.CUSTOM_QUERY).isNotEqualTo(JobKind.INGESTION);
    }

    @Test
    void aggregationKindsCoverBothFlowsPlusTheLegacyUmbrella() {
        assertThat(JobKind.AGGREGATION_KINDS).containsExactlyInAnyOrder(
                JobKind.AGGREGATION, JobKind.TIME_AGGREGATION, JobKind.DIMENSION_AGGREGATION);
        assertThat(JobKind.TIME_AGGREGATION.isAggregation()).isTrue();
        assertThat(JobKind.DIMENSION_AGGREGATION.isAggregation()).isTrue();
        assertThat(JobKind.AGGREGATION.isAggregation()).isTrue();
    }

    @Test
    void customQueryIsNotPartOfTheAggregationStatusRollup() {
        // A custom query writes an arbitrary CTAS target, not a derived grain of a source table, so it has
        // never fed the per-table "last aggregation" chip. Including it would change that chip's meaning.
        assertThat(JobKind.CUSTOM_QUERY.isAggregation()).isFalse();
        assertThat(JobKind.INGESTION.isAggregation()).isFalse();
        assertThat(JobKind.DELETE_TABLE.isAggregation()).isFalse();
    }

    @Test
    void aggregationKindsSqlIsAnInListOfQuotedEnumNames() {
        assertThat(JobKind.AGGREGATION_KINDS_SQL)
                .isEqualTo("('AGGREGATION','DIMENSION_AGGREGATION','TIME_AGGREGATION')");
    }

    @Test
    void aggregationKindsSqlContainsNothingButEnumNames() {
        // Guards the interpolation into repository SQL: the literal is derived from enum names only, so no
        // quote or separator can ever originate from caller-supplied text.
        String inner = JobKind.AGGREGATION_KINDS_SQL.substring(2, JobKind.AGGREGATION_KINDS_SQL.length() - 2);
        for (String name : inner.split("','")) {
            assertThat(JobKind.valueOf(name)).isIn(JobKind.AGGREGATION_KINDS);
        }
    }

    @Test
    void aggregationKindsSqlStaysInSyncWithTheSet() {
        // If a new aggregation kind is added to the enum + set, the SQL literal must grow with it — that is
        // what stops a new kind from silently dropping out of the status rollups.
        for (JobKind kind : JobKind.AGGREGATION_KINDS) {
            assertThat(JobKind.AGGREGATION_KINDS_SQL).contains("'" + kind.name() + "'");
        }
    }

    @Test
    void requireRoundTripsEveryConcreteKind() {
        for (JobKind kind : JobKind.values()) {
            if (kind == JobKind.UNKNOWN) continue;
            assertThat(JobKind.require(kind.name())).isEqualTo(kind);
            assertThat(JobKind.require(" " + kind.name().toLowerCase() + " ")).isEqualTo(kind);
        }
    }

    /** Blank, unrecognised and the UNKNOWN marker are refused on a new write; none maps to INGESTION. */
    @Test
    void requireRefusesBlankUnknownAndTheMarker() {
        assertThatThrownBy(() -> JobKind.require(null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("jobKind is required");
        assertThatThrownBy(() -> JobKind.require("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JobKind.require("NOT_A_KIND")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NOT_A_KIND").hasMessageContaining("INGESTION");
        assertThatThrownBy(() -> JobKind.require("UNKNOWN")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fromPersistedReadsAnUnrecognisedValueAsUnknownNeverIngestion() {
        for (JobKind kind : JobKind.values()) {
            assertThat(JobKind.fromPersisted(kind.name())).isEqualTo(kind);
        }
        assertThat(JobKind.fromPersisted("NOT_A_KIND")).isEqualTo(JobKind.UNKNOWN);
        assertThat(JobKind.fromPersisted(null)).isEqualTo(JobKind.UNKNOWN);
        assertThat(JobKind.fromPersisted("  ")).isEqualTo(JobKind.UNKNOWN);
    }

    /** The marker is never an aggregation kind, so it can not leak into a status rollup. */
    @Test
    void theUnknownMarkerIsNotAnAggregationKind() {
        assertThat(JobKind.UNKNOWN.isAggregation()).isFalse();
        assertThat(JobKind.AGGREGATION_KINDS_SQL).doesNotContain("UNKNOWN");
    }
}
