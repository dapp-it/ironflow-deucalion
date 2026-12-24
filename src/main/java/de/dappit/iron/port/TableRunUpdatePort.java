// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

public interface TableRunUpdatePort {
    void markRunning(String tableRunId, String message);
    void markSucceeded(String tableRunId, String message);
    void markFailed(String tableRunId, String reason);
}
