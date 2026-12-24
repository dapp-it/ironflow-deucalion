// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.service;

public class SecretsInvalidPayloadException extends IllegalStateException {

    public SecretsInvalidPayloadException(String message) {
        super(message);
    }

    public SecretsInvalidPayloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
