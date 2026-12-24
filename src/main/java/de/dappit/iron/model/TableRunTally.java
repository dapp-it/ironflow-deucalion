// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

/**
 * What the table runs of ONE job add up to, counted by the database over ALL of them: how many there are, how many
 * are not SUCCEEDED and how many are not SUCCEEDED with their write evidence verified. A read of table runs answers one page
 * (200 rows at most), so a verdict judged over the rows it returned is a verdict over the first page of a job of any size;
 * this is the verdict over the job.
 */
public record TableRunTally(long total, long notSucceeded, long notEvidenceVerified) {

    /** Every run SUCCEEDED (true for a job with no runs). */
    public boolean allSucceeded() {
        return notSucceeded == 0;
    }

    /** Every run SUCCEEDED with its write evidence verified (true for a job with no runs). */
    public boolean allEvidenceVerified() {
        return notEvidenceVerified == 0;
    }
}
