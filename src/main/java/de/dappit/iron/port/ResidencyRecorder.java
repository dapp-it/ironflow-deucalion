// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

/**
 * Where a residency OBSERVATION is written, as seen from the places that make one.
 *
 * <p>Evidence and enforcement have to be recorded at the same points, or the artifact lies by omission. The
 * residency guard runs in three places — the JDBC resolve in {@code DatasourceRegistryService}, the pooled
 * connections, and the Iceberg/catalog resolve in the adapter of the secret store — but
 * only the first could reach {@code ResidencyLedger}, which lives in a HIGHER module than the other two. So
 * two of the three checked residency and recorded nothing, and "show me every entry my data touched" came
 * back short while looking complete. A clean-but-incomplete compliance report is worse than an obviously
 * empty one, because nobody goes looking.
 *
 * <p>The port sits in the domain so the lower modules can record without depending on the catalog library;
 * {@code ResidencyLedger} implements it. {@link #NOOP} is the default where no ledger is wired, so recording
 * is never a reason for a resolve to fail.
 */
@FunctionalInterface
public interface ResidencyRecorder {

    /** Discards observations — the default where no ledger is wired. */
    ResidencyRecorder NOOP = (tenant, entryId, region) -> { };

    /**
     * Note that {@code tenant} resolved {@code entryId}, which declared {@code region}. Must be idempotent
     * and cheap: this runs on every resolve, including cache hits.
     */
    void record(String tenant, String entryId, String region);
}
