// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import java.util.List;

/**
 * The Spring profiles that mean production: the ONE copy of the names. Five guards each spelt
 * {@code Profiles.of("prod", "production")}, and one that forgot {@code production} would let a production start pass a
 * development opt-in. This module carries no Spring, so a caller judges each profile its own {@code Environment} runs with
 * {@link #isOne}, never with {@code acceptsProfiles}, which compares letter by letter and lets {@code PROD} pass.
 * A test of Iron-Flow's build refuses a literal copy anywhere else, and a caller that hands {@link #names()} to Spring alone.
 */
public final class ProductionProfiles {

    /** {@code prod}, the name the production overlays activate, and {@code production}, the one an operator may write. */
    public static final List<String> NAMES = List.of("prod", "production");

    /** The one name {@code application-prod.yml} belongs to: Spring reads that file under no other spelling and no other name. */
    public static final String OVERLAY = NAMES.getFirst();

    private ProductionProfiles() {
    }

    /** {@link #NAMES} as the arguments Spring's {@code Profiles.of(String...)} takes: a new array at every call. */
    public static String[] names() {
        return NAMES.toArray(String[]::new);
    }

    /** Whether {@code profile} is one of {@link #NAMES}, in any case and with spaces around it. */
    public static boolean isOne(String profile) {
        return NAMES.stream().anyMatch(name -> ProfileSpelling.same(name, profile));
    }
}
