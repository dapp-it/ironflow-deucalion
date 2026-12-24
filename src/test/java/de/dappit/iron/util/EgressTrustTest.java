// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The mesh truststore holds the mesh CA alone, so a hop that leaves the mesh takes its public roots from
 * {@link EgressTrust} — this JRE's own, plus the deployment's anchors — and never runs on less than declared.
 */
class EgressTrustTest {

    private static final String STORE_PASS = "changeit";

    @TempDir
    static Path dir;

    /** A mesh-like root: a throwaway self-signed CA, minted by this JDK's keytool into the test's temp dir. */
    private static X509Certificate meshRoot;

    /** A deployment truststore holding {@link #meshRoot} only, as pki-bootstrap.sh builds truststore.p12. */
    private static Path meshStore;

    @BeforeAll
    static void meshCa() throws Exception {
        Path ca = dir.resolve("ca.p12");
        Path pem = dir.resolve("root.pem");
        keytool("-genkeypair", "-alias", "root", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=EgressTrustTest Mesh Root", "-ext", "bc:c", "-validity", "2",
                "-keystore", ca.toString(), "-storetype", "PKCS12", "-storepass", STORE_PASS);
        keytool("-exportcert", "-rfc", "-alias", "root", "-file", pem.toString(),
                "-keystore", ca.toString(), "-storetype", "PKCS12", "-storepass", STORE_PASS);
        try (InputStream in = Files.newInputStream(pem)) {
            meshRoot = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        KeyStore mesh = KeyStore.getInstance("PKCS12");
        mesh.load(null, null);
        mesh.setCertificateEntry("iron-root", meshRoot);
        meshStore = dir.resolve("truststore.p12");
        try (var out = Files.newOutputStream(meshStore)) {
            mesh.store(out, STORE_PASS.toCharArray());
        }
    }

    private static void keytool(String... args) throws Exception {
        List<String> cmd = new java.util.ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        cmd.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(out).isZero();
    }

    private static Set<Certificate> certificates(KeyStore ks) throws Exception {
        return Collections.list(ks.aliases()).stream().map(a -> {
            try {
                return ks.getCertificate(a);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).collect(Collectors.toSet());
    }

    private static Set<Certificate> jreRoots() throws Exception {
        return certificates(KeyStore.getInstance(EgressTrust.jreRoots().toFile(), (char[]) null));
    }

    @Test
    void anExternalHopTrustsThisJresPublicRoots_andTheDeploymentsMeshCa() throws Exception {
        KeyStore anchors = EgressTrust.anchors(EgressTrust.jreRoots(), meshStore.toString(), STORE_PASS, null);

        Set<Certificate> trusted = certificates(anchors);
        Set<Certificate> publicRoots = jreRoots();
        assertThat(publicRoots).as("this JRE ships public roots").hasSizeGreaterThan(50);
        assertThat(trusted).containsAll(publicRoots).contains(meshRoot).hasSize(publicRoots.size() + 1);

        // what a TLS handshake consults: the trust manager the context is built on
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(anchors);
        X509TrustManager tm = (X509TrustManager) tmf.getTrustManagers()[0];
        assertThat(Arrays.asList(tm.getAcceptedIssuers())).contains(meshRoot).hasSize(publicRoots.size() + 1);
        assertThat(EgressTrust.sslContext(anchors).getProtocol()).isEqualTo("TLS");
    }

    @Test
    void theRootsComeFromJavaHome_neverFromTheReplacingTrustStoreProperty() throws Exception {
        // The mesh truststore REPLACES the JRE's roots for this JVM's default trust; the external hop reads them back
        // from java.home, whatever that property names.
        assertThat(EgressTrust.jreRoots()).isEqualTo(
                Path.of(System.getProperty("java.home"), "lib", "security", "cacerts"));
        KeyStore withoutDeployment = EgressTrust.anchors(EgressTrust.jreRoots(), null, null, null);
        assertThat(certificates(withoutDeployment)).isEqualTo(jreRoots()).doesNotContain(meshRoot);
        assertThat(certificates(EgressTrust.anchors(EgressTrust.jreRoots(), " ", null, null))).isEqualTo(jreRoots());
    }

    @Test
    void failsClosed_aNamedStoreThatCannotBeRead_orHoldsNothing_orNoPublicRoots() throws Exception {
        assertThatThrownBy(() -> EgressTrust.anchors(EgressTrust.jreRoots(), dir.resolve("absent.p12").toString(),
                STORE_PASS, null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("absent.p12");
        assertThatThrownBy(() -> EgressTrust.anchors(EgressTrust.jreRoots(), meshStore.toString(), "not-the-pass",
                null)).isInstanceOf(IllegalStateException.class);
        // opened without its password, a PKCS12 store shows no certificate — the JVM's own default trust would be
        // empty too, and the external hop must not be the one place that carries on
        assertThatThrownBy(() -> EgressTrust.anchors(EgressTrust.jreRoots(), meshStore.toString(), null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("yields no trusted certificate");
        assertThatThrownBy(() -> EgressTrust.anchors(meshStore, null, null, null))
                .as("a 'JRE root store' that holds nothing readable").isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no public roots");
        assertThatThrownBy(() -> EgressTrust.anchors(dir.resolve("no-cacerts"), null, null, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anExplicitStoreTypeIsHonoured() throws Exception {
        assertThat(certificates(EgressTrust.anchors(EgressTrust.jreRoots(), meshStore.toString(), STORE_PASS,
                "PKCS12"))).contains(meshRoot);
    }

    @Test
    void aNamedStoreIsTrustedAlone_noPublicRootAndNoOtherAnchor() throws Exception {
        X509TrustManager only = (X509TrustManager) EgressTrust.trustManagers(meshStore, STORE_PASS, null)[0];

        assertThat(Arrays.asList(only.getAcceptedIssuers())).containsExactly(meshRoot);
        assertThat(EgressTrust.sslContext(meshStore, STORE_PASS, "PKCS12").getProtocol()).isEqualTo("TLS");
        X509TrustManager shared = (X509TrustManager) EgressTrust.trustManagers()[0];
        assertThat(Set.<Certificate>of(shared.getAcceptedIssuers())).as("the shared external-hop trust keeps the JRE roots")
                .containsAll(jreRoots()).hasSizeGreaterThan(50);
    }

    @Test
    void aNamedStoreFailsClosed_unreadable_wrongPassword_orOpenedWithoutItsPassword() {
        assertThatThrownBy(() -> EgressTrust.trustManagers(dir.resolve("absent.p12"), STORE_PASS, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("absent.p12");
        assertThatThrownBy(() -> EgressTrust.trustManagers(meshStore, "not-the-pass", null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> EgressTrust.trustManagers(meshStore, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("yields no trusted certificate");
    }

    @Test
    void theProcessContextIsBuiltOnce_andTheHttpClientCarriesIt() {
        assertThat(EgressTrust.sslContext()).isSameAs(EgressTrust.sslContext());
        assertThat(EgressTrust.httpClient().build().sslContext()).isSameAs(EgressTrust.sslContext());
    }
}
