// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The ONE Spring profile that declares a development start. What only a developer may have, a server without sign-in or a start
 * without its secrets, hangs on it: declared, never the default. No profile, an unknown one ({@code secrue}), another spelling of it
 * ({@code Dev}) and a production profile beside it do not declare it.
 *
 * <p>This module carries no Spring, so a caller hands in its environment's active and default profiles.
 */
public final class DevelopmentProfile {

    /** The name, letter by letter: {@code application-dev.yml} is read under no other. */
    public static final String NAME = "dev";

    private DevelopmentProfile() {
    }

    /**
     * Why this start is no declared development start, in words for a refusal; empty when it is one. The default profiles count while none
     * is active, as they do for Spring. A profile's name is no secret: Boot logs it at every start.
     */
    public static Optional<String> undeclared(String[] active, String[] defaults) {
        String[] running = ProfileSpelling.running(active, defaults);
        if (Stream.of(running).anyMatch(NAME::equals)) {
            return Stream.of(running).filter(ProductionProfiles::isOne).findFirst()
                    .map(production -> "the production profile '" + production + "' runs beside it");
        }
        return Optional.of(active.length == 0 ? "no profile is active"
                : "the running profiles are " + Arrays.stream(active).map(name -> "'" + name + "'").collect(Collectors.joining(", ")));
    }
}
