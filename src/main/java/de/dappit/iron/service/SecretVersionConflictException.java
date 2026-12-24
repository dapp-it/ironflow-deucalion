// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.service;

/**
 * A check-and-set write refused because the secret is no longer at the version the writer read: another writer won,
 * and NOTHING was written. The writer's view is stale; it must not report success.
 */
public class SecretVersionConflictException extends IllegalStateException {

    public SecretVersionConflictException(String message) {
        super(message);
    }
}
