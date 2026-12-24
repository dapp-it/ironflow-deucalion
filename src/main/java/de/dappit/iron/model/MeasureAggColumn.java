// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Per-measure-column aggregation configuration.
 *
 * <p>{@code dimensions} is the user-configured set of aggregate-by dimensions for the
 * column (existing semantics, e.g. {@code region}, {@code day}). {@code aggType} is the
 * aggregator function applied to the measure value itself; when {@code null} the backend
 * resolves it at job time from the source column data type.
 *
 * <p>For Jackson/JSONB backward compatibility this type also deserializes from the legacy
 * bare-array form (a JSON array of dimension names), interpreting it as
 * {@code {dimensions: [...], aggType: null}}. This lets existing
 * {@code jobs.app_settings} rows continue to load unchanged.
 */
@JsonDeserialize(using = MeasureAggColumn.Deserializer.class)
public record MeasureAggColumn(Set<String> dimensions, MeasureAggType aggType) {

    public MeasureAggColumn {
        dimensions = dimensions == null
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(dimensions));
    }

    @JsonCreator
    public static MeasureAggColumn of(
            @JsonProperty("dimensions") Set<String> dimensions,
            @JsonProperty("aggType") String aggType) {
        return new MeasureAggColumn(dimensions, MeasureAggType.require(aggType).orElse(null));
    }

    public static MeasureAggColumn ofDimensions(Set<String> dimensions) {
        return new MeasureAggColumn(dimensions, null);
    }

    /** Custom deserializer accepting both legacy bare-array form and the new object form. */
    public static final class Deserializer extends JsonDeserializer<MeasureAggColumn> {
        @Override
        public MeasureAggColumn deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonToken t = p.currentToken();
            if (t == JsonToken.START_ARRAY) {
                // Legacy form: ["dim1", "dim2"]
                Set<String> dims = new LinkedHashSet<>();
                while (p.nextToken() != JsonToken.END_ARRAY) {
                    dims.add(p.getValueAsString());
                }
                return new MeasureAggColumn(dims, null);
            }
            if (t == JsonToken.START_OBJECT) {
                Set<String> dims = new LinkedHashSet<>();
                MeasureAggType aggType = null;
                while (p.nextToken() != JsonToken.END_OBJECT) {
                    String field = p.currentName();
                    p.nextToken();
                    if ("dimensions".equals(field)) {
                        if (p.currentToken() == JsonToken.START_ARRAY) {
                            while (p.nextToken() != JsonToken.END_ARRAY) {
                                dims.add(p.getValueAsString());
                            }
                        }
                    } else if ("aggType".equals(field)) {
                        if (p.currentToken() != JsonToken.VALUE_NULL) {
                            aggType = MeasureAggType.require(p.getValueAsString()).orElse(null);
                        }
                    } else {
                        p.skipChildren();
                    }
                }
                return new MeasureAggColumn(dims, aggType);
            }
            if (t == JsonToken.VALUE_NULL) {
                return new MeasureAggColumn(Set.of(), null);
            }
            return (MeasureAggColumn) ctx.handleUnexpectedToken(MeasureAggColumn.class, p);
        }
    }
}
