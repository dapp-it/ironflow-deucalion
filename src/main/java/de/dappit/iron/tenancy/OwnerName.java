// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.tenancy;

import de.dappit.iron.util.OneLine;
import java.util.Optional;

/**
 * The one rule for the name of a tenant and of an organisation: it must not hold a character that joins the two into one name
 * or changes the path it is written into.
 *
 * <p>Two spellings join them. {@code (organisation)tenant} is the key of an aggregate another organisation than the default one built
 * ({@code AggregateCatalogSql}), and {@code organisation/tenant} is the scope a secret is read under
 * ({@link de.dappit.iron.port.OrgContextPort#vaultScope}). A tenant that bears the name {@code (acme)prod} or {@code acme/prod} would be the
 * tenant {@code prod} of the organisation {@code acme} there: its row, its secrets. Parentheses also mark what is no tenant at all
 * ({@link de.dappit.iron.port.TenantContextPort#SERVICE_SCOPE}, and "(unresolved)" where nobody could be named).
 *
 * <p>The same scope is a part of an address, so {@code .} and {@code ..} are refused ({@code acme/..} leads out of the organisation), and so
 * are {@code %}, {@code \}, {@code ?} and {@code #}, which end or rewrite a path, and every control character and line separator.
 *
 * <p>Asked where a name enters (a filter, a port that answers from the Reactor context, a scope bound to a thread) and where the two are
 * joined. A refused name is never changed into another one.
 */
public final class OwnerName {

    private static final String REFUSED = "()/%\\?#";

    private OwnerName() {}

    /** Why {@code name} is refused as the name of {@code what} ("tenant", "organisation"), or empty when it is not; none and blank are not judged here. */
    public static Optional<String> refusal(String what, String name) {
        if (name == null || !name.equals(".") && !name.equals("..") && !OneLine.breaks(name)
                && name.chars().noneMatch(c -> REFUSED.indexOf(c) >= 0)) {
            return Optional.empty();
        }
        return Optional.of("the " + what + " name '" + OneLine.of(name) + "' is refused: the name of a tenant or an organisation"
                + " must not hold '(', ')', '/', '%', '\\', '?', '#' or a control character, and is not '.' or '..': these join two names into one or"
                + " change the path a secret is read under, and it could be taken for another's");
    }

    /** {@code name} itself, or an {@link IllegalArgumentException} that names the rule. */
    public static String require(String what, String name) {
        refusal(what, name).ifPresent(why -> {
            throw new IllegalArgumentException(why);
        });
        return name;
    }
}
