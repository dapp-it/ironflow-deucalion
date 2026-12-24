// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** What counts as another spelling of a profile, and when it is one that runs in its place. */
class ProfileSpellingTest {

    private static final String[] NONE = {};
    private static final String[] SPRINGS_DEFAULT = {"default"};

    @Test
    void anotherCaseOrBlanksAroundIt_isAnotherSpelling() {
        for (String profile : new String[] {"Secure", "SECURE", "sEcure", " secure", "secure ", "\tSecure\n"}) {
            assertThat(ProfileSpelling.misspelt("secure", new String[] {"dev", profile}, SPRINGS_DEFAULT)).as("[%s]", profile)
                    .contains(profile);
        }
    }

    @Test
    void theNameItself_anotherName_andNoProfile_areNone() {
        for (String[] active : new String[][] {{"secure"}, {"dev", "secure"}, {"Secure", "secure"}, {"insecure"}, {"secured"}, {"dev"},
                NONE}) {
            assertThat(ProfileSpelling.misspelt("secure", active, SPRINGS_DEFAULT)).as(String.join(",", active)).isEmpty();
        }
    }

    @Test
    void theDefaultProfilesCount_whileNoneIsActive() {
        assertThat(ProfileSpelling.misspelt("secure", NONE, new String[] {"Secure"})).contains("Secure");
        assertThat(ProfileSpelling.misspelt("secure", new String[] {"dev"}, new String[] {"Secure"})).isEmpty();
        assertThat(ProfileSpelling.misspelt("secure", new String[] {"Secure"}, new String[] {"secure"})).contains("Secure");
    }

    @Test
    void aSecondNameOfTheSameProfile_runsInItsPlace() {
        assertThat(ProfileSpelling.misspelt(ProductionProfiles.OVERLAY, ProductionProfiles::isOne, new String[] {"production"},
                SPRINGS_DEFAULT)).contains("production");
        assertThat(ProfileSpelling.misspelt(ProductionProfiles.OVERLAY, ProductionProfiles::isOne, new String[] {"production", "prod"},
                SPRINGS_DEFAULT)).isEmpty();
    }
}
