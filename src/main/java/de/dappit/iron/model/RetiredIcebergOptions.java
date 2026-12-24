// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The per-target Iceberg write mode and force-append flag are RETIRED.
 * No writer read either one - the native writer appends or overwrites by the execution policy, and upsert, merge-on-read and
 * copy-on-write exist nowhere - so a target that saved {@code writeMode=upsert} still appended, and the page said otherwise.
 *
 * <p>This is the one place that says so, to every door that used to take one of the two: a REST body that still sends it
 * is refused by name ({@code @Null} with {@link #WRITE_MODE_RETIRED} or {@link #FORCE_APPEND_ONLY_RETIRED}), and a
 * deployment that still sets one of the settings is refused at boot by name (the guard in {@code iron-admin-lib}, which
 * reads {@link #SETTINGS}). A GraphQL client that still sends one gets the schema's own validation error, the fields being
 * gone from every input type. A stored Vault entry or registry row that still carries either key keeps loading: no reader
 * looks at the keys any more, so they are inert, never an error.
 *
 * <p>Six more per-target options are retired by
 * the same rule, because no writer reads them either - {@code primaryKey}, {@code sinkWriteMode}, {@code isExactlyOnce},
 * {@code commitCheckpointInterval}, {@code commitCheckpointSizeThresholdMb} and {@code commitRetryNum}. {@link #FIELDS} is
 * the one list of the eight REST and Vault names, each with the reason it is gone; no door keeps a list of its own.
 *
 * <p>The sink's batch time, {@code app.sink.batch-ms}
 * ({@code APP_SINK_BATCH_MS}), is retired by the same guard - it was bound and range-checked and read by nothing. {@link #SETTINGS}
 * is now a name-to-reason map, so each refusal says why THAT setting is gone.
 */
public final class RetiredIcebergOptions {

    /** The retired setting's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String WRITE_MODE = "writeMode";

    /** The retired flag's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String FORCE_APPEND_ONLY = "forceAppendOnly";

    /** The retired job option's JSON name: a key only an upsert would use, and there is no upsert. */
    public static final String PRIMARY_KEY = "primaryKey";

    /** The retired job option's JSON name: no writer has a merge-on-read or a copy-on-write mode. */
    public static final String SINK_WRITE_MODE = "sinkWriteMode";

    /** The retired option's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String IS_EXACTLY_ONCE = "isExactlyOnce";

    /** The retired option's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String COMMIT_CHECKPOINT_INTERVAL = "commitCheckpointInterval";

    /** The retired option's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB = "commitCheckpointSizeThresholdMb";

    /** The retired option's JSON name on a REST body and its key in a stored datasource entry. */
    public static final String COMMIT_RETRY_NUM = "commitRetryNum";

    /** Why the write mode, the force-append flag, the primary key and the sink write mode are gone, said the same way by every refusal. */
    public static final String REASON = "no writer reads it: the native writer appends or overwrites by the execution policy,"
            + " and upsert, merge-on-read and copy-on-write do not exist. Remove it.";

    /**
     * Why the four commit options are gone: the pull writer commits ONE snapshot per table at the end of a run (an overwrite is
     * idempotent; a re-run appends again whatever the option said), the sink commits per Pulsar batch with its watermark always
     * on, a file's size is the Native batch size on the Settings page, and Iceberg retries its own commits. A REST door answers this sentence as
     * its 400 message, so it names the sink's batch size in words and never the property key.
     */
    public static final String COMMIT_REASON = "no writer reads it: the pull writer commits one snapshot per table at the end of a run,"
            + " the sink commits per Pulsar batch (the sink's batch-size setting) with its watermark always on, a file's size is the Native"
            + " batch size on the Settings page, and Iceberg retries its own commits. Remove it.";

    /** The refusal of a REST body that still sends {@link #WRITE_MODE} (a constant: an annotation message is one). */
    public static final String WRITE_MODE_RETIRED = WRITE_MODE + " is retired: " + REASON;

    /** The refusal of a REST body that still sends {@link #FORCE_APPEND_ONLY} (a constant: an annotation message is one). */
    public static final String FORCE_APPEND_ONLY_RETIRED = FORCE_APPEND_ONLY + " is retired: " + REASON;

    /** The refusal of a body that still sends {@link #PRIMARY_KEY} (a constant: an annotation message is one). */
    public static final String PRIMARY_KEY_RETIRED = PRIMARY_KEY + " is retired: " + REASON;

    /** The refusal of a body that still sends {@link #SINK_WRITE_MODE} (a constant: an annotation message is one). */
    public static final String SINK_WRITE_MODE_RETIRED = SINK_WRITE_MODE + " is retired: " + REASON;

    /** The refusal of a body that still sends {@link #IS_EXACTLY_ONCE} (a constant: an annotation message is one). */
    public static final String IS_EXACTLY_ONCE_RETIRED = IS_EXACTLY_ONCE + " is retired: " + COMMIT_REASON;

    /** The refusal of a body that still sends {@link #COMMIT_CHECKPOINT_INTERVAL} (a constant: an annotation message is one). */
    public static final String COMMIT_CHECKPOINT_INTERVAL_RETIRED = COMMIT_CHECKPOINT_INTERVAL + " is retired: " + COMMIT_REASON;

    /** The refusal of a body that still sends {@link #COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB} (a constant: an annotation message is one). */
    public static final String COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB_RETIRED =
            COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB + " is retired: " + COMMIT_REASON;

    /** The refusal of a body that still sends {@link #COMMIT_RETRY_NUM} (a constant: an annotation message is one). */
    public static final String COMMIT_RETRY_NUM_RETIRED = COMMIT_RETRY_NUM + " is retired: " + COMMIT_REASON;

    /**
     * Every retired REST and Vault field name, in the order they were retired, with the reason it is gone. The web's
     * {@code iceberg-registration.ts} keeps the same pairs, word for word, and a test of Iron-Flow's build holds the two
     * the same.
     */
    public static final Map<String, String> FIELDS = fields();

    private static Map<String, String> fields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(WRITE_MODE, REASON);
        fields.put(FORCE_APPEND_ONLY, REASON);
        fields.put(PRIMARY_KEY, REASON);
        fields.put(SINK_WRITE_MODE, REASON);
        fields.put(IS_EXACTLY_ONCE, COMMIT_REASON);
        fields.put(COMMIT_CHECKPOINT_INTERVAL, COMMIT_REASON);
        fields.put(COMMIT_CHECKPOINT_SIZE_THRESHOLD_MB, COMMIT_REASON);
        fields.put(COMMIT_RETRY_NUM, COMMIT_REASON);
        return java.util.Collections.unmodifiableMap(fields);
    }

    /** The retired sink batch-time property: the Pulsar sink flushes by rows, and no code read this one. */
    public static final String SINK_BATCH_MS = "app.sink.batch-ms";

    /** The environment variable that was mapped onto {@link #SINK_BATCH_MS}. */
    public static final String SINK_BATCH_MS_ENV = "APP_SINK_BATCH_MS";

    /**
     * Why the sink batch time is gone: it was bound and range-checked but never read, so a deployment that set it saw no change.
     */
    public static final String SINK_BATCH_MS_REASON = "no consumer reads it: the sink listener takes the batch the Pulsar client hands it"
            + " and lands it in chunks of app.sink.batch-rows. Remove it.";

    /**
     * Every spelling a deployment could still set, each with the reason it is gone: the two write-mode properties a service read
     * ({@code application.yml}, a config server document, or the relaxed environment form
     * {@code APP_INGESTION_ICEBERG_WRITE_MODE}) and the two environment variables the open-source {@code application.yml} and
     * compose file mapped onto them, and the sink batch-time property in both spellings.
     */
    public static final Map<String, String> SETTINGS = settings();

    private static Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("app.ingestion.iceberg.write-mode", REASON);
        settings.put("app.ingestion.iceberg.force-append-only", REASON);
        settings.put("ICEBERG_WRITE_MODE", REASON);
        settings.put("ICEBERG_FORCE_APPEND_ONLY", REASON);
        settings.put(SINK_BATCH_MS, SINK_BATCH_MS_REASON);
        settings.put(SINK_BATCH_MS_ENV, SINK_BATCH_MS_REASON);
        return java.util.Collections.unmodifiableMap(settings);
    }

    private RetiredIcebergOptions() {
    }

    /** The {@link #SETTINGS} that {@code lookup} (a property or environment lookup) answers a non-blank value for. */
    public static List<String> setIn(Function<String, String> lookup) {
        return SETTINGS.keySet().stream().filter(name -> {
            String value = lookup.apply(name);
            return value != null && !value.isBlank();
        }).toList();
    }

    /**
     * What a boot says when {@code names} are still set: each one by name and why it is gone, the way a retired key has
     * refused boot since the StarRocks plaintext port ({@code TransferProperties}) - an ignored setting reads as
     * "configured" while the load goes somewhere else.
     */
    public static String refusal(List<String> names) {
        StringBuilder message = new StringBuilder(
                "Retired Iceberg and sink settings are still set; remove ")
                .append(names.size() == 1 ? "this setting" : "these settings")
                .append(" from the environment, the .env file or the configuration that sets ")
                .append(names.size() == 1 ? "it:" : "them:");
        for (String name : names) {
            String reason = SETTINGS.get(name);
            if (reason == null) {
                throw new IllegalArgumentException(name + " is not a retired Iceberg setting");
            }
            message.append("\n  ").append(name).append(" is retired: ").append(reason);
        }
        return message.toString();
    }

    /** What a body that still sends {@code name} is told: the field, that it is retired, and why (a name not in {@link #FIELDS} is a caller's bug). */
    public static String refusalOf(String name) {
        String reason = FIELDS.get(name);
        if (reason == null) {
            throw new IllegalArgumentException(name + " is not a retired Iceberg option");
        }
        return name + " is retired: " + reason;
    }

    /**
     * The refusal for a REST door that maps its body by hand (the catalog service's two Iceberg doors): a body that still
     * sends a retired field is a client error naming each one sent, in the same words as the {@code @Null} markers on the other
     * doors. A non-blank value is "sent"; Jackson drops a property no component carries, so the door keeps the components only
     * to see them. A key that is not in {@link #FIELDS} is not judged here.
     *
     * @param valueByName what the body carried for each retired field, null when it carried none
     * @throws IllegalArgumentException naming each retired field the body sent
     */
    public static void refuseIfSent(Map<String, String> valueByName) {
        List<String> sent = new ArrayList<>();
        for (String name : FIELDS.keySet()) {
            String value = valueByName.get(name);
            if (value != null && !value.isBlank()) {
                sent.add(refusalOf(name));
            }
        }
        if (!sent.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", sent));
        }
    }

    /**
     * Refuses by name when any of {@link #SETTINGS} is still set.
     *
     * @throws IllegalStateException naming each setting that is set
     */
    public static void refuseIfSet(Function<String, String> lookup) {
        List<String> set = setIn(lookup);
        if (!set.isEmpty()) {
            throw new IllegalStateException(refusal(set));
        }
    }
}
