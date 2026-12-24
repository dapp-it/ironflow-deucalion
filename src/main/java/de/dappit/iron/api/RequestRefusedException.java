// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.util.OneLine;

/**
 * A value of the caller's request is refused, in a sentence written for them ({@link MendableRefusal}). An
 * {@link IllegalArgumentException}, so whoever already answers those as the caller's mistake goes on doing so.
 */
public class RequestRefusedException extends IllegalArgumentException implements MendableRefusal {

    private static final long serialVersionUID = 1L;

    public RequestRefusedException(String sentence) {
        super(sentence);
    }

    /**
     * The policy a request names, {@code null} when it names none. {@link ExecutionPolicy#fromNullable} answers an unknown word with
     * the enum's own text, a Java class name in it; it also reads stored rows, so the caller's words are refused here.
     */
    public static ExecutionPolicy requirePolicy(String requested) {
        try {
            return ExecutionPolicy.fromNullable(requested);
        } catch (IllegalArgumentException unknown) {
            throw new RequestRefusedException(OneLine.of("executionPolicy '" + requested + "' is not known: it must be one of " + ExecutionPolicy.ACTIVE));
        }
    }

    @Override
    public Kind refusalKind() {
        return Kind.WRONG_VALUE;
    }

    @Override
    public String sentence() {
        return getMessage();
    }
}
