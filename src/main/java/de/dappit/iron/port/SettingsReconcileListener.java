// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.AppSettings;

/**
 * A service's holder of live settings (the caps a settings-changed broadcast applies: a throttle, a
 * semaphore, a dispatcher) hears the settings that the periodic reconcile found in the store and this JVM's cache did
 * not hold, so a broadcast this JVM missed heals the caps as well as the cached document. The reconcile calls it only
 * when the stored settings differ from the cached ones, after the cache holds them. Where a settings
 * TableView is wired (and the reconcile stands down), a document the view receives that differs from the cached one
 * reaches it the same way.
 */
@FunctionalInterface
public interface SettingsReconcileListener {

    /** Apply {@code current}, the stored settings the reconcile just put in the cache, as a broadcast would. */
    void onReconciledSettings(AppSettings current);
}
