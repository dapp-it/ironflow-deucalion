// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

/**
 * The ONE place every JVM S3 client of Iron-Flow is told never to send a payload trailer.
 *
 * <p>Open-source MinIO ended at the release this stack builds, and its unauthenticated object write through the
 * {@code STREAMING-UNSIGNED-PAYLOAD-TRAILER} upload path (CVE-2026-41145 / GHSA-hv4r-mvr4-25vw) is fixed only in the
 * proprietary AIStor build. Iron-Flow's proxy in front of it refuses that request; since AWS SDK v2.30 the SDK
 * sends exactly that request by default over TLS (a CRC32 checksum as a trailer), so a client that is not told
 * otherwise is refused by our own guard. {@code WHEN_REQUIRED} sends a checksum only where S3 demands one.
 *
 * <p>The SDK reads its setting from, in order: the client builder, the {@code aws.requestChecksumCalculation} /
 * {@code aws.responseChecksumValidation} system properties, the environment, the profile. A JVM-wide property is the
 * only setting that also reaches the clients a library builds for itself (Iceberg's {@code S3FileIO} builds its own and
 * exposes no such option), so this class sets the properties, once, before the first client is built; callers invoke
 * {@link #requireChecksumOnlyWhenRequired()} from a static initialiser of the class that builds clients. It is
 * <b>forced</b>, not defaulted: a deployment that sets {@code when_supported} in the environment would otherwise turn
 * the trailer back on without anything failing until the proxy answered 403.
 *
 * <p>Held per client by a test of Iron-Flow's build: a capturing endpoint asserts the request headers.
 */
public final class S3WireSafety {

    /** The SDK's system property for the request side (a trailer is a REQUEST checksum). */
    public static final String REQUEST_CHECKSUM_PROPERTY = "aws.requestChecksumCalculation";
    /** The SDK's system property for the response side. */
    public static final String RESPONSE_CHECKSUM_PROPERTY = "aws.responseChecksumValidation";
    /** The value of both: a checksum only where the operation requires one. */
    public static final String WHEN_REQUIRED = "when_required";

    private S3WireSafety() {
    }

    /** Idempotent and cheap; safe to call from several static initialisers. */
    public static void requireChecksumOnlyWhenRequired() {
        System.setProperty(REQUEST_CHECKSUM_PROPERTY, WHEN_REQUIRED);
        System.setProperty(RESPONSE_CHECKSUM_PROPERTY, WHEN_REQUIRED);
    }
}
