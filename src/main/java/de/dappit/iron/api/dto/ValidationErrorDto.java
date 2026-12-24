// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

/**
 * A refusal as DATA (GraphQL {@code ValidationError}): the server will never perform the call as asked, said in a
 * stable {@code code}, a {@code message} and, when one input is at fault, its path in {@code field}. Returned as a
 * union member rather than thrown, because DGS types an exception as INTERNAL and a deliberate refusal would read on
 * the wire like the service falling over. One copy for every service that refuses this way.
 */
public record ValidationErrorDto(String code, String message, String field) {
    public static ValidationErrorDto of(String message, String field) {
        return new ValidationErrorDto("VALIDATION_ERROR", message, field);
    }
    public static ValidationErrorDto of(String message) {
        return new ValidationErrorDto("VALIDATION_ERROR", message, null);
    }
}
