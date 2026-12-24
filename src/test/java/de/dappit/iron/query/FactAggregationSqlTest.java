// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.ExtraJoin;
import de.dappit.iron.query.DimensionAggregationSqlBuilder.Projection;
import de.dappit.iron.util.SqlDialect;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The GROUP BY renderer every aggregation calls: over ONE relation — a denormalised fact's
 * pre-aggregation, composed the way a caller outside the aggregation service composes it — and over a fact with its
 * LEFT JOINs, as the dimension and time aggregations render theirs.
 */
class FactAggregationSqlTest {

    private static final SqlDialect SR = SqlDialect.STARROCKS;

    private static Projection column(String name) {
        return new Projection(SR.quoteIdentifier(name), SR.quoteIdentifier(name));
    }

    private static Projection measure(MeasureAggType type, String column, String alias) {
        return new Projection(DimensionAggregationSqlBuilder.aggregate(type, SR.quoteIdentifier(column), SR),
                SR.quoteIdentifier(alias));
    }

    @Test
    void aDenormalisedFactIsGroupedByItsOwnColumns_noJoin() {
        String sql = FactAggregationSql.select(SR.qualified("demo", "taxi_trips"),
                List.of(column("borough"), column("zone")),
                List.of(measure(MeasureAggType.COUNT_STAR, "fare", "trips"),
                        measure(MeasureAggType.SUM, "fare", "fare_sum"),
                        measure(MeasureAggType.MAX, "tip", "tip_max")),
                null);

        assertThat(sql).isEqualTo("SELECT `borough` AS `borough`, `zone` AS `zone`, COUNT(*) AS `trips`,"
                + " SUM(`fare`) AS `fare_sum`, MAX(`tip`) AS `tip_max`"
                + " FROM `demo`.`taxi_trips` GROUP BY `borough`, `zone`");
    }

    @Test
    void theWhereIsEmittedAsGiven_betweenTheRelationAndTheGroupBy() {
        String sql = FactAggregationSql.select(SR.qualified("demo", "taxi_trips"), List.of(column("borough")),
                List.of(measure(MeasureAggType.SUM, "fare", "fare")), "`payment` = 1");

        assertThat(sql).isEqualTo("SELECT `borough` AS `borough`, SUM(`fare`) AS `fare`"
                + " FROM `demo`.`taxi_trips` WHERE `payment` = 1 GROUP BY `borough`");
        assertThat(FactAggregationSql.select("t", List.of(new Projection("a", null)), List.of(), "  "))
                .as("a blank where is no WHERE; a projection without an alias is its bare expression")
                .isEqualTo("SELECT a FROM t GROUP BY a");
    }

    @Test
    void measuresMayBeAbsent_aDistinctGrain() {
        assertThat(FactAggregationSql.select(SR.qualified("demo", "taxi_trips"), List.of(column("zone")), null,
                null)).isEqualTo("SELECT `zone` AS `zone` FROM `demo`.`taxi_trips` GROUP BY `zone`");
    }

    @Test
    void aGroupByNeedsARelationAndAGroupKey() {
        assertThatThrownBy(() -> FactAggregationSql.select(" ", List.of(column("zone")), List.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("relation");
        assertThatThrownBy(() -> FactAggregationSql.select("t", List.of(), List.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("group key");
        assertThatThrownBy(() -> FactAggregationSql.select("t", null, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("group key");
        assertThatThrownBy(() -> FactAggregationSql.select("t", List.of(new Projection(" ", "x")), List.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("expression");
        assertThatThrownBy(() -> FactAggregationSql.count("", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("relation");
    }

    @Test
    void joinedRendersTheFactAndItsLeftJoinsAsTheOneRelationTheGroupByReads() {
        String relation = FactAggregationSql.joined("sales.orders", "f", List.of(
                new ExtraJoin("ref.places", "d", "place_id", "id", "f"),
                new ExtraJoin("ref.regions", "e0", "region_id", "id"),
                new ExtraJoin("ref.zones", "e1", "zone_id", "id", "e0")));

        assertThat(relation).isEqualTo("sales.orders f"
                + " LEFT JOIN ref.places d ON f.place_id = d.id"
                + " LEFT JOIN ref.regions e0 ON d.region_id = e0.id"
                + " LEFT JOIN ref.zones e1 ON e0.zone_id = e1.id");
        assertThat(FactAggregationSql.select(relation, List.of(new Projection("d.country", "id_country")),
                List.of(new Projection("SUM(f.amount)", "amount")), "d.id IS NOT NULL"))
                .isEqualTo("SELECT d.country AS id_country, SUM(f.amount) AS amount FROM " + relation
                        + " WHERE d.id IS NOT NULL GROUP BY d.country");
        assertThat(FactAggregationSql.joined("sales.orders", "s", List.of())).isEqualTo("sales.orders s");
    }

    @Test
    void countReadsTheSameRowsTheGroupByGroups() {
        assertThat(FactAggregationSql.count(SR.qualified("demo", "taxi_trips"), "`payment` = 1"))
                .isEqualTo("SELECT COUNT(*) FROM `demo`.`taxi_trips` WHERE `payment` = 1");
        assertThat(FactAggregationSql.count("sales.orders s", null)).isEqualTo("SELECT COUNT(*) FROM sales.orders s");
    }

    @Test
    void totalsAreTheRowCountThenEachExpressionOverAllRows_noGroupBy_noAliases() {
        // A build's verification — the build's measures over the source rows it read, by position
        assertThat(FactAggregationSql.totals("sales.orders s LEFT JOIN ref.td td ON s.ts = td.id",
                List.of(measure(MeasureAggType.SUM, "amount", "amount"), new Projection("MIN(s.`price`)", "price")),
                "td.`id_month` IS NOT NULL"))
                .isEqualTo("SELECT COUNT(*), SUM(`amount`), MIN(s.`price`) FROM sales.orders s LEFT JOIN ref.td td"
                        + " ON s.ts = td.id WHERE td.`id_month` IS NOT NULL");
        assertThat(FactAggregationSql.totals(SR.qualified("demo", "t__build"), List.of(), null))
                .as("no measure re-aggregates: the row count alone")
                .isEqualTo("SELECT COUNT(*) FROM `demo`.`t__build`");
        assertThatThrownBy(() -> FactAggregationSql.totals("", List.of(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("relation");
        assertThatThrownBy(() -> FactAggregationSql.totals("t", List.of(new Projection(" ", "x")), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("expression");
    }
}
