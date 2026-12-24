// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.AppSettings;
import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.model.TableTimeAggConfig;
import java.util.Optional;
import java.util.Set;
import reactor.core.publisher.Mono;

public interface AppSettingsPort {
    AppSettings get();

    /**
     * The latest PERSISTED settings, read without blocking, for a caller that needs the store's word and no guess:
     * a launch validated against the current settings, an exclude list an admin has just changed. The Mono errors when
     * the read fails, and the caller sees it; it never answers with the cache in the failure's place (a possibly stale
     * answer to "is this table excluded?" is the defect this read exists to prevent). Compose it; never wait on it from
     * a thread that must not block.
     *
     * <p>In the monolith the cache is always current (same JVM), so the default answers {@link #get()}. A
     * service that consumes settings written in another process overrides this to re-read the store.
     */
    default Mono<AppSettings> getFresh() {
        return Mono.fromSupplier(this::get);
    }

    /**
     * As {@link #getFresh()}, for a caller where a stale answer is acceptable (a decoration, not a decision): a failed
     * read serves the cached value, and the cause is logged. The default cannot fail, so it is {@link #getFresh()}.
     */
    default Mono<AppSettings> getFreshOrCached() {
        return getFresh();
    }

    /**
     * {@link #getFresh()} for a caller that is provably on a blocking thread (a job body on the ingestion executor's
     * virtual thread): the read waits for the store. An implementation that waits REFUSES a non-blocking thread (a
     * reactor-netty event loop, Reactor's parallel scheduler) with an exception naming it, and a failed read throws;
     * neither falls back to the cache. The default is {@link #get()}, which waits for nothing.
     */
    default AppSettings getFreshBlocking() {
        return get();
    }

    /**
     * The one settings write door, composed: validates SYNCHRONOUSLY ({@link IllegalArgumentException} is the contract, thrown
     * by this call, nothing queued), then, per subscription, writes the store, sets the cache and publishes the
     * {@code AppSettingsChangedEvent}, and emits the validated value. Nothing is written until the Mono is subscribed.
     * Concurrent writes are applied one at a time in the order they were subscribed, each event carrying the settings the
     * previous write left; no thread waits for the store, and a failed write fails only itself. A caller composes it; it
     * never waits for it from a thread that must not block.
     */
    Mono<AppSettings> update(AppSettings input, String updatedBy);
    boolean isPartitioningEnabled();
    Set<String> getExcludeTables();
    Set<String> getPartitionColumns(String tableId);
    Set<String> getAggregateDimensions(String tableId, String columnId);
    Optional<MeasureAggType> getAggregateType(String tableId, String columnId);
    TableTimeAggConfig getTimeAggregationConfig(String schema, String tableName);
}
