// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

/**
 * A refusal whose sentence was written for the caller, who can mend what it names. The doors answer it with that
 * sentence and nothing else.
 *
 * <p>Being one is a decision taken where the exception is thrown, never a guess from its Java type: an
 * {@link IllegalArgumentException} may just as well come out of a library or a parser and quote an address, a class or a stored
 * value, so the type as a whole is not mapped anywhere.
 */
public interface MendableRefusal {

    /** What the caller has to change. */
    enum Kind {
        /** A value of the request is wrong or missing. */
        WRONG_VALUE,
        /** The request is well formed; what exists already forbids it. */
        PRECONDITION
    }

    Kind refusalKind();

    /** The whole answer to the caller: a sentence, with no class name and no other internal in it. */
    String sentence();
}
