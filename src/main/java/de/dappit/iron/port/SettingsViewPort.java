// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.AppSettings;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Always-current view of {@link AppSettings} per tenant, for a deployment that has one: a distributed cache with no
 * invalidation logic and no missed-event window, such as a view over a compacted topic.
 *
 * <p>Where there is none — or before the view has warmed — {@link #current(String)} returns {@link Optional#empty()} and
 * {@code AppSettingsService} falls back to its cached value, which its periodic reconcile keeps fresh.
 */
public interface SettingsViewPort {

    /** The latest settings for {@code tenant}, or empty when unknown / the view is disabled. */
    Optional<AppSettings> current(String tenant);

    /** Whether the view is enabled and is attached (warming or warm). */
    boolean ready();

    /**
     * Hands {@code listener} every settings document the view receives for the platform tenant (the
     * document {@link #current(String)} answers when asked for it): the one it holds when it attaches, then each
     * update. With a view wired the periodic reconcile stands down, so this is how an update reaches a service's live
     * caps as well as its reads. Called on the view's own thread: a listener hands slow work off.
     */
    void listen(Consumer<AppSettings> listener);
}
