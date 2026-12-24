// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The shared resizable/weighted semaphore extracted from three near-duplicate copies. */
class ResizableSemaphoreTest {

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newCachedThreadPool();
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void acquireRelease_singleAndWeighted() throws InterruptedException {
        ResizableSemaphore s = new ResizableSemaphore(4);
        s.acquire();
        assertEquals(3, s.availablePermits());
        s.acquire(2);
        assertEquals(1, s.availablePermits());
        s.release(2);
        s.release();
        assertEquals(4, s.availablePermits());
    }

    @Test
    void constructor_rejectsNonPositive() {
        assertThrows(IllegalArgumentException.class, () -> new ResizableSemaphore(0));
    }

    @Test
    void setMaxPermits_grow_addsPermits() {
        ResizableSemaphore s = new ResizableSemaphore(2);
        s.setMaxPermits(5);
        assertEquals(5, s.getMaxPermits());
        assertEquals(5, s.availablePermits());
    }

    @Test
    void setMaxPermits_shrink_reducesAvailable() {
        ResizableSemaphore s = new ResizableSemaphore(4);
        s.setMaxPermits(1);
        assertEquals(1, s.getMaxPermits());
        assertEquals(1, s.availablePermits());
    }

    @Test
    void setMaxPermits_rejectsNonPositive() {
        ResizableSemaphore s = new ResizableSemaphore(2);
        assertThrows(IllegalArgumentException.class, () -> s.setMaxPermits(0));
    }

    @Test
    void grow_unblocksWaitingAcquirer() throws InterruptedException {
        ResizableSemaphore s = new ResizableSemaphore(1);
        s.acquire(); // pool exhausted
        CountDownLatch acquired = new CountDownLatch(1);
        executor.submit(() -> {
            try {
                s.acquire();
                acquired.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertFalse(acquired.await(100, TimeUnit.MILLISECONDS), "second acquirer must block while exhausted");
        s.setMaxPermits(2); // a grow releases a permit to the blocked waiter (the resize path)
        assertTrue(acquired.await(1, TimeUnit.SECONDS), "grow must unblock the waiter");
    }
}
