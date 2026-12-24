// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The ONE judgement of a Spring profile written in another spelling. Spring compares profile names letter by letter, and what
 * hangs on a profile ({@code @Profile}, {@code acceptsProfiles}, {@code application-<profile>.yml}) is silently absent under
 * {@code Secure} where {@code secure} was meant: an application then ran its open mode, without sign-in. Such a start is refused by name,
 * never taken as the profile: its configuration file would still not be read, so the application would be half of what was asked for.
 *
 * <p>This module carries no Spring, so a caller hands in its environment's active and default profiles.
 * A test of Iron-Flow's build names each place that asks Spring about a profile, and the guard that covers it.
 */
public final class ProfileSpelling {

    private ProfileSpelling() {
    }

    /** Whether {@code profile} is {@code name} in any case and with blanks around it. */
    public static boolean same(String name, String profile) {
        return name.equalsIgnoreCase(profile.strip());
    }

    /**
     * The profile that runs in place of {@code name}: another spelling of it, while {@code name} itself does not run. Empty when
     * {@code name} runs, or when no profile resembles it. The default profiles count while none is active, as they do for Spring.
     */
    public static Optional<String> misspelt(String name, String[] active, String[] defaults) {
        return misspelt(name, profile -> same(name, profile), active, defaults);
    }

    /** {@link #misspelt(String, String[], String[])} for a profile with more than one name: {@code means} says which mean it. */
    public static Optional<String> misspelt(String name, Predicate<String> means, String[] active, String[] defaults) {
        String[] running = running(active, defaults);
        return Stream.of(running).anyMatch(name::equals) ? Optional.empty() : Stream.of(running).filter(means).findFirst();
    }

    /** The profiles that run: the default ones while none is active. */
    static String[] running(String[] active, String[] defaults) {
        return active.length == 0 ? defaults : active;
    }
}
