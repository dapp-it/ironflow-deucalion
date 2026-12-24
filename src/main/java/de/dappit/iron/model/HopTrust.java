// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.EgressTrust;
import de.dappit.iron.util.OneLine;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;

/**
 * The DECLARED trust of one object-store or catalog hop.
 *
 * <p>The mesh truststore holds the mesh CA alone, so a hop whose peer is outside the mesh (AWS S3, a BYO
 * Iceberg catalog on a public host, an object store behind a company's own CA) cannot verify it: the handshake fails, closed.
 * The only way out used to be a trust store on the whole JVM, which widens every mesh hop again. A hop now declares what
 * ITS peer is, on its own Vault record ({@code s3_storage/{id}}, {@code catalogs/{id}}) or its own properties:
 *
 * <ul>
 *   <li>{@code trust=mesh}, or nothing declared: the JVM's own trust, the mesh truststore. The peer is inside the mesh.
 *       This is the one default, and it is the closed one: a peer that is not in the mesh fails its handshake.</li>
 *   <li>{@code trust=public}: this JRE's public roots plus the deployment store, no client certificate
 *       ({@link EgressTrust}). The peer holds a certificate from a public CA.</li>
 *   <li>{@code trust=store}: exactly the certificates of the truststore {@code trustStore} names (a file the container
 *       can read), opened with {@code trustStorePassword} and, when the file's format is not self-describing,
 *       {@code trustStoreType}. The peer holds a certificate from a CA of the operator's own.</li>
 * </ul>
 *
 * <p>Nothing is inferred. A value that is neither of the three, a store named without {@code trust=store}, and
 * {@code trust=store} without a store are all refused by name: a half declaration that was ignored would leave the hop on
 * the mesh trust and fail its handshake far from the record that meant to fix it. The TLS handshake still verifies the
 * peer's chain AND its host name; this only chooses the anchors.
 *
 * @param mode          which trust the hop takes
 * @param store         the truststore file, for {@link Mode#STORE} only
 * @param storePassword the store's password, for {@link Mode#STORE} only; may be absent for a store without one
 * @param storeType     the store's keystore type, for {@link Mode#STORE} only; absent lets the JDK detect the format
 */
public record HopTrust(Mode mode, String store, String storePassword, String storeType) {

    /** The three trusts a hop can declare. */
    public enum Mode {
        MESH, PUBLIC, STORE;

        /** The value a record spells it with. */
        public String declaration() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The record key naming the {@link Mode}. */
    public static final String KEY_TRUST = "trust";
    /** The record key naming the truststore file of {@link Mode#STORE}. */
    public static final String KEY_STORE = "trustStore";
    /** The record key holding that store's password. */
    public static final String KEY_STORE_PASSWORD = "trustStorePassword";
    /** The record key naming that store's keystore type. */
    public static final String KEY_STORE_TYPE = "trustStoreType";

    /** The hop trusts the JVM's own trust: the mesh truststore. What a record that declares nothing means. */
    public static final HopTrust MESH = new HopTrust(Mode.MESH, null, null, null);

    /** The hop trusts this JRE's public roots plus the deployment store ({@link EgressTrust}). */
    public static final HopTrust PUBLIC = new HopTrust(Mode.PUBLIC, null, null, null);

    public HopTrust {
        if (mode == null) {
            throw new IllegalArgumentException("a hop's trust names its mode (one of " + Arrays.toString(Mode.values()) + ")");
        }
        store = blankToNull(store);
        storePassword = blankToNull(storePassword);
        storeType = blankToNull(storeType);
        if (mode == Mode.STORE) {
            if (store == null) {
                throw new IllegalArgumentException("trust=store names no truststore (" + KEY_STORE + ")");
            }
        } else if (store != null || storePassword != null || storeType != null) {
            throw new IllegalArgumentException("trust=" + mode.declaration() + " cannot carry a truststore ("
                    + KEY_STORE + ", " + KEY_STORE_PASSWORD + ", " + KEY_STORE_TYPE + "): declare trust=store to use one");
        }
    }

