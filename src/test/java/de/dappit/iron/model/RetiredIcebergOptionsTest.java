// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What a retired Iceberg write setting is told, by name, whichever door it comes in at. The boot refusal is the
 * same words for the property, its relaxed environment form and the two bare environment variables.
 *
 * <p>Six more per-target options are retired the same way - {@code primaryKey},
 * {@code sinkWriteMode}, {@code isExactlyOnce}, {@code commitCheckpointInterval}, {@code commitCheckpointSizeThresholdMb} and
 * {@code commitRetryNum} - one list, one reason per name, one refusal.
 */
class RetiredIcebergOptionsTest {

    /** The bare environment variable that set the write mode. */
    private static final String WRITE_MODE_ENV = "ICEBERG_WRITE_MODE";

    /** The bare environment variable that set the force-append flag. */
    private static final String FORCE_APPEND_ONLY_ENV = "ICEBERG_FORCE_APPEND_ONLY";

    private static java.util.function.Function<String, String> environment(Map<String, String> set) {
        return set::get;
    }

    @Test
    void nothingSetBootsCleanly() {
        assertThatCode(() -> RetiredIcebergOptions.refuseIfSet(environment(Map.of()))).doesNotThrowAnyException();
        assertThatCode(() -> RetiredIcebergOptions.refuseIfSet(environment(Map.of("app.ingestion.iceberg.enabled", "true"))))
                .as("a neighbouring key is not a retired one").doesNotThrowAnyException();
    }

    @Test
    void eachRetiredSettingIsRefusedByNameWithItsOwnReason() {
        assertThat(RetiredIcebergOptions.SETTINGS.keySet()).containsExactly("app.ingestion.iceberg.write-mode",
                "app.ingestion.iceberg.force-append-only", WRITE_MODE_ENV, FORCE_APPEND_ONLY_ENV,
                "app.sink.batch-ms", "APP_SINK_BATCH_MS");
        for (Map.Entry<String, String> setting : RetiredIcebergOptions.SETTINGS.entrySet()) {
            assertThatThrownBy(() -> RetiredIcebergOptions.refuseIfSet(environment(Map.of(setting.getKey(), "append-only"))))
                    .as(setting.getKey()).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(setting.getKey() + " is retired: " + setting.getValue())
                    .hasMessageContaining("Remove it");
        }
    }

    /** The sink batch time was bound and range-checked and read by nothing; either spelling is refused by name. */
    @Test
    void theRetiredSinkBatchTimeIsRefusedInBothSpellingsWithItsOwnReason_notTheWriteModeOne() {
        for (String spelling : List.of("app.sink.batch-ms", "APP_SINK_BATCH_MS")) {
            assertThatThrownBy(() -> RetiredIcebergOptions.refuseIfSet(environment(Map.of(spelling, "5000"))))
                    .as(spelling).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(spelling + " is retired: no consumer reads it")
                    .hasMessageContaining("app.sink.batch-rows")
                    .hasMessageNotContaining("upsert, merge-on-read");
        }
        assertThat(RetiredIcebergOptions.SINK_BATCH_MS).isEqualTo("app.sink.batch-ms");
        assertThat(RetiredIcebergOptions.SINK_BATCH_MS_ENV).isEqualTo("APP_SINK_BATCH_MS");
    }

    @Test
    void aRefusalNamesEverySettingThatIsSetWithTheReasonOfEach_awriteModeAndASinkBatchTimeTogether() {
        assertThatThrownBy(() -> RetiredIcebergOptions.refuseIfSet(
                environment(Map.of(WRITE_MODE_ENV, "upsert", "APP_SINK_BATCH_MS", "5000"))))
                .hasMessageContaining(WRITE_MODE_ENV + " is retired: " + RetiredIcebergOptions.REASON)
                .hasMessageContaining("APP_SINK_BATCH_MS is retired: " + RetiredIcebergOptions.SINK_BATCH_MS_REASON);
    }

