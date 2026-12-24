// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.port.BlobStorePort.BlobObject;
import de.dappit.iron.port.BlobStorePort.BlobPage;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Encodes the {@link BlobStorePort} contract — list-with-pagination, batch delete, and count — that
 * both the S3 and OpenDAL adapters must satisfy. Runs the contract against an in-memory reference
 * implementation so the expectations are pinned independently of any cloud SDK.
 */
class BlobStorePortContractTest {

    private static final String TARGET = "t1";
    private static final String BUCKET = "b1";

    @Test
    void listPaginatesWithContinuationTokenAndMaxKeys() {
        BlobStorePort store = new InMemoryBlobStore();
        for (int i = 0; i < 250; i++) {
            store.put(TARGET, BUCKET, String.format("data/%03d", i), new byte[]{1});
        }

        List<String> seen = new ArrayList<>();
        String token = null;
        int pages = 0;
        do {
            BlobPage page = store.list(TARGET, BUCKET, "data/", token, 100);
            page.objects().forEach(o -> seen.add(o.key()));
            token = page.nextContinuationToken();
            pages++;
        } while (token != null);

        assertEquals(3, pages, "250 keys at maxKeys=100 → 3 pages");
        assertEquals(250, seen.size());
        assertEquals(250, seen.stream().distinct().count(), "no key returned twice across pages");
    }

    @Test
    void pageTruncationReflectsNextToken() {
        BlobStorePort store = new InMemoryBlobStore();
        for (int i = 0; i < 5; i++) {
            store.put(TARGET, BUCKET, "p/" + i, new byte[]{0});
        }
        BlobPage first = store.list(TARGET, BUCKET, "p/", null, 2);
        assertTrue(first.truncated());
        BlobPage last = store.list(TARGET, BUCKET, "p/", null, 50);
        assertFalse(last.truncated());
    }

    @Test
    void prefixFiltersResults() {
        BlobStorePort store = new InMemoryBlobStore();
        store.put(TARGET, BUCKET, "schema/table/a.parquet", new byte[]{0});
        store.put(TARGET, BUCKET, "schema/table/b.parquet", new byte[]{0});
        store.put(TARGET, BUCKET, "other/c.parquet", new byte[]{0});

        assertEquals(2, store.countObjects(TARGET, BUCKET, "schema/table/"));
        assertEquals(3, store.countObjects(TARGET, BUCKET, ""));
    }

    @Test
    void defaultCountObjectsPagesOverList() {
        BlobStorePort store = new InMemoryBlobStore();
        for (int i = 0; i < 2300; i++) {
            store.put(TARGET, BUCKET, "n/" + i, new byte[]{0});
        }
        // default countObjects pages internally at maxKeys=1000 → exercises multi-page accumulation
        assertEquals(2300, store.countObjects(TARGET, BUCKET, "n/"));
    }

    @Test
    void deleteObjectsRemovesBatchAndReturnsCount() {
        BlobStorePort store = new InMemoryBlobStore();
        for (int i = 0; i < 10; i++) {
            store.put(TARGET, BUCKET, "d/" + i, new byte[]{0});
        }
        List<String> toDelete = List.of("d/0", "d/1", "d/2", "d/3");
        long deleted = store.deleteObjects(TARGET, BUCKET, toDelete);

        assertEquals(4, deleted);
        assertEquals(6, store.countObjects(TARGET, BUCKET, "d/"));
        assertFalse(store.exists(TARGET, BUCKET, "d/0"));
        assertTrue(store.exists(TARGET, BUCKET, "d/9"));
    }

    @Test
    void putGetExistsRoundTripAndPresign() {
        BlobStorePort store = new InMemoryBlobStore();
        assertFalse(store.exists(TARGET, BUCKET, "k"));
        assertTrue(store.get(TARGET, BUCKET, "k").isEmpty());

        store.put(TARGET, BUCKET, "k", "hello".getBytes());
        assertTrue(store.exists(TARGET, BUCKET, "k"));
        assertEquals("hello", new String(store.get(TARGET, BUCKET, "k").orElseThrow()));

        URI url = store.presignGet(TARGET, BUCKET, "k", Duration.ofMinutes(5));
        assertTrue(url.toString().contains("k"));
    }

    /** In-memory reference {@link BlobStorePort}: continuation token = the last key returned. */
    private static final class InMemoryBlobStore implements BlobStorePort {
        private final Map<String, Map<String, byte[]>> buckets = new LinkedHashMap<>();

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public BlobPage list(String targetId, String bucket, String prefix, String continuationToken, int maxKeys) {
            String p = prefix == null ? "" : prefix;
            List<String> keys = bucket(bucket).keySet().stream()
                    .filter(k -> k.startsWith(p))
                    .sorted()
                    .toList();
            int start = 0;
            if (continuationToken != null) {
                int idx = keys.indexOf(continuationToken);
                start = idx < 0 ? keys.size() : idx + 1;
            }
            int end = Math.min(start + maxKeys, keys.size());
            List<BlobObject> objs = new ArrayList<>();
            for (String k : keys.subList(start, end)) {
                objs.add(new BlobObject(k, bucket(bucket).get(k).length));
            }
            String next = end < keys.size() ? keys.get(end - 1) : null;
            return new BlobPage(objs, next);
        }

        @Override
        public long deleteObjects(String targetId, String bucket, List<String> keys) {
            Map<String, byte[]> b = bucket(bucket);
            long removed = 0;
            for (String k : keys) {
                if (b.remove(k) != null) {
                    removed++;
                }
            }
            return removed;
        }

        @Override
        public void put(String targetId, String bucket, String key, byte[] body) {
            bucket(bucket).put(key, body);
        }

        @Override
        public Optional<byte[]> get(String targetId, String bucket, String key) {
            return Optional.ofNullable(bucket(bucket).get(key));
        }

        @Override
        public boolean exists(String targetId, String bucket, String key) {
            return bucket(bucket).containsKey(key);
        }

        @Override
        public URI presignGet(String targetId, String bucket, String key, Duration ttl) {
            return URI.create("memory://" + bucket + "/" + key + "?ttl=" + ttl.toSeconds());
        }

        private Map<String, byte[]> bucket(String name) {
            return buckets.computeIfAbsent(name, n -> new TreeMap<>());
        }
    }
}