    /** A hop that trusts exactly one named truststore. */
    public static HopTrust store(String store, String password, String type) {
        return new HopTrust(Mode.STORE, store, password, type);
    }

    /**
     * Reads a declaration from {@code read} (a record's key lookup: {@code null} or blank for an absent key). Nothing
     * declared is {@link #MESH}; anything half-declared or unrecognised is refused naming {@code where}.
     *
     * @throws IllegalArgumentException when the declaration is unknown or inconsistent
     */
    public static HopTrust declared(UnaryOperator<String> read, String where) {
        String trust = read.apply(KEY_TRUST);
        String store = read.apply(KEY_STORE);
        String password = read.apply(KEY_STORE_PASSWORD);
        String type = read.apply(KEY_STORE_TYPE);
        try {
            if (blankToNull(trust) == null) {
                if (blankToNull(store) != null || blankToNull(password) != null || blankToNull(type) != null) {
                    // A store, its password or its type beside no mode would be ignored: the hop would stay on the mesh
                    // trust and fail its handshake far from this record.
                    throw new IllegalArgumentException("a truststore is named (" + KEY_STORE + ", " + KEY_STORE_PASSWORD
                            + " or " + KEY_STORE_TYPE + ") but no " + KEY_TRUST + " is declared, so it would be ignored:"
                            + " declare trust=store to use it");
                }
                return MESH;
            }
            return new HopTrust(parse(trust), store, password, type);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(where + ": " + e.getMessage(), e);
        }
    }

    /** Same as {@link #declared(UnaryOperator, String)} over a property map, keys prefixed with {@code prefix}. */
    public static HopTrust fromProperties(Map<String, String> props, String prefix, String where) {
        return declared(key -> props.get(prefix + key), where);
    }

    /** The properties {@link #fromProperties} reads back — {@code prefix} + the record keys; empty for {@link #MESH}. */
    public Map<String, String> toProperties(String prefix) {
        Map<String, String> out = new HashMap<>();
        if (mode == Mode.MESH) {
            return out;
        }
        out.put(prefix + KEY_TRUST, mode.declaration());
        if (store != null) {
            out.put(prefix + KEY_STORE, store);
        }
        if (storePassword != null) {
            out.put(prefix + KEY_STORE_PASSWORD, storePassword);
        }
        if (storeType != null) {
            out.put(prefix + KEY_STORE_TYPE, storeType);
        }
        return out;
    }

    /** True when the hop takes the JVM's own trust, so a client builder is left exactly as it was. */
    public boolean viaMesh() {
        return mode == Mode.MESH;
    }

    /**
     * The trust managers this hop's client verifies its peer with, or {@code null} for {@link #MESH}: the client keeps the
     * JVM's own trust. Fails closed (an unreadable or empty store throws). Built on every call; callers build a client
     * per cache entry, so a rotated store file is read again on the next rebuild.
     */
    public TrustManager[] trustManagers() {
        return switch (mode) {
            case MESH -> null;
            case PUBLIC -> EgressTrust.trustManagers();
            case STORE -> EgressTrust.trustManagers(Path.of(store), storePassword, storeType);
        };
    }

    /** {@link #trustManagers()} as a TLS context, or {@code null} for {@link #MESH}. */
    public SSLContext sslContext() {
        return switch (mode) {
            case MESH -> null;
            case PUBLIC -> EgressTrust.sslContext();
            case STORE -> EgressTrust.sslContext(Path.of(store), storePassword, storeType);
        };
    }

    /** Never the password: a hop's trust lands in log lines and exception messages. */
    @Override
    public String toString() {
        return "HopTrust[" + mode.declaration() + (store == null ? "" : ", store=" + store) + "]";
    }

    private static Mode parse(String value) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        for (Mode m : Mode.values()) {
            if (m.declaration().equals(v)) {
                return m;
            }
        }
        throw new IllegalArgumentException(OneLine.of("unknown trust '" + value.trim() + "' (one of mesh, public, store)"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
