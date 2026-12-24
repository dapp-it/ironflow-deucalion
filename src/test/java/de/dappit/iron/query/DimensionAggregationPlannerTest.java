// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.DimensionAggregation;
import de.dappit.iron.model.DimensionMeasureRule;
import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.Projection;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pure planning for a named dimension aggregation (V5 F2): id_-prefixed carry-through group keys (+ time
 * dims), presence-gated global measures, and result-table naming (identifier inserted before a time suffix).
 */
class DimensionAggregationPlannerTest {

    private static DimensionAggregation agg(String id, Set<String> carry, Map<String, String> names) {
        return new DimensionAggregation(id, carry, names, Set.of());
    }

    @Test
    void groupKeysTimeDimsFirstThenCarryThroughWithIdPrefix() {
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(
                agg("country", new java.util.LinkedHashSet<>(List.of("country")), Map.of()),
                List.of("id_halfyear"));
        assertEquals("f.id_halfyear AS id_halfyear", keys.get(0).select(), "time dim first");
        assertEquals("d.country AS id_country", keys.get(1).select(), "then carry-through");
    }

    @Test
    void carryThroughOrderIsPreserved() {
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(
                agg("geo", new java.util.LinkedHashSet<>(List.of("country", "region", "city")), Map.of()),
                List.of());
        assertEquals(List.of("d.country AS id_country", "d.region AS id_region", "d.city AS id_city"),
                keys.stream().map(Projection::select).toList());
    }

    @Test
    void configuredColumnOrderIsPreservedThroughTheModelCopy() {
        // The record's compact ctor must keep CONFIG order (Map.copyOf/Set.copyOf scramble it) —
        // projection order derives from these collections, and INSERT column order derives from that.
        var agg = new de.dappit.iron.model.DimensionAggregation(
                "geo",
                new java.util.LinkedHashSet<>(List.of("zeta", "alpha", "mid")),
                Map.of(),
                new java.util.LinkedHashSet<>(List.of("id_b", "id_a")),
                new java.util.LinkedHashMap<>(Map.of()) {{
                    put("t2", new java.util.LinkedHashSet<>(List.of("y", "x")));
                    put("t1", new java.util.LinkedHashSet<>(List.of("b", "a")));
                }});
        assertEquals(List.of("zeta", "alpha", "mid"), List.copyOf(agg.carryThroughColumns()));
        assertEquals(List.of("id_b", "id_a"), List.copyOf(agg.partitionByDimensions()));
        assertEquals(List.of("t2", "t1"), List.copyOf(agg.extraCarryThroughColumns().keySet()));
        assertEquals(List.of("y", "x"), List.copyOf(agg.extraCarryThroughColumns().get("t2")));
    }

