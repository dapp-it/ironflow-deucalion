// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import java.util.List;

/**
 * Port for startup orphan recovery: the monolith's wraps its IngestionJobRepository.
 */
public interface OrphanJobRecoveryPort {

    List<String> findOrphanedJobIds();

    void markOrphanFailed(String jobId, String reason);
}
