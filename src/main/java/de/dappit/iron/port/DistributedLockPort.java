// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import reactor.core.publisher.Mono;

/**
 * Cluster-wide mutual exclusion seam. Runs an action while holding an exclusive lock on a key
 * across ALL application instances — so two instances cannot, e.g., drop the same Iceberg namespace
 * concurrently (an in-process semaphore only guards one JVM). The community default is a no-op (runs the
 * action unguarded — correct for a single instance). Selected by
 * {@code app.iceberg.drop-lock.provider} (none → no-op).
 *
 * <p>An adapter for several instances holds the lock for the whole action and lets it go when its holder crashes: a
 * broker's exclusive producer does, and so does a database's advisory lock, which costs one connection for that time.
 *
 * <p>Pure domain contract: only {@code String}/domain types + reactor cross the boundary. The
 * lock is released when the action completes, errors, or is cancelled.
 */
public interface DistributedLockPort {

    /**
     * Run {@code action} while holding a cluster-wide exclusive lock on {@code key}. The no-op default
     * runs {@code action} directly (single-instance); a real adapter serialises holders of the same key.
     */
    <T> Mono<T> withLock(String key, Mono<T> action);
}
