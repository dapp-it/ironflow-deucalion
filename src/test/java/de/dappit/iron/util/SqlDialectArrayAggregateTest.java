// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The list aggregate is spelled per dialect in ONE place; only genuine MySQL leaves ARRAY_AGG. */
class SqlDialectArrayAggregateTest {

    @Test
    void everyDialectButGenuineMySqlKeepsArrayAgg() {
        for (SqlDialect d : new SqlDialect[] {SqlDialect.POSTGRES, SqlDialect.STARROCKS, SqlDialect.UNKNOWN}) {
            assertEquals("ARRAY_AGG(s.x)", d.arrayAggregate("s.x", false), d.name());
            assertEquals("ARRAY_AGG(DISTINCT s.x)", d.arrayAggregate("s.x", true), d.name());
        }
    }

    @Test
    void genuineMySqlGetsJsonArrays() {
        assertEquals("JSON_ARRAYAGG(s.x)", SqlDialect.MYSQL_FAMILY.arrayAggregate("s.x", false));
        String distinct = SqlDialect.MYSQL_FAMILY.arrayAggregate("s.x", true);
        assertTrue(distinct.contains("GROUP_CONCAT(DISTINCT") && distinct.endsWith("AS JSON)"), distinct);
    }
}
