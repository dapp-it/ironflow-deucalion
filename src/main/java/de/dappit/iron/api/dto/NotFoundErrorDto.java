// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

import de.dappit.iron.util.OneLine;

/**
 * A refusal as DATA (GraphQL {@code NotFoundError}): the call names a resource that does not exist, by
 * {@code resourceId}. The companion of {@link ValidationErrorDto}; one copy for every service that refuses this way.
 */
public record NotFoundErrorDto(String code, String message, String resourceId) {
    public static NotFoundErrorDto of(String resourceId) {
        return new NotFoundErrorDto("NOT_FOUND", OneLine.of("Resource not found: " + resourceId), resourceId);
    }
}