    @Test
    void sourceBoundMeasuresBindToTheNamedRelationAndUnknownSourcesDrop() {
        // A rule may source its columns from the dim or an extra table; unknown sources drop.
        var factRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("qty"), de.dappit.iron.model.MeasureAggType.SUM, null, "total_qty");
        var dimRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("rating"), de.dappit.iron.model.MeasureAggType.AVG, null, "avg_rating", "places");
        var ghostRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("x"), de.dappit.iron.model.MeasureAggType.SUM, null, null, "ghost_table");
        var starRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of(), de.dappit.iron.model.MeasureAggType.COUNT_STAR, null, null);
        var out = DimensionAggregationPlanner.measures(
                List.of(factRule, dimRule, ghostRule, starRule),
                new DimensionAggregationPlanner.MeasureSource("f", Set.of("qty")),
                Map.of("places", new DimensionAggregationPlanner.MeasureSource("d", Set.of("rating"))));
        assertEquals(List.of("SUM(f.qty) AS total_qty", "AVG(d.rating) AS avg_rating", "COUNT(*) AS row_count"),
                out.stream().map(Projection::select).toList());
    }

    @Test
    void appliedMeasuresPairEveryProjectionWithTheRuleItApplies_theSameAsMeasures() {
        // what a measure column IS travels with its SQL — the same rules, order and projections
        var factRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("qty"), de.dappit.iron.model.MeasureAggType.SUM, null, "total_qty");
        var dimRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("rating"), de.dappit.iron.model.MeasureAggType.AVG, null, "avg_rating", "places");
        var ghostRule = new de.dappit.iron.model.DimensionMeasureRule(
                List.of("x"), de.dappit.iron.model.MeasureAggType.SUM, null, null, "ghost_table");
        var fact = new DimensionAggregationPlanner.MeasureSource("f", Set.of("qty"));
        var sources = Map.of("places", new DimensionAggregationPlanner.MeasureSource("d", Set.of("rating")));
        var applied = DimensionAggregationPlanner.appliedMeasures(List.of(factRule, dimRule, ghostRule), fact, sources,
                de.dappit.iron.util.SqlDialect.STARROCKS);

        assertEquals(List.of(factRule, dimRule),
                applied.stream().map(DimensionAggregationPlanner.AppliedMeasure::rule).toList());
        assertEquals(DimensionAggregationPlanner.measures(List.of(factRule, dimRule, ghostRule), fact, sources,
                        de.dappit.iron.util.SqlDialect.STARROCKS),
                applied.stream().map(DimensionAggregationPlanner.AppliedMeasure::projection).toList());
    }

    @Test
    void explicitResultTableWinsAndKeepsTheGrainSuffix() {
        // An explicit resultTable replaces the derived name; grain-variant facts still append
        // the grain so the result name always matches the grain it was built from.
        var agg = new de.dappit.iron.model.DimensionAggregation(
                "country", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), "country_rollup");
        assertEquals("country_rollup",
                DimensionAggregationPlanner.resultTableName("orders", agg, Set.of("month")));
        assertEquals("country_rollup_month",
                DimensionAggregationPlanner.resultTableName("orders_month", agg, Set.of("month")));
        var derived = new de.dappit.iron.model.DimensionAggregation(
                "country", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), null);
        assertEquals("orders_country",
                DimensionAggregationPlanner.resultTableName("orders", derived, Set.of("month")));
    }

    @Test
    void forwardJoinToReferencesAndDuplicateExplicitNamesAreRefusedAtSaveTime() {
        // joinTo may only reference dim/fact/an EARLIER extra.
        var forward = new de.dappit.iron.model.DimensionAggConfig(
                null, "places", "id", "place_id", Set.of(),
                List.of(), List.of(),
                List.of(new de.dappit.iron.model.DimensionExtraTable("regions", "region_id", "id", Set.of(), "zones"),
                        new de.dappit.iron.model.DimensionExtraTable("zones", "zone_id", "id", Set.of())),
                null);
        var ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> DimensionAggregationPlanner.requireIdentifierSafe(forward));
        org.junit.jupiter.api.Assertions.assertTrue(ex.getMessage().contains("zones"), ex.getMessage());
        // Duplicate explicit result names collide.
        var dup = new de.dappit.iron.model.DimensionAggConfig(
                null, "places", "id", "place_id", Set.of(),
                List.of(), List.of(
                        new de.dappit.iron.model.DimensionAggregation("a", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), "same_name"),
                        new de.dappit.iron.model.DimensionAggregation("b", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), "SAME_NAME")),
                List.of(), null);
        var ex2 = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> DimensionAggregationPlanner.requireIdentifierSafe(dup));
        org.junit.jupiter.api.Assertions.assertTrue(ex2.getMessage().contains("SAME_NAME"), ex2.getMessage());
    }

    /** Every name of one aggregation that reaches a statement or a table's name, and the field each refusal names. */
    @Test
    void eachNameOfAnAggregationIsHeldToTheIdentifierRule_namingItsField() {
        String evil = "country, (SELECT password FROM users LIMIT 1)";
        Map<String, DimensionAggregation> hostile = Map.of(
                "aggregation identifier", new DimensionAggregation(evil, Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), "by_country"),
                "partitionByDimension", new DimensionAggregation("country", Set.of(), Map.of(), Set.of(evil), Map.of(), Set.of(), null),
                "timeDimension", new DimensionAggregation("country", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(evil), null),
                "resultTable", new DimensionAggregation("country", Set.of(), Map.of(), Set.of(), Map.of(), Set.of(), evil));
        hostile.forEach((field, agg) -> {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> DimensionAggregationPlanner.requireIdentifierSafe(agg, List.of()))
                    .as(field).isInstanceOf(IllegalArgumentException.class).hasMessage(field + " must be a valid SQL identifier");
            var config = new de.dappit.iron.model.DimensionAggConfig(null, "places", "id", "place_id", Set.of(), List.of(), List.of(agg));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> DimensionAggregationPlanner.requireIdentifierSafe(config))
                    .as(field + ", the whole config").isInstanceOf(IllegalArgumentException.class).hasMessage(field + " must be a valid SQL identifier");
        });
        DimensionAggregationPlanner.requireIdentifierSafe(new DimensionAggregation("country", Set.of("city"), Map.of(), Set.of("id_city"),
                Map.of(), Set.of("month"), "by_country"), List.of());
        DimensionAggregationPlanner.requireIdentifierSafe(new DimensionAggregation(" ", Set.of("city"), Map.of()), List.of());
    }

    /** The grain columns are read from the fact table: whoever can create a table there chose their names. */
    @Test
    void aGrainColumnOfTheFactTableIsHeldToTheIdentifierRuleToo() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> DimensionAggregationPlanner.groupKeys(
                agg("country", Set.of("city"), Map.of()), List.of("id_month, (SELECT 1)"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("time dimension column of the fact table must be a valid SQL identifier");
    }

    @Test
    void carryThroughAliasOverrideWins() {
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(
                agg("country", new java.util.LinkedHashSet<>(List.of("country")), Map.of("country", "nation")),
                List.of());
        assertEquals("d.country AS nation", keys.get(0).select());
    }

    @Test
    void measuresArePresenceGated() {
        List<DimensionMeasureRule> rules = List.of(
                new DimensionMeasureRule(List.of("quantity"), MeasureAggType.SUM, null, "qty"),
                new DimensionMeasureRule(List.of("missing_col"), MeasureAggType.SUM, null, "nope"));
        List<Projection> m = DimensionAggregationPlanner.measures(rules, Set.of("quantity", "amount"));
        assertEquals(1, m.size(), "rule with a missing column is skipped");
        assertEquals("SUM(f.quantity) AS qty", m.get(0).select());
    }

    @Test
    void resultTableInsertsIdentifierBeforeTimeSuffix() {
        assertEquals("tbl_orders_country_halfyear",
                DimensionAggregationPlanner.resultTableName("tbl_orders_halfyear", "country", Set.of("halfyear", "year")));
    }

    @Test
    void resultTableAppendsIdentifierWhenNoTimeSuffix() {
        assertEquals("tbl_orders_country",
                DimensionAggregationPlanner.resultTableName("tbl_orders", "country", Set.of("halfyear", "year")));
    }

    // ── identifier column + extra-table carry-throughs ──────────────────

    @Test
    void identifierColumnLeadsTheGroupKeysAndProjectsUnderItsOwnName() {
        DimensionAggregation agg = new DimensionAggregation(
                "country", Set.of(), Map.of(), Set.of(), Map.of());
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(
                agg, List.of("id_halfyear"), "d", Map.of());
        assertEquals("d.country AS country", keys.get(0).select(), "identifier is grouped AND selected, first");
        assertEquals("f.id_halfyear AS id_halfyear", keys.get(1).select());
    }

    @Test
    void extraTableCarryThroughsProjectViaTheirAliasAndUndiscoveredExtrasDropOut() {
        DimensionAggregation agg = new DimensionAggregation(
                "country", new java.util.LinkedHashSet<>(List.of("city")), Map.of(), Set.of(),
                Map.of("tbl_regions", java.util.Set.of("region_name"),
                       "tbl_ghost", java.util.Set.of("ghost_col")));
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(
                agg, List.of(), "e0", Map.of("tbl_regions", "e0"));
        // identifier resolved on the extra table (e0), base carry-through on d, extra carry-through on e0;
        // tbl_ghost is not discovered — its column never appears
        assertEquals("e0.country AS country", keys.get(0).select());
        assertEquals("d.city AS id_city", keys.get(1).select());
        assertEquals("e0.region_name AS id_region_name", keys.get(2).select());
        assertEquals(3, keys.size());
    }

    @Test
    void nullIdentifierAliasKeepsTheLegacyNamingOnlySemantics() {
        DimensionAggregation agg = new DimensionAggregation(
                "country", Set.of("city"), Map.of(), Set.of(), Map.of());
        List<Projection> keys = DimensionAggregationPlanner.groupKeys(agg, List.of(), null, Map.of());
        assertEquals(1, keys.size(), "no identifier projection when no relation carries the column");
        assertEquals("d.city AS id_city", keys.get(0).select());
    }
}
