// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import java.time.Duration;

/**
 * The mesh's ONE bound check for a tuning value: a cap, a timeout, a batch size or a retry count.
 *
 * <p>A tuning value used to be an inline {@code @Value("${key:default}")} or a compiled constant: a mistyped
 * {@code 0} or a {@code -1} reached the code unchecked, and a cap with no upper bound let one deployment's
 * typo exhaust memory. Every tuning value is now declared with its bounds where it is bound, and a value
 * outside them fails the bean's construction, so the service refuses to start and the message names the key,
 * the value and the allowed range. It is plain Java (no validator on the classpath is needed), so a service
 * that does not carry {@code spring-boot-starter-validation} still refuses, instead of silently binding.
 */
public final class Tuning {

    private Tuning() {
    }

    /** {@code value}, or an {@link IllegalArgumentException} naming {@code key} when it is outside {@code [min, max]}. */
    public static int intBetween(String key, int value, int min, int max) {
        return (int) longBetween(key, value, min, max);
    }

    /** {@code value}, or an {@link IllegalArgumentException} naming {@code key} when it is outside {@code [min, max]}. */
    public static long longBetween(String key, long value, long min, long max) {
        if (min > max) {
            throw new IllegalArgumentException("tuning bounds for " + key + " are inconsistent: min " + min
                    + " is above max " + max);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " = " + value + " is outside the allowed range [" + min
                    + ", " + max + "]");
        }
        return value;
    }

    /** The value as a {@link Duration} of whole seconds, bounded like {@link #longBetween}. */
    public static Duration secondsBetween(String key, long seconds, long minSeconds, long maxSeconds) {
        return Duration.ofSeconds(longBetween(key, seconds, minSeconds, maxSeconds));
    }

    /** The value as a {@link Duration} of milliseconds, bounded like {@link #longBetween}. */
    public static Duration millisBetween(String key, long millis, long minMillis, long maxMillis) {
        return Duration.ofMillis(longBetween(key, millis, minMillis, maxMillis));
    }
}
