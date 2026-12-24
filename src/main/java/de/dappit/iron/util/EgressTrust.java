// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Collections;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

/**
 * The trust of a hop that LEAVES the mesh: the public roots of the JRE this process runs on, plus the deployment's own
 * trust anchors.
 *
 * <p>Every mesh JVM runs with {@code -Djavax.net.ssl.trustStore} naming the mesh truststore, which holds the mesh root
 * and intermediate and nothing else: an internal hop accepts a
 * certificate from the mesh CA only. That property REPLACES the JRE's public roots, so a client whose peer is outside the
 * mesh — a public object store, a public catalog, a webhook — builds its connection with {@link #sslContext()}
 * (or {@link #httpClient()}). Its anchors are the roots of
 * {@code java.home}'s own {@code cacerts}, never the property's file, plus that file's anchors: an operator may host
 * such an endpoint on the mesh, and the mesh CA gives
 * an external hop nothing a mesh key would not already need.
 *
 * <p>No client certificate: an external hop never presents this service's mesh identity
 * ({@code javax.net.ssl.keyStore}).
 *
 * <p>Fails closed. A deployment truststore that is named but cannot be read, or a JRE without its roots, throws: an
 * external hop never runs on less trust, or on other trust, than the deployment declared.
 */
public final class EgressTrust {

    private static volatile SSLContext context;

    private EgressTrust() {
    }

    /** The external-hop context of this JVM, built once from its own JRE and its {@code javax.net.ssl.trustStore*}. */
    public static SSLContext sslContext() {
        SSLContext built = context;
        if (built == null) {
            synchronized (EgressTrust.class) {
                built = context;
                if (built == null) {
                    built = sslContext(anchors(jreRoots(), System.getProperty("javax.net.ssl.trustStore"),
                            System.getProperty("javax.net.ssl.trustStorePassword"),
                            System.getProperty("javax.net.ssl.trustStoreType")));
                    context = built;
                }
            }
        }
        return built;
    }

    /** A JDK {@link HttpClient} builder for an external hop: {@link #sslContext()}, everything else the caller's. */
    public static HttpClient.Builder httpClient() {
        return HttpClient.newBuilder().sslContext(sslContext());
    }

    /**
     * The trust managers behind {@link #sslContext()}, for a client that takes trust managers and not a whole context (the
     * AWS SDK's Apache client). Built on every call from this JRE's own roots and the deployment store, and failing closed
     * the same way.
     */
    public static TrustManager[] trustManagers() {
        return trustManagers(anchors(jreRoots(), System.getProperty("javax.net.ssl.trustStore"),
                System.getProperty("javax.net.ssl.trustStorePassword"),
                System.getProperty("javax.net.ssl.trustStoreType")));
    }

    /**
     * The trust of ONE named store: exactly its trusted certificates, none of this JRE's public roots and none
     * of the mesh's. A hop that names its own truststore wants that peer's CA and nothing wider. Fails closed: a store that
     * cannot be read, or yields no trusted certificate (a PKCS12 store opened without its password shows none), throws.
     */
    public static TrustManager[] trustManagers(Path store, String password, String type) {
        try {
            KeyStore anchors = KeyStore.getInstance("PKCS12");
            anchors.load(null, null);
            if (copy(load(store, password, type), "store:", anchors) == 0) {
                throw new IllegalStateException("truststore " + store + " yields no trusted certificate"
                        + " (is its password declared?)");
            }
            return trustManagers(anchors);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("the trust of truststore " + store + " cannot be built: " + e.getMessage(), e);
        }
    }

    /** {@link #trustManagers(Path, String, String)} as a TLS context, for a client that takes one. */
    public static SSLContext sslContext(Path store, String password, String type) {
        return context(trustManagers(store, password, type));
    }

    /** {@code java.home}'s own roots — what {@code javax.net.ssl.trustStore} replaced. */
    static Path jreRoots() {
        return Path.of(System.getProperty("java.home"), "lib", "security", "cacerts");
    }

    /**
     * Every trusted certificate of {@code publicRoots}, then of {@code deploymentStore} when one is named. Package-private
     * so a test judges the anchor set without changing this JVM's system properties.
     */
    static KeyStore anchors(Path publicRoots, String deploymentStore, String password, String type) {
        try {
            KeyStore anchors = KeyStore.getInstance("PKCS12");
            anchors.load(null, null);
            int roots = copy(load(publicRoots, null, null), "jre:", anchors);
            if (roots == 0) {
                throw new IllegalStateException("no public roots in " + publicRoots
                        + ": an external hop would trust nothing but the deployment's own CA");
            }
            if (deploymentStore != null && !deploymentStore.isBlank()
                    && copy(load(Path.of(deploymentStore), password, type), "deployment:", anchors) == 0) {
                // A PKCS12 store opened without its password shows no certificates: the JVM's own default trust is
                // then empty too, and an external hop must not be the one place that carries on regardless.
                throw new IllegalStateException("truststore " + deploymentStore + " yields no trusted certificate"
                        + " (is javax.net.ssl.trustStorePassword set?)");
            }
            return anchors;
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("the external-hop trust cannot be built: " + e.getMessage(), e);
        }
    }

    static SSLContext sslContext(KeyStore anchors) {
        return context(trustManagers(anchors));
    }

    private static TrustManager[] trustManagers(KeyStore anchors) {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(anchors);
            return tmf.getTrustManagers();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("the external-hop trust managers cannot be built: " + e.getMessage(), e);
        }
    }

    private static SSLContext context(TrustManager[] trustManagers) {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, trustManagers, null);
            return ctx;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("the external-hop TLS context cannot be built: " + e.getMessage(), e);
        }
    }

    private static KeyStore load(Path store, String password, String type) throws GeneralSecurityException, IOException {
        if (!Files.isReadable(store)) {
            throw new IOException("truststore " + store + " is not readable");
        }
        char[] pass = password == null ? null : password.toCharArray();
        if (type == null || type.isBlank()) {
            return KeyStore.getInstance(store.toFile(), pass);
        }
        KeyStore ks = KeyStore.getInstance(type);
        try (var in = Files.newInputStream(store)) {
            ks.load(in, pass);
        }
        return ks;
    }

    private static int copy(KeyStore from, String prefix, KeyStore into) throws GeneralSecurityException {
        int n = 0;
        for (String alias : Collections.list(from.aliases())) {
            if (from.isCertificateEntry(alias)) {
                Certificate cert = from.getCertificate(alias);
                into.setCertificateEntry(prefix + alias, cert);
                n++;
            }
        }
        return n;
    }
}
