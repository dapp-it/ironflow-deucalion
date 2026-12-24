// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * A job's target options as its row holds them ({@code jobs.ingestion_jobs.target_options}, a TEXT column with JSON), so
 * that every relaunch writes with the options the job was launched with. The column is read and written through this class alone.
 */
public final class StoredTargetOptions {

    /** Strict: a field this version does not know, or a value of another type, is unreadable, never skipped or guessed. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .serializationInclusion(JsonInclude.Include.NON_NULL)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    private StoredTargetOptions() {
    }

    /** The persisted form; {@code null} for a job launched without target options. */
    public static String toJson(IngestionStartRequest.TargetOptions options) {
        if (options == null) {
            return null;
        }
        try {
            return JSON.writeValueAsString(options);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the target options cannot be written: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * Reads the persisted form. {@code null}, the value of every job launched without options and of every row older than
     * the column, answers {@code null}: the defaults.
     *
     * @throws IllegalStateException when a stored value cannot be read, or names what no write could take. Never the
     *         defaults: the row says that the job was launched with options of its own
     */
    public static IngestionStartRequest.TargetOptions fromJson(String json) {
        if (json == null) {
            return null;
        }
        try {
            IngestionStartRequest.TargetOptions options = JSON.readValue(json, IngestionStartRequest.TargetOptions.class);
            if (options == null) {
                throw new IllegalStateException("the stored target options cannot be read: they are the JSON value null");
            }
            options.requireValid();
            return options;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the stored target options cannot be read: " + e.getOriginalMessage(), e);
        } catch (RequestRefusedException e) {
            throw new IllegalStateException("the stored target options cannot be read: " + e.getMessage(), e);
        }
    }
}
