// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** What declares a development start, and in which words a refusal says that nothing did. */
class DevelopmentProfileTest {

    private static final String[] NONE = {};
    private static final String[] SPRINGS_DEFAULT = {"default"};

    @Test
    void theNameDeclaresIt_aloneOrInAList_orAsTheDefaultWhileNoneIsActive() {
        assertThat(DevelopmentProfile.undeclared(new String[] {"dev"}, SPRINGS_DEFAULT)).isEmpty();
        assertThat(DevelopmentProfile.undeclared(new String[] {"local", "dev"}, SPRINGS_DEFAULT)).isEmpty();
        assertThat(DevelopmentProfile.undeclared(NONE, new String[] {"dev"})).isEmpty();
    }

    @Test
    void noProfile_anUnknownOne_andAnotherSpelling_doNot() {
        assertThat(DevelopmentProfile.undeclared(NONE, SPRINGS_DEFAULT)).contains("no profile is active");
        for (String profile : new String[] {"secrue", "secured", "Dev", "DEV", "development", "prod"}) {
            assertThat(DevelopmentProfile.undeclared(new String[] {profile}, new String[] {"dev"})).as(profile)
                    .contains("the running profiles are '" + profile + "'");
        }
    }

    @Test
    void aProductionProfileBesideIt_inAnySpelling_doesNot() {
        for (String production : new String[] {"prod", "PROD", "production", "Production"}) {
            assertThat(DevelopmentProfile.undeclared(new String[] {"dev", production}, SPRINGS_DEFAULT)).as(production)
                    .contains("the production profile '" + production + "' runs beside it");
        }
    }
}
