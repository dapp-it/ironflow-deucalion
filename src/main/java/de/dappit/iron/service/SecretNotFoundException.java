// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.service;

public class SecretNotFoundException extends IllegalStateException {

    public SecretNotFoundException(String message) {
        super(message);
    }
}
