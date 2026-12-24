// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.util.EgressTrust;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A hop whose peer is outside the mesh declares its trust on its own record — mesh (the default, closed),
 * public (this JRE's roots) or one named truststore — and nothing about the declaration is guessed.
 */
class HopTrustTest {

    private static final String PASS = "changeit";

    @TempDir
    static Path dir;

    private static X509Certificate peerCa;
    private static Path store;

    @BeforeAll
    static void aStoreHoldingOnePeerCa() throws Exception {
        Path keys = dir.resolve("peer.p12");
        Path pem = dir.resolve("peer.pem");
        keytool("-genkeypair", "-alias", "peer", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=HopTrustTest Peer CA", "-ext", "bc:c", "-validity", "2",
                "-keystore", keys.toString(), "-storetype", "PKCS12", "-storepass", PASS);
        keytool("-exportcert", "-rfc", "-alias", "peer", "-file", pem.toString(),
                "-keystore", keys.toString(), "-storetype", "PKCS12", "-storepass", PASS);
        try (InputStream in = Files.newInputStream(pem)) {
            peerCa = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("peer-ca", peerCa);
        store = dir.resolve("peer-truststore.p12");
        try (var out = Files.newOutputStream(store)) {
            trust.store(out, PASS.toCharArray());
        }
    }

    private static void keytool(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        cmd.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(out).isZero();
    }

    private static HopTrust declared(Map<String, String> record) {
        return HopTrust.declared(record::get, "s3_storage/x");
    }

    private static Map<String, String> record(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static List<java.security.cert.X509Certificate> accepted(javax.net.ssl.TrustManager[] tms) {
        return Arrays.asList(((X509TrustManager) tms[0]).getAcceptedIssuers());
    }

    @Test
    void aRecordThatDeclaresNothingTakesTheMeshTrust_theJvmsOwn() {
        HopTrust trust = declared(record());

        assertThat(trust).isEqualTo(HopTrust.MESH);
        assertThat(trust.viaMesh()).isTrue();
        assertThat(trust.trustManagers()).as("null: the client keeps the JVM's own trust").isNull();
        assertThat(trust.sslContext()).isNull();
        assertThat(trust.toProperties("p.")).isEmpty();
        assertThat(declared(record("trust", " "))).as("a blank mode is no declaration").isEqualTo(HopTrust.MESH);
    }

    @Test
    void theModesAreCaseInsensitive_andPublicIsEgressTrust() {
        assertThat(declared(record("trust", "mesh"))).isEqualTo(HopTrust.MESH);
        HopTrust pub = declared(record("trust", " Public "));

        assertThat(pub).isEqualTo(HopTrust.PUBLIC);
        assertThat(pub.viaMesh()).isFalse();
        assertThat(accepted(pub.trustManagers())).as("this JRE's public roots").hasSizeGreaterThan(50);
        assertThat(pub.sslContext()).isSameAs(EgressTrust.sslContext());
    }

    @Test
    void aStoreTrustsExactlyThatStore_notThePublicRootsAndNotTheMesh() {
        HopTrust trust = declared(record("trust", "store", "trustStore", store.toString(),
                "trustStorePassword", PASS, "trustStoreType", "PKCS12"));

        assertThat(trust.mode()).isEqualTo(HopTrust.Mode.STORE);
        assertThat(accepted(trust.trustManagers())).containsExactly(peerCa);
        assertThat(trust.sslContext()).isNotNull();
        // the type is optional: the JDK detects a PKCS12 file
        assertThat(accepted(declared(record("trust", "store", "trustStore", store.toString(),
                "trustStorePassword", PASS)).trustManagers())).containsExactly(peerCa);
    }

    @Test
    void aStoreThatCannotBeReadOrHoldsNothingFailsClosed_atUse() {
        HopTrust absent = HopTrust.store(dir.resolve("absent.p12").toString(), PASS, null);
        HopTrust wrongPassword = HopTrust.store(store.toString(), "not-the-pass", null);
        HopTrust noPassword = HopTrust.store(store.toString(), null, null);

        assertThatThrownBy(absent::trustManagers).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("absent.p12");
        assertThatThrownBy(wrongPassword::trustManagers).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(noPassword::trustManagers).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("yields no trusted certificate");
        assertThatThrownBy(absent::sslContext).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aHalfOrUnknownDeclarationIsRefusedByName_neverIgnored() {
        assertThatThrownBy(() -> declared(record("trust", "private")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("s3_storage/x").hasMessageContaining("unknown trust 'private'");
        assertThatThrownBy(() -> declared(record("trust", "store")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("names no truststore");
        assertThatThrownBy(() -> declared(record("trustStore", store.toString())))
                .as("a store beside no mode would be ignored")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no trust is declared");
        assertThatThrownBy(() -> declared(record("trustStorePassword", PASS)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> declared(record("trust", "public", "trustStore", store.toString())))
                .as("public already means the JRE's roots plus the deployment store")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("trust=store");
        assertThatThrownBy(() -> declared(record("trust", "mesh", "trustStorePassword", PASS)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void thePasswordNeverReachesAToString() {
        HopTrust trust = HopTrust.store(store.toString(), "hunter2-secret-value", "PKCS12");

        assertThat(trust.toString()).contains("store").contains(store.toString())
                .doesNotContain("hunter2-secret-value");
    }

    @Test
    void theDeclarationSurvivesAPropertyMap_underAPrefix() {
        HopTrust trust = HopTrust.store(store.toString(), PASS, "PKCS12");

        Map<String, String> props = trust.toProperties("iron.hop-trust.catalog.");
        assertThat(props).containsEntry("iron.hop-trust.catalog.trust", "store")
                .containsEntry("iron.hop-trust.catalog.trustStore", store.toString())
                .containsEntry("iron.hop-trust.catalog.trustStorePassword", PASS)
                .containsEntry("iron.hop-trust.catalog.trustStoreType", "PKCS12");
        assertThat(HopTrust.fromProperties(props, "iron.hop-trust.catalog.", "catalog c")).isEqualTo(trust);
        assertThat(HopTrust.fromProperties(props, "iron.hop-trust.object-store.", "catalog c"))
                .as("another prefix is another hop's declaration").isEqualTo(HopTrust.MESH);
        assertThat(HopTrust.fromProperties(HopTrust.PUBLIC.toProperties("p."), "p.", "x")).isEqualTo(HopTrust.PUBLIC);
    }
}
