// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.port.BlobStorePort.BlobPage;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * The port's scoped operations. A store that does not override them cannot resolve a target under a tenant's own
 * scope, so every one REFUSES a non-blank scope by name; delegating to the unscoped operation (the pattern the port's older
 * tenant defaults used) would answer a tenant's request from the platform's connection. A null or blank scope is the platform
 * scope and is exactly the unscoped operation.
 */
class BlobStorePortScopeTest {

    /** A store that implements ONLY the unscoped operations, as every store did before the scoped ones existed. */
    private static final class PlatformOnlyStore implements BlobStorePort {
        final List<String> calls = new ArrayList<>();

        @Override public boolean isEnabled() { return true; }
        @Override public BlobPage list(String t, String b, String p, String c, int m) { calls.add("list " + t); return new BlobPage(List.of(new BlobObject("k", 1)), null); }
        @Override public long deleteObjects(String t, String b, List<String> k) { calls.add("delete " + t); return k.size(); }
        @Override public void put(String t, String b, String k, byte[] body) { calls.add("put " + t); }
        @Override public Optional<byte[]> get(String t, String b, String k) { calls.add("get " + t); return Optional.of(new byte[] {1}); }
        @Override public boolean exists(String t, String b, String k) { calls.add("exists " + t); return true; }
        @Override public URI presignGet(String t, String b, String k, Duration ttl) { calls.add("presign " + t); return URI.create("https://x/" + k); }
    }

    private static List<Consumer<PlatformOnlyStore>> scopedOperations(String scope) {
        return List.of(
                s -> s.list(scope, "lake", "b", "p", null, 10),
                s -> s.deleteObjects(scope, "lake", "b", List.of("k")),
                s -> s.countObjects(scope, "lake", "b", "p"),
                s -> s.put(scope, "lake", "b", "k", new byte[] {1}),
                s -> s.get(scope, "lake", "b", "k"),
                s -> s.exists(scope, "lake", "b", "k"),
                s -> s.presignGet(scope, "lake", "b", "k", Duration.ofMinutes(1)));
    }

    @Test
    void everyScopedOperationRefusesANonBlankScopeByName_andNeverReachesTheUnscopedOne() {
        for (Consumer<PlatformOnlyStore> operation : scopedOperations("acme")) {
            PlatformOnlyStore store = new PlatformOnlyStore();
            assertThatThrownBy(() -> operation.accept(store))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("under scope 'acme'")
                    .hasMessageContaining("target 'lake'")
                    .hasMessageContaining("platform scope");
            assertThat(store.calls).as("a refused scope never reaches the platform's connection").isEmpty();
        }
    }

    @Test
    void aNullOrBlankScopeIsThePlatformScope_exactlyTheUnscopedOperation() {
        for (String scope : new String[] {null, "", "  "}) {
            PlatformOnlyStore store = new PlatformOnlyStore();
            scopedOperations(scope).forEach(operation -> operation.accept(store));
            assertThat(store.calls).containsExactly("list lake", "delete lake", "list lake", "put lake", "get lake", "exists lake", "presign lake");
        }
    }

    @Test
    void theRefusalNamesTheOperationTheTargetAndTheScope_andThePlatformScopePasses() {
        assertThatThrownBy(() -> BlobStorePort.requirePlatformScope("globex/east", "read from", "lake"))
                .hasMessage("this blob store cannot read from target 'lake' under scope 'globex/east': refusing to answer it from the platform scope");
        BlobStorePort.requirePlatformScope(null, "read from", "lake");
    }
}
