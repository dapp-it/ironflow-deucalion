// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.Map;

/**
 * A secret as its store holds it right now, WITH the version that state carries — the read a check-and-set writer starts
 * from ({@code SecretsProvider#writeCas}). {@code toString} names the version only: the data may be secret.
 */
public record VersionedSecret(Map<String, Object> data, long version) {

    @Override
    public String toString() {
        return "VersionedSecret[version=" + version + "]";
    }
}
