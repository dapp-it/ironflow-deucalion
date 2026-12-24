// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

/**
 * Port abstraction for job dispatch inside one process: an in-memory LinkedBlockingDeque implements it (JobDispatcher /
 * LocalJobQueue). A deployment that hands its jobs to a broker uses none.
 */
public interface JobQueue {

    void submit(String jobId, Runnable runnable);

    boolean cancelQueued(String jobId);

    void setMaxConcurrency(int newMax);

    int getMaxConcurrency();

    int getQueueDepth();
}
