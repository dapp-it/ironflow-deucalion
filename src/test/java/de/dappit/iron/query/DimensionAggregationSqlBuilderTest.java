// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import de.dappit.iron.model.DimensionMeasureRule;
import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.Projection;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The dimension-aggregation SQL builder: aggregator mapping, concat-then-aggregate measure
 * rules (single vs multi column), and the full join+group SELECT shape.
 */
class DimensionAggregationSqlBuilderTest {

    @Test
    void aggregatorMapping() {
        assertEquals("SUM(f.x)", DimensionAggregationSqlBuilder.aggregate(MeasureAggType.SUM, "f.x"));
        assertEquals("ARRAY_AGG(DISTINCT f.x)",
                DimensionAggregationSqlBuilder.aggregate(MeasureAggType.ARRAY_AGG_DISTINCT, "f.x"));
        assertEquals("ARRAY_UNIQUE_AGG(f.x)",
                DimensionAggregationSqlBuilder.aggregate(MeasureAggType.ARRAY_UNIQUE_AGG, "f.x"));
    }

    @Test
    void singleColumnRuleAggregatesDirectly() {
        DimensionMeasureRule rule = new DimensionMeasureRule(List.of("quantity"), MeasureAggType.SUM, null, "total_qty");
        Projection p = DimensionAggregationSqlBuilder.ruleProjection(rule, "f");
        assertEquals("SUM(f.quantity) AS total_qty", p.select());
    }

    @Test
    void multiColumnRuleConcatsThenAggregates() {
        DimensionMeasureRule rule = new DimensionMeasureRule(
                List.of("first_name", "last_name"), MeasureAggType.ARRAY_AGG_DISTINCT, " | ", "names");
        Projection p = DimensionAggregationSqlBuilder.ruleProjection(rule, "f");
        assertEquals("ARRAY_AGG(DISTINCT CONCAT(f.first_name, ' | ', f.last_name)) AS names", p.select());
    }

    @Test
    void ruleAliasDefaultsFromColumnsAndAgg() {
        DimensionMeasureRule rule = new DimensionMeasureRule(List.of("amount"), MeasureAggType.SUM, null, null);
        assertEquals("SUM(f.amount) AS amount_sum",
                DimensionAggregationSqlBuilder.ruleProjection(rule, "f").select());
    }

