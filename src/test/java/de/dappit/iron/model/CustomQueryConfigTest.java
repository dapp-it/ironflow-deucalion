// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.dappit.iron.model.CustomQueryConfig.DiscoverTable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A saved query with a gap in it is refused by a sentence that names the place, and never a value. */
class CustomQueryConfigTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void aPlaceholderWithoutAValueIsNamedAndTheOtherValuesAreNot() {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("region", "hidden_value");
        placeholders.put("source_schema", null);

        var refused = assertThrows(IllegalArgumentException.class,
                () -> new CustomQueryConfig("daily", "SELECT 1", List.of(), placeholders));

        assertEquals("custom query 'daily': placeholder 'source_schema' has no value", refused.getMessage());
    }

    @Test
    void aPlaceholderWithoutANameIsRefusedAndItsValueIsNotPrinted() {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put(null, "hidden_value");

        var refused = assertThrows(IllegalArgumentException.class,
                () -> new CustomQueryConfig("daily", "SELECT 1", List.of(), placeholders));

        assertEquals("custom query 'daily': a placeholder has no name", refused.getMessage());
    }

    @Test
    void anEmptyPlaceInTheListsIsNamed() {
        var noTable = assertThrows(IllegalArgumentException.class, () -> new CustomQueryConfig("daily", "SELECT 1",
                Arrays.asList(new DiscoverTable("orders", null), null), Map.of()));
        assertEquals("custom query 'daily': discoverTables[1] is null", noTable.getMessage());

        var noColumn = assertThrows(IllegalArgumentException.class,
                () -> new DiscoverTable("orders", Arrays.asList("id", "day", null)));
        assertEquals("discover table 'orders': requiredColumns[2] is null", noColumn.getMessage());
    }

    @Test
    void theSentenceReachesWhoeverReadsTheSavedJson() {
        var refused = assertThrows(JsonMappingException.class, () -> JSON.readValue(
                "{\"name\":\"daily\",\"placeholders\":{\"source_schema\":null}}", CustomQueryConfig.class));

        assertTrue(refused.getMessage().contains("custom query 'daily': placeholder 'source_schema' has no value"),
                refused.getMessage());
    }

    @Test
    void aQueryWithoutPlaceholdersOrTablesHasNoneAndAWholeOneKeepsItsOwnCopy() throws Exception {
        var bare = JSON.readValue("{\"name\":\"daily\",\"sqlTemplate\":\"SELECT 1\"}", CustomQueryConfig.class);
        assertEquals(Map.of(), bare.placeholders());
        assertEquals(List.of(), bare.discoverTables());

        Map<String, String> placeholders = new HashMap<>(Map.of("region", "north"));
        List<DiscoverTable> tables = new ArrayList<>(List.of(new DiscoverTable("orders", List.of("id"))));
        var whole = new CustomQueryConfig("daily", "SELECT 1", tables, placeholders);
        placeholders.put("region", "south");
        tables.clear();
        assertEquals(Map.of("region", "north"), whole.placeholders());
        assertEquals(List.of(new DiscoverTable("orders", List.of("id"))), whole.discoverTables());
        assertThrows(UnsupportedOperationException.class, () -> whole.placeholders().put("a", "b"));
        assertThrows(UnsupportedOperationException.class, () -> whole.discoverTables().clear());
    }
}
