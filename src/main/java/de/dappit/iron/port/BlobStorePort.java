// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.util.OneLine;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Provider-agnostic raw blob operations — the storage <em>seam</em>.
 * Lets raw blob access be routed by {@link de.dappit.iron.model.StorageProvider} instead
 * of being welded to one cloud SDK.
 *
 * <p>Implemented by adapters: an S3 adapter (default, wrapping the existing S3 client factory) and an
 * OpenDAL adapter (multi-cloud). The method set is derived from the actual S3 usage in the three
 * direct-S3 callers ({@code IcebergTableS3Purger}, {@code S3StorageStatusSyncService}, and the
 * Iceberg-adjacent factory), so the refactor of those callers is mechanical.
 *
 * <p>Every method takes a {@code targetId} so per-target endpoint/credential resolution stays a
 * lookup, not a parameter explosion. {@link #list(String, String, String, String, int)} deliberately
 * mirrors S3 {@code listObjectsV2} (prefix + continuation token + maxKeys). {@code put/get/exists/
 * presignGet} are part of the contract for OpenDAL parity, whether a caller needs them or not.
 *
 * <p>This is a pure domain port — no Spring, no AWS SDK.
 */
public interface BlobStorePort {

    /** Whether a backing store is configured. When false the platform stays on its non-blob path. */
    boolean isEnabled();

    /**
     * Lists objects under {@code prefix}, one page at a time — mirrors S3 {@code listObjectsV2}.
     *
     * @param continuationToken {@code null} for the first page; otherwise the token from the prior page
     * @param maxKeys           page size hint
     * @return a page; {@link BlobPage#truncated()} indicates more pages remain
     */
    BlobPage list(String targetId, String bucket, String prefix, String continuationToken, int maxKeys);

    /**
     * Batch-deletes the given keys.
     *
     * @return the number of keys deleted
     */
    long deleteObjects(String targetId, String bucket, List<String> keys);

    /**
     * Counts objects under {@code prefix}. Default implementation pages over {@link #list} so adapters
     * only have to implement {@code list}; an adapter may override with a cheaper native count.
     */
    default long countObjects(String targetId, String bucket, String prefix) {
        long count = 0;
        String token = null;
        do {
            BlobPage page = list(targetId, bucket, prefix, token, 1000);
            count += page.objects().size();
            token = page.nextContinuationToken();
        } while (token != null);
        return count;
    }

    /** Stores {@code body} at {@code key}. */
    void put(String targetId, String bucket, String key, byte[] body);

    /** Reads the object at {@code key}, or empty if absent. */
    Optional<byte[]> get(String targetId, String bucket, String key);

    /** Whether an object exists at {@code key}. */
    boolean exists(String targetId, String bucket, String key);

    /** Returns a time-limited GET URL for {@code key}. */
    URI presignGet(String targetId, String bucket, String key, Duration ttl);

    // ------------------------------------------------------------------------------------------------------------
    // Scoped operations
    // ------------------------------------------------------------------------------------------------------------
    //
    // The operations above resolve a target's connection from the PLATFORM scope: the single-tenant default, which is
    // also what a null or blank {@code scope} below means, byte-identical to them. A multi-tenant caller holding a
    // tenant's OWN target passes the request's scope here ({@code TenantContextPort.nullIfDefault}), and the connection is
    // resolved from that scope's registry and from no other: a tenant never gets the platform's value, and a tenant with
    // no object store of its own gets a refusal. A store that cannot do that REFUSES a non-blank scope (these defaults):
    // delegating to the unscoped operation (what SecretsProvider.readS3Storage(tenant, id) does) would answer a
    // tenant's request from the platform's connection, which is the defect this seam closes.

    /** Scoped {@link #list(String, String, String, String, int)}. */
    default BlobPage list(String scope, String targetId, String bucket, String prefix, String continuationToken, int maxKeys) {
        requirePlatformScope(scope, "list", targetId);
        return list(targetId, bucket, prefix, continuationToken, maxKeys);
    }

    /** Scoped {@link #deleteObjects(String, String, List)}. */
    default long deleteObjects(String scope, String targetId, String bucket, List<String> keys) {
        requirePlatformScope(scope, "delete from", targetId);
        return deleteObjects(targetId, bucket, keys);
    }

    /** Scoped {@link #countObjects(String, String, String)}: pages over the scoped {@code list}. */
    default long countObjects(String scope, String targetId, String bucket, String prefix) {
        long count = 0;
        String token = null;
        do {
            BlobPage page = list(scope, targetId, bucket, prefix, token, 1000);
            count += page.objects().size();
            token = page.nextContinuationToken();
        } while (token != null);
        return count;
    }

    /** Scoped {@link #put(String, String, String, byte[])}. */
    default void put(String scope, String targetId, String bucket, String key, byte[] body) {
        requirePlatformScope(scope, "write to", targetId);
        put(targetId, bucket, key, body);
    }

    /** Scoped {@link #get(String, String, String)}. */
    default Optional<byte[]> get(String scope, String targetId, String bucket, String key) {
        requirePlatformScope(scope, "read from", targetId);
        return get(targetId, bucket, key);
    }

    /** Scoped {@link #exists(String, String, String)}. */
    default boolean exists(String scope, String targetId, String bucket, String key) {
        requirePlatformScope(scope, "look in", targetId);
        return exists(targetId, bucket, key);
    }

    /** Scoped {@link #presignGet(String, String, String, Duration)}. */
    default URI presignGet(String scope, String targetId, String bucket, String key, Duration ttl) {
        requirePlatformScope(scope, "presign for", targetId);
        return presignGet(targetId, bucket, key, ttl);
    }

    /** True for a tenant's own scope; a null or blank scope is the platform scope (the single-tenant default). */
    static boolean isScoped(String scope) {
        return scope != null && !scope.isBlank();
    }

    /**
     * The refusal of a store that cannot resolve a target under a tenant's own scope: a null or blank {@code scope} is the
     * platform scope and passes; any other is refused BY NAME, never answered from the platform's connection.
     */
    static void requirePlatformScope(String scope, String operation, String targetId) {
        if (isScoped(scope)) {
            throw new UnsupportedOperationException(OneLine.of("this blob store cannot " + operation + " target '" + targetId
                    + "' under scope '" + scope + "': refusing to answer it from the platform scope"));
        }
    }

    /**
     * The refusal of a scoped call on a store that has no per-tenant registry to read (the secrets provider is disabled): the
     * explicit configuration it holds is the PLATFORM's single connection, never a tenant's.
     */
    static IllegalStateException noTenantRegistry(String scope, String targetId) {
        return new IllegalStateException(OneLine.of("cannot resolve the object store of target '" + targetId + "' under scope '"
                + scope + "': secrets are disabled, so there is no per-tenant registry (refusing to answer it from the"
                + " platform's explicit configuration)"));
    }

    /** A single listed object. */
    record BlobObject(String key, long size) {}

    /** A page of {@link #list} results plus the token to fetch the next page (null when exhausted). */
    record BlobPage(List<BlobObject> objects, String nextContinuationToken) {
        public boolean truncated() {
            return nextContinuationToken != null;
        }
    }
}
