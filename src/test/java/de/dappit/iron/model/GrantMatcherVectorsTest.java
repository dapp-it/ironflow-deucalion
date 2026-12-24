// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * EVERY vector of {@code de/dappit/iron/model/grant-vectors.json} on {@link GrantMatcher} —
 * the same file programs in Java, Python and TypeScript replay.
 */
class GrantMatcherVectorsTest {

    static final JsonNode VECTORS = read();

    static JsonNode read() {
        try (InputStream in = GrantMatcher.class.getResourceAsStream("grant-vectors.json")) {
            return new ObjectMapper().readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("grant-vectors.json is unreadable", e);
        }
    }

    static List<String> list(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(v -> out.add(v.asText()));
        return out;
    }

    static Stream<Arguments> section(String name) {
        List<Arguments> out = new ArrayList<>();
        VECTORS.get(name).forEach(v -> out.add(Arguments.of(v.has("about") ? v.get("about").asText()
                : v.get("value").asText(), v)));
        return out.stream();
    }

    static Stream<Arguments> can() {
        return section("can");
    }

    static Stream<Arguments> covers() {
        return section("covers");
    }

    static Stream<Arguments> grantShaped() {
        return section("grantShaped");
    }

    @Test
    void theVectorsAreNotEmpty() {
        assertThat(VECTORS.get("can").size()).isGreaterThan(10);
        assertThat(VECTORS.get("covers").size()).isGreaterThan(5);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("can")
    void can(String about, JsonNode v) {
        assertThat(GrantMatcher.can(list(v.get("grants")), list(v.get("roles")), v.get("type").asText(),
                v.get("id").asText(), v.get("action").asText())).as(about).isEqualTo(v.get("expect").asBoolean());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("covers")
    void covers(String about, JsonNode v) {
        assertThat(GrantMatcher.covers(list(v.get("grants")), list(v.get("roles")), v.get("wanted").asText()))
                .as(about).isEqualTo(v.get("expect").asBoolean());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("grantShaped")
    void grantShaped(String value, JsonNode v) {
        assertThat(GrantMatcher.isGrantShaped(value)).isEqualTo(v.get("expect").asBoolean());
    }
}