    @Test
    void buildsJoinGroupSelect() {
        String sql = DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders", "ref.places", "place_id", "id",
                List.of(new Projection("d.country", "id_country")),
                List.of(new Projection("SUM(f.amount)", "amount")),
                "d.country");
        assertEquals(
                "SELECT d.country AS id_country, SUM(f.amount) AS amount"
                        + " FROM sales.orders f LEFT JOIN ref.places d ON f.place_id = d.id"
                        + " WHERE d.country IS NOT NULL GROUP BY d.country",
                sql);
    }

    @Test
    void selectOrderIsTimeThenCarryThenMeasure() {
        // group keys arrive already ordered (time first, then carry-through); measures come last.
        String sql = DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders_halfyear", "ref.places", "place_id", "id",
                List.of(new Projection("f.id_halfyear", "id_halfyear"), new Projection("d.country", "id_country")),
                List.of(new Projection("SUM(f.amount)", "amount")),
                "d.country");
        assertEquals(
                "SELECT f.id_halfyear AS id_halfyear, d.country AS id_country, SUM(f.amount) AS amount"
                        + " FROM sales.orders_halfyear f LEFT JOIN ref.places d ON f.place_id = d.id"
                        + " WHERE d.country IS NOT NULL GROUP BY f.id_halfyear, d.country",
                sql);
    }

    @Test
    void noNullFilterWhenExprBlank() {
        String sql = DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders", "ref.places", "place_id", "id",
                List.of(new Projection("f.id_halfyear", "id_halfyear")), List.of(), null);
        assertEquals(
                "SELECT f.id_halfyear AS id_halfyear FROM sales.orders f"
                        + " LEFT JOIN ref.places d ON f.place_id = d.id GROUP BY f.id_halfyear",
                sql);
    }

    @Test
    void requiresAtLeastOneGroupKey() {
        assertThrows(IllegalArgumentException.class, () -> DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders", "ref.places", "place_id", "id", List.of(), List.of(), "d.country"));
    }

    @Test
    void sourceCountSqlSharesTheFromJoinsWhereWithoutProjectionsOrGrouping() {
        // The zero-row diagnostic counts SOURCE rows over the same joins/filter — never groups.
        String sql = DimensionAggregationSqlBuilder.buildSourceCountSql(
                "sales.orders", "ref.places", "place_id", "id",
                List.of(new DimensionAggregationSqlBuilder.ExtraJoin("ref.regions", "e0", "region_id", "id")),
                "d.id");
        org.junit.jupiter.api.Assertions.assertEquals(
                "SELECT COUNT(*) FROM sales.orders f"
                        + " LEFT JOIN ref.places d ON f.place_id = d.id"
                        + " LEFT JOIN ref.regions e0 ON d.region_id = e0.id"
                        + " WHERE d.id IS NOT NULL",
                sql);
    }

    @Test
    void theSourceIsTheRelationAndFilterTheSelectGroupsAndTheCountCounts() {
        // A rebuild's verification totals exactly the rows the SELECT read
        var extras = List.of(new DimensionAggregationSqlBuilder.ExtraJoin("ref.regions", "e0", "region_id", "id"));
        DimensionAggregationSqlBuilder.Source source = DimensionAggregationSqlBuilder.source(
                "sales.orders", "ref.places", "place_id", "id", extras, "d.id");
        org.junit.jupiter.api.Assertions.assertEquals(
                "sales.orders f LEFT JOIN ref.places d ON f.place_id = d.id LEFT JOIN ref.regions e0 ON d.region_id = e0.id",
                source.relation());
        org.junit.jupiter.api.Assertions.assertEquals("d.id IS NOT NULL", source.where());
        org.junit.jupiter.api.Assertions.assertEquals(
                DimensionAggregationSqlBuilder.buildSourceCountSql("sales.orders", "ref.places", "place_id", "id",
                        extras, "d.id"),
                FactAggregationSql.count(source.relation(), source.where()));
        org.junit.jupiter.api.Assertions.assertNull(DimensionAggregationSqlBuilder.source(
                "sales.orders", "ref.places", "place_id", "id", List.of(), " ").where(), "a blank filter is none");
    }

    @Test
    void countStarAndCountDistinctProjections() {
        // COUNT_STAR needs no source column and defaults its alias to row_count.
        var star = DimensionAggregationSqlBuilder.ruleProjection(
                new de.dappit.iron.model.DimensionMeasureRule(
                        List.of(), de.dappit.iron.model.MeasureAggType.COUNT_STAR, null, null), "f");
        org.junit.jupiter.api.Assertions.assertEquals("COUNT(*) AS row_count", star.select());
        var distinct = DimensionAggregationSqlBuilder.ruleProjection(
                new de.dappit.iron.model.DimensionMeasureRule(
                        List.of("customer_id"), de.dappit.iron.model.MeasureAggType.COUNT_DISTINCT, null, "buyers"), "f");
        org.junit.jupiter.api.Assertions.assertEquals("COUNT(DISTINCT f.customer_id) AS buyers", distinct.select());
    }

    @Test
    void snowflakeExtraJoinsHangOffTheirConfiguredRelation() {
        // An extra may join an EARLIER extra (leftAlias e0) instead of the base dimension.
        String sql = DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders", "ref.places", "place_id", "id",
                List.of(new DimensionAggregationSqlBuilder.ExtraJoin("ref.regions", "e0", "region_id", "id"),
                        new DimensionAggregationSqlBuilder.ExtraJoin("ref.zones", "e1", "zone_id", "id", "e0")),
                List.of(new DimensionAggregationSqlBuilder.Projection("d.country", "id_country")),
                List.of(), "d.id");
        org.junit.jupiter.api.Assertions.assertTrue(
                sql.contains("LEFT JOIN ref.regions e0 ON d.region_id = e0.id"), sql);
        org.junit.jupiter.api.Assertions.assertTrue(
                sql.contains("LEFT JOIN ref.zones e1 ON e0.zone_id = e1.id"), sql);
    }

    @Test
    void duplicateResultColumnsAreRefusedByName() {
        // Before this, a duplicate output column surfaced only at CTAS time as a raw engine
        // error. The collision is case-insensitive, matching engine semantics.
        var ex = assertThrows(IllegalArgumentException.class, () -> DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.orders", "ref.places", "place_id", "id",
                List.of(new DimensionAggregationSqlBuilder.Projection("d.country", "id_country")),
                List.of(new DimensionAggregationSqlBuilder.Projection("SUM(f.qty)", "ID_COUNTRY")),
                "d.id"));
        org.junit.jupiter.api.Assertions.assertTrue(ex.getMessage().contains("ID_COUNTRY"),
                "names the colliding column: " + ex.getMessage());
    }

    // ── extra-table joins ────────────────────────────────────────────────

    @org.junit.jupiter.api.Test
    void extraJoinsHangOffTheBaseDimensionTable() {
        String sql = DimensionAggregationSqlBuilder.buildSelectSql(
                "sales.tbl_orders_halfyear", "sales.tbl_places", "place_id", "id",
                java.util.List.of(new DimensionAggregationSqlBuilder.ExtraJoin(
                        "sales.tbl_regions", "e0", "region_id", "id")),
                java.util.List.of(new DimensionAggregationSqlBuilder.Projection("d.country", "country"),
                        new DimensionAggregationSqlBuilder.Projection("e0.region_name", "id_region_name")),
                java.util.List.of(),
                null);
        org.junit.jupiter.api.Assertions.assertTrue(sql.contains(
                "LEFT JOIN sales.tbl_places d ON f.place_id = d.id"), sql);
        org.junit.jupiter.api.Assertions.assertTrue(sql.contains(
                "LEFT JOIN sales.tbl_regions e0 ON d.region_id = e0.id"), sql);
        org.junit.jupiter.api.Assertions.assertTrue(sql.contains(
                "GROUP BY d.country, e0.region_name"), sql);
    }

    @Test
    void theDerivedColumnNameDoesNotDependOnTheJvmsLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            DimensionMeasureRule rule = new DimensionMeasureRule(List.of("amount"), MeasureAggType.MIN, null, null);
            assertEquals("amount_min", DimensionAggregationSqlBuilder.ruleProjection(rule, "f").alias());
        } finally {
            Locale.setDefault(before);
        }
    }
}
