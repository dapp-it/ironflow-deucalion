// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * V5 follow-up #2 — persisted dimension-agg configs travel through AppSettings as a JSON array string.
 * This guards the Jackson round-trip of the nested records (config → measure rules + named aggregations,
 * including the enum aggType, the Map result-column overrides, and the Sets) since the records carry
 * extra back-compat constructors that could confuse record deserialization.
 */
class DimensionAggConfigJsonTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void roundTripsNestedConfig() throws Exception {
        DimensionAggConfig cfg = new DimensionAggConfig(
                "ref", "places", "id", "place_id",
                Set.of("country"),
                List.of(new DimensionMeasureRule(List.of("amount"), MeasureAggType.SUM, "-", "amount_sum")),
                List.of(new DimensionAggregation(
                        "country", Set.of("country"), Map.of("country", "nation"), Set.of("id_country"))));

        String json = MAPPER.writeValueAsString(List.of(cfg));
        List<DimensionAggConfig> back = MAPPER.readValue(json, new TypeReference<List<DimensionAggConfig>>() {});

        assertEquals(1, back.size());
        DimensionAggConfig r = back.get(0);
        assertEquals("places", r.table());
        assertEquals("place_id", r.factJoinColumn());
        assertEquals(MeasureAggType.SUM, r.measureRules().get(0).aggType());
        assertEquals("amount_sum", r.measureRules().get(0).resultColumnName());
        assertEquals("country", r.aggregations().get(0).identifier());
        assertEquals("nation", r.aggregations().get(0).resultColumnNames().get("country"));
        assertEquals(Set.of("id_country"), r.aggregations().get(0).partitionByDimensions());
    }

    /**
     * The two scoping fields round-trip through the AppSettings JSONB document. Old rows lack them
     * entirely — {@code @JsonIgnoreProperties(ignoreUnknown = true)} plus the null/empty defaults mean
     * "applies to every fact table, runs against every grain", which is the pre-rework behaviour.
     */
    @Test
    void roundTripsFactTablePatternAndTimeDimensionScope() throws Exception {
        DimensionAggConfig cfg = new DimensionAggConfig(
                "ref", "places", "id", "place_id",
                Set.of("country"),
                List.of(new DimensionMeasureRule(List.of("amount"), MeasureAggType.SUM, "-", "amount_sum")),
                List.of(new DimensionAggregation("country", Set.of("country"), Map.of(), Set.of(), Map.of(),
                        Set.of("halfyear", "quarter"))),
                List.of(),
                "^tbl_orders.*");

        String json = MAPPER.writeValueAsString(List.of(cfg));
        List<DimensionAggConfig> back = MAPPER.readValue(json, new TypeReference<List<DimensionAggConfig>>() {});

        DimensionAggConfig r = back.get(0);
        assertEquals("^tbl_orders.*", r.factTablePattern());
        assertEquals(Set.of("halfyear", "quarter"), r.aggregations().get(0).timeDimensions());
    }

    @Test
    void legacyRowsWithoutTheScopingFieldsKeepTheUnscopedBehaviour() throws Exception {
        String legacyJson = """
                [{"schema":"ref","table":"places","keyColumn":"id","factJoinColumn":"place_id",
                  "carryThroughColumns":["country"],
                  "aggregations":[{"identifier":"country","carryThroughColumns":["country"]}]}]
                """;
        List<DimensionAggConfig> back = MAPPER.readValue(legacyJson, new TypeReference<List<DimensionAggConfig>>() {});

        DimensionAggConfig r = back.get(0);
        assertEquals(null, r.factTablePattern(), "no pattern ⇒ every discovered fact table");
        assertEquals(Set.of(), r.aggregations().get(0).timeDimensions(), "no selection ⇒ every grain");
    }
}
