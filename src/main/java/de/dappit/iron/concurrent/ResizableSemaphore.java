// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.concurrent;

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fair {@link Semaphore} with a live-resizable permit count and weighted acquire/release. Extracted from three
 * prior near-duplicate copies (JobDispatcher, DatasourceThrottleRegistry, GlobalTableSemaphore).
 * The shared type offers BOTH the no-arg and weighted overloads (GlobalTableSemaphore is weighted; the
 * other two are single-permit), keeps the fair flag, validates in the constructor and {@link #setMaxPermits},
 * and exposes {@link #availablePermits()}/{@link #getMaxPermits()} so component gauges can bind to it.
 */
public final class ResizableSemaphore {
    private final Inner inner;
    private final AtomicInteger max;

    public ResizableSemaphore(int permits) {
        if (permits <= 0) throw new IllegalArgumentException("permits must be > 0");
        this.inner = new Inner(permits);
        this.max = new AtomicInteger(permits);
    }

    public void acquire() throws InterruptedException { inner.acquire(); }
    public void acquire(int weight) throws InterruptedException { inner.acquire(weight); }
    public void release() { inner.release(); }
    public void release(int weight) { inner.release(weight); }

    public synchronized void setMaxPermits(int newMax) {
        if (newMax <= 0) throw new IllegalArgumentException("permits must be > 0");
        int delta = newMax - max.getAndSet(newMax);
        if (delta > 0) inner.release(delta);
        else if (delta < 0) inner.reducePermits(-delta);
    }

    public int getMaxPermits() { return max.get(); }
    public int availablePermits() { return inner.availablePermits(); }

    private static final class Inner extends Semaphore {
        Inner(int permits) { super(permits, true); }
        @Override public void reducePermits(int reduction) { super.reducePermits(reduction); }
    }
}