    @Test
    void aNameThatIsNotARetiredSettingIsACallersBug_neverARefusalWithAGuessedReason() {
        assertThatThrownBy(() -> RetiredIcebergOptions.refusal(List.of("app.sink.batch-rows")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.sink.batch-rows");
    }

    @Test
    void everySettingThatIsSetIsNamedAndNoneThatIsNot() {
        assertThatThrownBy(() -> RetiredIcebergOptions.refuseIfSet(
                environment(Map.of(WRITE_MODE_ENV, "upsert", FORCE_APPEND_ONLY_ENV, "false"))))
                .hasMessageContaining(WRITE_MODE_ENV + " is retired")
                .hasMessageContaining(FORCE_APPEND_ONLY_ENV + " is retired")
                .hasMessageNotContaining("app.ingestion.iceberg.write-mode");
    }

    /** Compose forwards the two names with an empty default so a stale .env reaches the guard: empty is not set. */
    @Test
    void anEmptyOrBlankValueIsNotASetting() {
        assertThat(RetiredIcebergOptions.setIn(environment(Map.of(WRITE_MODE_ENV, "", FORCE_APPEND_ONLY_ENV, "  "))))
                .isEmpty();
    }

    @Test
    void theRestRefusalsNameTheFieldAndTheReason() {
        assertThat(RetiredIcebergOptions.WRITE_MODE_RETIRED)
                .startsWith("writeMode is retired: no writer reads it").endsWith("Remove it.");
        assertThat(RetiredIcebergOptions.FORCE_APPEND_ONLY_RETIRED)
                .startsWith("forceAppendOnly is retired: no writer reads it").endsWith("Remove it.");
    }

    // ---- the six more retired options ---------------------------------------------------------------------

    private static final List<String> RETIRED_FIELDS = List.of("writeMode", "forceAppendOnly", "primaryKey", "sinkWriteMode",
            "isExactlyOnce", "commitCheckpointInterval", "commitCheckpointSizeThresholdMb", "commitRetryNum");

    @Test
    void theRetiredRestFieldsAreTheEightNamedHereEachWithItsReason() {
        assertThat(RetiredIcebergOptions.FIELDS.keySet()).containsExactlyElementsOf(RETIRED_FIELDS);
        for (String name : RETIRED_FIELDS) {
            assertThat(RetiredIcebergOptions.FIELDS.get(name)).as(name).startsWith("no writer reads it: ").endsWith("Remove it.");
            assertThat(RetiredIcebergOptions.refusalOf(name)).isEqualTo(name + " is retired: " + RetiredIcebergOptions.FIELDS.get(name));
        }
        assertThat(RetiredIcebergOptions.FIELDS.get("isExactlyOnce"))
                .as("the commit options say what really commits: one snapshot per table per run, the sink per batch")
                .contains("one snapshot per table at the end of a run").contains("the sink's batch-size setting").contains("a file's size is the Native batch size on the Settings page")
                .as("a refusal a REST door answers says the sink's batch size in words, never the property key")
                .doesNotContain("app.sink.batch-rows").doesNotContain("nativeBatchSize");
        assertThat(RetiredIcebergOptions.FIELDS.get("primaryKey")).as("a key only an upsert would use")
                .contains("upsert, merge-on-read and copy-on-write do not exist");
        assertThat(RetiredIcebergOptions.FIELDS.get("sinkWriteMode")).contains("merge-on-read and copy-on-write do not exist");
    }

    @Test
    void theAnnotationMessagesAreTheSameWordsAsTheRefusal() {
        assertThat(RetiredIcebergOptions.PRIMARY_KEY_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("primaryKey"));
        assertThat(RetiredIcebergOptions.SINK_WRITE_MODE_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("sinkWriteMode"));
        assertThat(RetiredIcebergOptions.IS_EXACTLY_ONCE_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("isExactlyOnce"));
        assertThat(RetiredIcebergOptions.COMMIT_CHECKPOINT_INTERVAL_RETIRED)
                .isEqualTo(RetiredIcebergOptions.refusalOf("commitCheckpointInterval"));
        assertThat(RetiredIcebergOptions.COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB_RETIRED)
                .isEqualTo(RetiredIcebergOptions.refusalOf("commitCheckpointSizeThresholdMb"));
        assertThat(RetiredIcebergOptions.COMMIT_RETRY_NUM_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("commitRetryNum"));
        assertThat(RetiredIcebergOptions.WRITE_MODE_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("writeMode"));
        assertThat(RetiredIcebergOptions.FORCE_APPEND_ONLY_RETIRED).isEqualTo(RetiredIcebergOptions.refusalOf("forceAppendOnly"));
    }

    @Test
    void aDoorThatMapsItsBodyByHandNamesEveryRetiredFieldSentAndNoOther() {
        Map<String, String> body = new LinkedHashMap<>();
        for (String name : RETIRED_FIELDS) {
            body.put(name, null);
        }
        assertThatCode(() -> RetiredIcebergOptions.refuseIfSent(body)).as("none sent").doesNotThrowAnyException();

        body.put("isExactlyOnce", "true");
        body.put("commitRetryNum", "3");
        body.put("primaryKey", "id");
        body.put("commitCheckpointInterval", "  ");
        assertThatThrownBy(() -> RetiredIcebergOptions.refuseIfSent(body)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RetiredIcebergOptions.IS_EXACTLY_ONCE_RETIRED)
                .hasMessageContaining(RetiredIcebergOptions.COMMIT_RETRY_NUM_RETIRED)
                .hasMessageContaining(RetiredIcebergOptions.PRIMARY_KEY_RETIRED)
                .hasMessageNotContaining("commitCheckpointInterval is retired")
                .hasMessageNotContaining("writeMode is retired");
    }

    @Test
    void aFieldThatIsNotRetiredIsNotNamedByTheDoorsRefusal() {
        Map<String, String> body = new HashMap<>();
        body.put("partitionBy", "day(created_at)");
        body.put("createTableIfNotExists", "true");
        assertThatCode(() -> RetiredIcebergOptions.refuseIfSent(body)).doesNotThrowAnyException();
    }
}
