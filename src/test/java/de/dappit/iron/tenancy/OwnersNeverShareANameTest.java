// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import de.dappit.iron.port.OrgContextPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Over every pair of an organisation and a tenant from {@link #NAMES}: two owners get two scopes, but for one pair that no rule on characters can see. */
class OwnersNeverShareANameTest {

    static final List<String> NAMES = List.of("acme", "Acme", "ACME", "acme-x", "acme_x", "acme.x", "ACME_x", "acme x", " acme", "acme ",
            "acme--x", "-acme", "acme-", "x", "a", "a-b", "a-b-c", "b-c", "c", "a-t-b", "t", "ü", "müller", "mueller", "MÜLLER", "m-ller", "___", "...", "-");

    @Test
    void twoOwnersShareAScopeOnlyWhenOneIsAnOrganisationAndTheOtherATenantOfTheSameName() {
        // a rule on characters cannot see this pair: each tenancy mode takes one of the two, and a change of mode is not seen
        Map<String, List<String>> owners = new LinkedHashMap<>();
        for (String org : NAMES) {
            owners.computeIfAbsent(OrgContextPort.vaultScope(org, null), s -> new ArrayList<>()).add("organisation " + org);
            owners.computeIfAbsent(OrgContextPort.vaultScope(null, org), s -> new ArrayList<>()).add("tenant " + org);
            for (String tenant : NAMES) {
                owners.computeIfAbsent(OrgContextPort.vaultScope(org, tenant), s -> new ArrayList<>()).add(org + " and " + tenant);
            }
        }
        owners.forEach((scope, who) -> {
            if (who.size() > 1) {
                assertThat(who).as("who shares the scope '%s'", scope).containsExactly("organisation " + scope, "tenant " + scope);
            }
        });
    }

    /** The scope is a part of the address a secret is read at: a name that leads out of it, ends it or rewrites it is refused. */
    @Test
    void aNameThatChangesThePathItIsWrittenIntoIsRefused_andEveryOtherNameIsNot() {
        for (String name : List.of(".", "..", "acme%2Fprod", "50%", "acme\\prod", "acme?version=1", "acme#x", "acme\nprod", "acme\u0000", "acme\u0085prod",
                "acme\u2028prod", "acme\u2029prod", "acme/prod", "(acme)prod", "(acme")) {
            for (String what : List.of("tenant", "organisation")) {
                assertThat(OwnerName.refusal(what, name)).as(what + " " + name).hasValueSatisfying(why -> assertThat(why)
                        .startsWith("the " + what + " name '").contains("must not hold").doesNotContainPattern("[\\p{Cc}\\u2028\\u2029]"));
            }
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> OrgContextPort.vaultScope("acme", name)).as(name)
                    .isInstanceOf(IllegalArgumentException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> OrgContextPort.vaultScope(name, "victim")).as(name)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        for (String name : NAMES) {
            assertThat(OwnerName.refusal("tenant", name)).as(name).isEmpty();
        }
    }
}
