// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.dappit.iron.port.SecretsProvider;
import de.dappit.iron.service.SecretNotFoundException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Registering an Iceberg datasource writes the records the catalog client reads - the datasource as a pointer,
 * {@code catalogs/<id>} and {@code s3_storage/<id>} - judged by the client's own rules, secrets write-only, nothing guessed.
 * The payload is the web form's (iceberg-form-registration.json).
 */
class IcebergRegistrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The form's payload, with {@code change} applied to its fields. */
    static IcebergTargetConfig formPayload(Consumer<Map<String, String>> change) throws Exception {
        try (InputStream in = IcebergRegistrationTest.class.getResourceAsStream("iceberg-form-registration.json")) {
            JsonNode iceberg = JSON.readTree(in).path("iceberg");
            Map<String, String> fields = new HashMap<>();
            iceberg.fields().forEachRemaining(e -> fields.put(e.getKey(), e.getValue().asText()));
            change.accept(fields);
            return JSON.convertValue(fields, IcebergTargetConfig.class);
        }
    }

    private static IcebergRegistration.Records register(IcebergTargetConfig cfg) {
        return IcebergRegistration.compose("lake-form", cfg, null, null, null, true);
    }

    @Test
    void theFormsPayloadBecomesTheThreeRecordsTheCatalogClientReads() throws Exception {
        IcebergRegistration.Records r = register(formPayload(f -> { }));

        assertThat(r.catalogId()).isEqualTo("lake-form");
        assertThat(r.s3Id()).isEqualTo("lake-form");
        assertThat(r.catalog()).containsEntry("catalogUri", "https://polaris.example.test:8181/api/catalog")
                .containsEntry("catalogName", "lake").containsEntry("warehousePath", "lake")
                .containsEntry("polarisAuthMode", "direct")
                .containsEntry("polarisTokenUri", "https://polaris.example.test:8181/api/catalog/v1/oauth/tokens")
                .containsEntry("polarisClientId", "iron-ingestion")
                .containsEntry("polarisClientSecret", "test-only-catalog-credential")
                .containsEntry("polarisScope", "PRINCIPAL_ROLE:ALL").containsEntry("polarisRealm", "POLARIS")
                .containsEntry("s3Id", "lake-form");
        assertThat(r.objectStore()).containsEntry("endpoint", "https://minio-proxy.example.test:9099")
                .containsEntry("storageProvider", "MINIO").containsEntry("region", "us-east-1")
                .containsEntry("accessKey", "test-only-store-key-id").containsEntry("secretKey", "test-only-store-credential")
                .containsEntry("pathStyleAccess", "true");

        DatasourceRegistryEntry ds = r.datasource();
        assertThat(ds.databaseType()).isEqualTo("ICEBERG");
        assertThat(ds.catalogId()).as("the datasource is a pointer").isEqualTo("lake-form");
        assertThat(ds.iceberg().partitionBy()).as("the form sends no ingestion option, so the entry carries none").isNull();
        assertThat(ds.iceberg().catalogUri()).as("no inline catalog the reader would never read").isNull();
        assertThat(ds.iceberg().polarisClientSecret()).as("no secret on the datasource").isNull();
        assertThat(ds.iceberg().secretKey()).isNull();
        assertThat(ds.iceberg().endpoint()).isNull();
    }

    @Test
    void oidcModeWritesTheOidcFieldsTheCatalogClientReadsInThatMode() throws Exception {
        IcebergRegistration.Records r = register(formPayload(f -> {
            f.put("polarisAuthMode", "OIDC");
            f.put("polarisTokenUri", "https://keycloak.example.test:8443/realms/ironflow/protocol/openid-connect/token");
        }));

        assertThat(r.catalog()).containsEntry("polarisAuthMode", "oidc")
                .containsEntry("oidcTokenUri", "https://keycloak.example.test:8443/realms/ironflow/protocol/openid-connect/token")
                .containsEntry("oidcClientId", "iron-ingestion").containsEntry("oidcClientSecret", "test-only-catalog-credential")
                .containsEntry("oidcScope", "PRINCIPAL_ROLE:ALL")
                .doesNotContainKeys("polarisTokenUri", "polarisClientId", "polarisClientSecret", "polarisScope");
    }

    @Test
    void anAuthModeTheCatalogClientDoesNotReadIsRefusedByName_tokenAmongThem() throws Exception {
        for (String mode : new String[] {"token", "oauth2", "none"}) {
            assertThatThrownBy(() -> register(formPayload(f -> f.put("polarisAuthMode", mode))))
                    .as(mode).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("polarisAuthMode must be direct or oidc");
        }
        assertThatThrownBy(() -> register(formPayload(f -> f.remove("polarisAuthMode"))))
                .hasMessageStartingWith("polarisAuthMode is required");
    }

    @Test
    void plainHttpCatalogAndTokenAddressesAreRefused_showingOnlySchemeAndAuthority() throws Exception {
        assertThatThrownBy(() -> register(formPayload(f -> f.put("catalogUri", "http://polaris:8181/api/catalog"))))
                .hasMessageStartingWith("catalogUri must be https (http://polaris:8181): the catalog hop carries a client credential")
                .hasMessageContaining("APP_INGESTION_ICEBERG_CATALOG_TLS_REQUIRED=false");
        assertThatThrownBy(() -> register(formPayload(f -> f.put("polarisTokenUri", "http://polaris:8181/api/catalog/v1/oauth/tokens"))))
                .hasMessageStartingWith("polarisTokenUri must be https (http://polaris:8181)");
        assertThatThrownBy(() -> register(formPayload(f -> f.put("catalogUri", "https://operator:test-only-embedded@polaris:8181"))))
                .hasMessageStartingWith("catalogUri must be an absolute https address").hasMessageNotContaining("test-only-embedded");
        assertThatThrownBy(() -> register(formPayload(f -> f.put("catalogUri", "polaris:8181/api/catalog"))))
                .hasMessageStartingWith("catalogUri must be an absolute https address");
    }

    /**
     * What a plain-http catalog refusal tells the person to do depends on the plane. A plane that can declare a
     * plain-http catalog (the open-source edition) names the variable that does; one that reads none always requires TLS,
     * so naming it there sent the person to a switch that changed nothing - its refusal says the catalog must be https on this
     * edition. Both sentences are pinned whole, because the web's tests carry them too.
     */
    @Test
    void theRefusalOfAPlainHttpCatalogNamesTheDeclarationOnlyWhereThePlaneCanMakeOne() throws Exception {
        IcebergTargetConfig http = formPayload(f -> f.put("catalogUri", "http://polaris:8181/api/catalog"));

        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", http, null, null, null, true, true))
                .as("the open-source plane, as before").isInstanceOf(IllegalArgumentException.class)
                .hasMessage("catalogUri must be https (http://polaris:8181): the catalog hop carries a client credential "
                        + "(a plane with a plain-http catalog declares it with APP_INGESTION_ICEBERG_CATALOG_TLS_REQUIRED=false)");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", http, null, null, null,
                IcebergRegistration.CatalogHop.TLS_UNLESS_DECLARED, true))
                .as("the explicit form of the same plane").hasMessageContaining("APP_INGESTION_ICEBERG_CATALOG_TLS_REQUIRED=false");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", http, null, null, null,
                IcebergRegistration.CatalogHop.TLS_ALWAYS, true))
                .as("a plane that always requires TLS").isInstanceOf(IllegalArgumentException.class)
                .hasMessage("catalogUri must be https (http://polaris:8181): the catalog hop carries a client credential, "
                        + "so on this edition the catalog must be https")
                .hasMessageNotContaining("APP_INGESTION").hasMessageNotContaining("TLS_REQUIRED");
    }

    @Test
    void theCatalogHopOfAPlaneIsDeclaredByItsSwitch_andOnlyTheDeclaredPlainHopAcceptsHttp() throws Exception {
        assertThat(IcebergRegistration.CatalogHop.declared(true)).isEqualTo(IcebergRegistration.CatalogHop.TLS_UNLESS_DECLARED);
        assertThat(IcebergRegistration.CatalogHop.declared(false)).isEqualTo(IcebergRegistration.CatalogHop.PLAIN_DECLARED);
        IcebergTargetConfig http = formPayload(f -> {
            f.put("catalogUri", "http://polaris:8181/api/catalog");
            f.put("polarisTokenUri", "http://polaris:8181/api/catalog/v1/oauth/tokens");
        });
        IcebergTargetConfig https = formPayload(f -> { });

        assertThat(IcebergRegistration.compose("lake-form", http, null, null, null, IcebergRegistration.CatalogHop.PLAIN_DECLARED, true)
                .catalog()).containsEntry("catalogUri", "http://polaris:8181/api/catalog");
        // an https registration is the same record whichever hop judges it: the hop changes what is refused and what is said, never what is written
        assertThat(IcebergRegistration.compose("lake-form", https, null, null, null, IcebergRegistration.CatalogHop.TLS_ALWAYS, true)
                .catalog()).isEqualTo(IcebergRegistration.compose("lake-form", https, null, null, null, true, true).catalog());
        // the token endpoint is refused on a TLS hop whatever the plane: its words never named a variable
        IcebergTargetConfig httpToken = formPayload(f -> f.put("polarisTokenUri", "http://polaris:8181/api/catalog/v1/oauth/tokens"));
        for (IcebergRegistration.CatalogHop hop : new IcebergRegistration.CatalogHop[] {
                IcebergRegistration.CatalogHop.TLS_UNLESS_DECLARED, IcebergRegistration.CatalogHop.TLS_ALWAYS}) {
            assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", httpToken, null, null, null, hop, true))
                    .as(hop.name()).hasMessage("polarisTokenUri must be https (http://polaris:8181): the token request carries the client secret");
        }
    }

    /**
     * The open-source edition's host plane declares a plain-http catalog (app.ingestion.iceberg.catalog-tls-required,
     * the switch its catalog client reads), so its registration accepts what its client accepts - and nothing more: an
     * address with a user or without a scheme is refused there too.
     */
    @Test
    void aPlainHttpCatalogIsAcceptedOnlyWhereThePlaneDeclaresOne() throws Exception {
        IcebergTargetConfig http = formPayload(f -> {
            f.put("catalogUri", "http://polaris:8181/api/catalog");
            f.put("polarisTokenUri", "http://polaris:8181/api/catalog/v1/oauth/tokens");
        });

        assertThat(IcebergRegistration.compose("lake-form", http, null, null, null, false, true).catalog())
                .containsEntry("catalogUri", "http://polaris:8181/api/catalog")
                .containsEntry("polarisTokenUri", "http://polaris:8181/api/catalog/v1/oauth/tokens");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", http, null, null, null, true, true))
                .hasMessageStartingWith("catalogUri must be https (http://polaris:8181)");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form",
                formPayload(f -> f.put("catalogUri", "http://operator:test-only-embedded@polaris:8181")), null, null, null, false, true))
                .hasMessageStartingWith("catalogUri must be an absolute").hasMessageNotContaining("test-only-embedded");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form",
                formPayload(f -> f.put("polarisTokenUri", "polaris:8181/token")), null, null, null, false, true))
                .hasMessageStartingWith("polarisTokenUri must be an absolute");
    }

    /**
     * The one registration every door runs - it reads what is stored (a definite not-found is "nothing"), and
     * writes the object store, then the catalog, then the pointer, never the inline config no catalog client reads.
     */
    @Test
    void registerWritesTheStoreThenTheCatalogThenThePointer_overWhatIsStored() throws Exception {
        SecretsProvider secrets = mock(SecretsProvider.class);
        when(secrets.readStoredDatasourceEntry("acme", "lake-form")).thenThrow(new SecretNotFoundException("absent"));
        when(secrets.readStoredCatalog("acme", "lake-form")).thenReturn(Optional.empty());
        when(secrets.readStoredS3Storage("acme", "lake-form")).thenReturn(Optional.empty());

        IcebergRegistration.Records written =
                IcebergRegistration.register(secrets, "acme", "lake-form", formPayload(f -> { }), true, true);

        InOrder order = inOrder(secrets);
        order.verify(secrets).writeS3Storage("acme", "lake-form", written.objectStore());
        order.verify(secrets).writeCatalog("acme", "lake-form", written.catalog());
        order.verify(secrets).writeDatasourceEntry("acme", "lake-form", written.datasource());
        assertThat(written.catalog()).containsEntry(IcebergRegistration.REGISTERED_BY, "lake-form");
    }

    @Test
    void registerFollowsTheStoredPointers_andAFailedReadRefusesBeforeAnyWrite() throws Exception {
        SecretsProvider secrets = mock(SecretsProvider.class);
        when(secrets.readStoredDatasourceEntry(null, "lake-form")).thenReturn(
                new DatasourceRegistryEntry("ICEBERG", "", "", null, "shared-cat", null, null));
        when(secrets.readStoredCatalog(null, "shared-cat")).thenReturn(Optional.of(new CatalogConfig("rest",
                "https://polaris.example.test:8181/api/catalog", null, null, "direct", "https://polaris.example.test:8181/api/catalog/v1/oauth/tokens",
                null, null, "iron-ingestion", "stored-catalog-credential", null, null, null, null, null, "shared-store")));
        when(secrets.readStoredS3Storage(null, "shared-store")).thenReturn(Optional.of(new S3StorageConfig(
                "https://minio-proxy.example.test:9099", null, "stored-key-id", "stored-key", null, "MINIO", null)));

        IcebergRegistration.Records written = IcebergRegistration.register(secrets, null, "lake-form",
                formPayload(f -> { f.remove("polarisClientSecret"); f.remove("accessKey"); f.remove("secretKey"); }), true, true);

        verify(secrets).writeS3Storage(eq(null), eq("shared-store"), anyMap());
        verify(secrets).writeCatalog(eq(null), eq("shared-cat"), anyMap());
        assertThat(written.datasource().catalogId()).isEqualTo("shared-cat");
        assertThat(written.catalog()).doesNotContainKey(IcebergRegistration.REGISTERED_BY);

        SecretsProvider refusing = mock(SecretsProvider.class);
        when(refusing.readStoredDatasourceEntry(null, "lake-form")).thenThrow(new IllegalStateException("Vault answered 503"));
        assertThatThrownBy(() -> IcebergRegistration.register(refusing, null, "lake-form", formPayload(f -> { }), true, true))
                .hasMessage("Vault answered 503");
        verify(refusing, never()).writeS3Storage(any(), any(), anyMap());
        verify(refusing, never()).writeDatasourceEntry(any(), any(), any());
    }

    /**
     * A registration reads the records as STORED - a provider that fills an absent catalog or object store from the
     * plane's own declarations (the environment provider) answers that view to the catalog client, never to a registration,
     * which would take it for a stored record, mark nothing it creates and accept a secret only the plane holds.
     */
    @Test
    void registerReadsTheStoredRecords_neverThePlanesFilledView() throws Exception {
        SecretsProvider secrets = mock(SecretsProvider.class);
        when(secrets.readStoredDatasourceEntry(null, "lake-form")).thenThrow(new SecretNotFoundException("absent"));
        when(secrets.readCatalog(null, "lake-form")).thenReturn(Optional.of(new CatalogConfig("rest", null, null, null,
                "direct", null, null, null, null, "plane-catalog-credential", null, null, null, null, null, "plane-store")));
        when(secrets.readStoredCatalog(null, "lake-form")).thenReturn(Optional.empty());
        when(secrets.readStoredS3Storage(null, "lake-form")).thenReturn(Optional.empty());

        IcebergRegistration.Records written = IcebergRegistration.register(secrets, null, "lake-form", formPayload(f -> { }),
                true, true);

        assertThat(written.s3Id()).isEqualTo("lake-form");
        assertThat(written.catalog()).containsEntry(IcebergRegistration.REGISTERED_BY, "lake-form");
        assertThat(written.objectStore()).containsEntry(IcebergRegistration.REGISTERED_BY, "lake-form");
        verify(secrets, never()).readCatalog(any(), any());
        verify(secrets, never()).readS3Storage(any(), any());
        assertThatThrownBy(() -> IcebergRegistration.register(secrets, null, "lake-form",
                formPayload(f -> f.remove("polarisClientSecret")), true, true))
                .hasMessageStartingWith("polarisClientSecret is required: catalogs/lake-form");
    }

    /** A save replaces the whole entry, so what it keeps is what the store holds now: a password or region changed there since the last read stays changed. */
    @Test
    void registerKeepsWhatTheStoreHoldsNow_neverACachedEntry() throws Exception {
        SecretsProvider secrets = mock(SecretsProvider.class);
        when(secrets.readDatasourceEntry("acme", "lake-form")).thenReturn(
                new DatasourceRegistryEntry("ICEBERG", "jdbc:old", "old-user", "old-word", "lake-form", null, null, "us-east-1"));
        when(secrets.readStoredDatasourceEntry("acme", "lake-form")).thenReturn(
                new DatasourceRegistryEntry("ICEBERG", "jdbc:now", "now-user", "now-word", "lake-form", null, null, "eu-central-1"));
        when(secrets.readStoredCatalog("acme", "lake-form")).thenReturn(Optional.empty());
        when(secrets.readStoredS3Storage("acme", "lake-form")).thenReturn(Optional.empty());

        DatasourceRegistryEntry written =
                IcebergRegistration.register(secrets, "acme", "lake-form", formPayload(f -> { }), true, true).datasource();

        assertThat(written.url()).isEqualTo("jdbc:now");
        assertThat(written.username()).isEqualTo("now-user");
        assertThat(written.password()).isEqualTo("now-word");
        assertThat(written.region()).isEqualTo("eu-central-1");
        verify(secrets).writeDatasourceEntry("acme", "lake-form", written);
    }

    /** What a provider that stores the three records answers for the datasource - the reverse of compose. */
    @Test
    void resolvedIsTheRegistrationReadBack_catalogAndStoreFromTheirRecords_optionsFromTheEntry() throws Exception {
        IcebergRegistration.Records r = register(formPayload(f -> f.put("partitionBy", "day(created_at)")));

        IcebergTargetConfig back = IcebergRegistration.resolved(r.catalogView(), r.objectStoreView(), r.datasource().iceberg());

        assertThat(back.catalogUri()).isEqualTo("https://polaris.example.test:8181/api/catalog");
        assertThat(back.polarisClientSecret()).isEqualTo("test-only-catalog-credential");
        assertThat(back.endpoint()).isEqualTo("https://minio-proxy.example.test:9099");
        assertThat(back.secretKey()).isEqualTo("test-only-store-credential");
        assertThat(back.storageProvider()).isEqualTo("MINIO");
        assertThat(back.partitionBy()).isEqualTo("day(created_at)");
        assertThat(IcebergRegistration.resolved(r.catalogView(), r.objectStoreView(), null).partitionBy()).isNull();
    }

    private static IcebergTargetConfig formPayloadOf(String mode) throws Exception {
        return formPayload(f -> {
            f.put("polarisAuthMode", mode);
            if ("oidc".equals(mode)) {
                f.put("polarisTokenUri", "https://keycloak.example.test:8443/realms/ironflow/protocol/openid-connect/token");
                f.put("polarisScope", "openid");
            }
        });
    }

    /** A read of an oidc catalog answered Polaris' own sign-in fields, whatever stood in the oidc ones the client reads. */
    @Test
    void resolvedAnswersTheSignInOfTheStoredMode_notOfTheOtherOneTheRecordAlsoHolds() {
        for (String mode : new String[] {"direct", "oidc", "OIDC"}) {
            CatalogConfig both = new CatalogConfig("rest", "https://polaris.example.test:8181/api/catalog", "lake", "lake", mode,
                    "https://polaris.example.test/token", "POLARIS", null, "polaris-client", "polaris-value", "PRINCIPAL_ROLE:ALL",
                    "https://keycloak.example.test/token", "oidc-client", "oidc-value", "openid", "lake");

            IcebergTargetConfig read = IcebergRegistration.resolved(both,
                    new S3StorageConfig("https://minio-proxy.example.test:9099", "us-east-1", "k", "s", "true", "MINIO", null), null);

            assertThat(new String[] {read.polarisTokenUri(), read.polarisClientId(), read.polarisClientSecret(), read.polarisScope()})
                    .as(mode).containsExactly("direct".equals(mode)
                            ? new String[] {"https://polaris.example.test/token", "polaris-client", "polaris-value", "PRINCIPAL_ROLE:ALL"}
                            : new String[] {"https://keycloak.example.test/token", "oidc-client", "oidc-value", "openid"});
        }
    }

    /** A REST read answers a mask for each secret, and saving what was read stored the mask as the secret. */
    @Test
    void whatAReadAnsweredIsSavedUnchanged_aMaskedSecretKeepsTheStoredOne() throws Exception {
        for (String mode : IcebergRegistration.AUTH_MODES) {
            IcebergRegistration.Records first = register(formPayloadOf(mode));
            IcebergTargetConfig read = IcebergRegistration.resolved(first.catalogView(), first.objectStoreView(), first.datasource().iceberg());
            Map<String, Object> masked = JSON.convertValue(read, new com.fasterxml.jackson.core.type.TypeReference<>() { });
            for (String secret : new String[] {"polarisClientSecret", "accessKey", "secretKey"}) {
                masked.put(secret, "***");
            }

            IcebergRegistration.Records second = IcebergRegistration.compose("lake-form", JSON.convertValue(masked, IcebergTargetConfig.class),
                    first.datasource(), first.catalogView(), first.objectStoreView(), true);

            Map<String, String> catalog = new HashMap<>(first.catalog());
            catalog.putAll(second.catalog());
            Map<String, String> store = new HashMap<>(first.objectStore());
            store.putAll(second.objectStore());
            assertThat(catalog).as(mode + ": the catalog record after the save").isEqualTo(first.catalog());
            assertThat(store).as(mode + ": the object-store record after the save").isEqualTo(first.objectStore());
            assertThat(second.datasource()).as(mode).isEqualTo(first.datasource());
        }
    }

    @Test
    void aMaskIsNoSecret_soWithNoneStoredItIsRefusedByName() throws Exception {
        for (String secret : new String[] {"polarisClientSecret", "accessKey", "secretKey"}) {
            assertThatThrownBy(() -> register(formPayload(f -> f.put(secret, " *** "))))
                    .as(secret).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith(secret + " is required");
        }
    }

    /** An earlier version stored the mask of a read as the client secret. It is none, so a save asks for the secret by name. */
    @Test
    void aMaskStoredAsTheClientSecretCountsAsNoneStored_inEitherMode() throws Exception {
        for (String mode : IcebergRegistration.AUTH_MODES) {
            IcebergRegistration.Records held = register(formPayloadOf(mode));
            CatalogConfig good = held.catalogView();
            boolean oidc = "oidc".equals(mode);
            CatalogConfig masked = new CatalogConfig(good.catalogType(), good.catalogUri(), good.catalogName(), good.warehousePath(), mode,
                    good.polarisTokenUri(), good.polarisRealm(), good.polarisRealmHeaderName(), good.polarisClientId(), oidc ? null : "***",
                    good.polarisScope(), good.oidcTokenUri(), good.oidcClientId(), oidc ? "***" : null, good.oidcScope(), good.s3Id());

            for (String sent : new String[] {"***", ""}) {
                IcebergTargetConfig again = formPayload(f -> {
                    f.put("polarisAuthMode", mode);
                    f.put("polarisClientSecret", sent);
                });
                assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", again, held.datasource(), masked, held.objectStoreView(), true))
                        .as(mode + ", sent '" + sent + "'").isInstanceOf(IllegalArgumentException.class)
                        .hasMessageStartingWith("polarisClientSecret is required: catalogs/lake-form holds no client secret for the " + mode);
            }
            assertThat(IcebergRegistration.compose("lake-form", formPayloadOf(mode), held.datasource(), masked, held.objectStoreView(), true)
                    .catalog()).as(mode + ": given once more, it is stored").containsValue("test-only-catalog-credential");
        }
    }

    /** The same for the object store's two keys, each on its own. */
    @Test
    void aMaskStoredAsAKeyOfTheObjectStoreCountsAsNoneStored() throws Exception {
        IcebergRegistration.Records held = register(formPayload(f -> { }));
        for (String key : new String[] {"accessKey", "secretKey"}) {
            S3StorageConfig good = held.objectStoreView();
            S3StorageConfig masked = new S3StorageConfig(good.endpoint(), good.region(), "accessKey".equals(key) ? "***" : good.accessKey(),
                    "secretKey".equals(key) ? "***" : good.secretKey(), good.pathStyleAccess(), good.storageProvider(), null);

            for (String sent : new String[] {"***", ""}) {
                IcebergTargetConfig again = formPayload(f -> {
                    f.put("accessKey", sent);
                    f.put("secretKey", sent);
                });
                assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", again, held.datasource(), held.catalogView(), masked, true))
                        .as(key + ", sent '" + sent + "'").isInstanceOf(IllegalArgumentException.class)
                        .hasMessageStartingWith(key + " is required: s3_storage/lake-form holds none");
            }
        }
    }

    @Test
    void aPlainHttpObjectStoreIsRefusedUnlessThePlaneDeclaresOne() throws Exception {
        IcebergTargetConfig http = formPayload(f -> f.put("endpoint", "http://minio-proxy:9099"));

        assertThatThrownBy(() -> register(http)).hasMessageStartingWith("endpoint must be https (http://minio-proxy:9099)")
                .hasMessageContaining("APP_INGESTION_S3_TLS_REQUIRED=false");
        assertThat(IcebergRegistration.compose("lake-form", http, null, null, null, false).objectStore())
                .containsEntry("endpoint", "http://minio-proxy:9099");
    }

    @Test
    void everyFieldTheCatalogClientRequiresIsRefusedByNameWhenMissing() throws Exception {
        for (String field : new String[] {"catalogUri", "catalogName", "warehousePath", "polarisTokenUri", "polarisClientId",
                "polarisRealm", "endpoint"}) {
            assertThatThrownBy(() -> register(formPayload(f -> f.put(field, " "))))
                    .as(field).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith(field + " is required");
        }
    }

    @Test
    void secretsAreWriteOnly_omittedKeepsTheStoredOne_noneStoredIsRefused() throws Exception {
        IcebergTargetConfig noSecrets = formPayload(f -> {
            f.remove("polarisClientSecret");
            f.remove("accessKey");
            f.remove("secretKey");
        });
        assertThatThrownBy(() -> register(noSecrets)).hasMessageStartingWith("polarisClientSecret is required: catalogs/lake-form")
                .hasMessageNotContaining("test-only");

        CatalogConfig storedCatalog = new CatalogConfig("rest", "https://polaris.example.test:8181/api/catalog", "lake", "lake",
                "direct", "https://polaris.example.test:8181/api/catalog/v1/oauth/tokens", "POLARIS", null, "iron-ingestion", "stored-only-catalog-credential", null, null, null, null, null,
                "store-1");
        S3StorageConfig storedStore = new S3StorageConfig("https://minio-proxy.example.test:9099", "us-east-1", "stored-key",
                "stored-only-store-credential", "true", "MINIO", null);
        DatasourceRegistryEntry stored = new DatasourceRegistryEntry("ICEBERG", "", "", null, "shared-cat", null, null, "eu-central-1");

        IcebergRegistration.Records kept = IcebergRegistration.compose("lake-form", noSecrets, stored, storedCatalog, storedStore, true);

        assertThat(kept.catalogId()).as("the datasource keeps the catalog it points at").isEqualTo("shared-cat");
        assertThat(kept.s3Id()).as("the catalog keeps the object store it points at").isEqualTo("store-1");
        assertThat(kept.catalog()).doesNotContainKey("polarisClientSecret");
        assertThat(kept.objectStore()).doesNotContainKeys("accessKey", "secretKey");
        assertThat(kept.datasource().region()).as("the residency pin survives").isEqualTo("eu-central-1");
    }

    @Test
    void aStoreWithoutAnEndpointOfItsOwn_gcsOrAzure_needsNoEndpointOrKeys() throws Exception {
        IcebergRegistration.Records r = register(formPayload(f -> {
            f.put("storageProvider", "GCS");
            f.remove("endpoint");
            f.remove("accessKey");
            f.remove("secretKey");
        }));
        assertThat(r.objectStore()).containsEntry("storageProvider", "GCS").doesNotContainKeys("endpoint", "accessKey");
    }

    @Test
    void theViewsAreTheRecordsAsTheCatalogClientReadsThem() throws Exception {
        IcebergRegistration.Records r = register(formPayload(f -> { }));

        assertThat(r.catalogView().catalogUri()).isEqualTo("https://polaris.example.test:8181/api/catalog");
        assertThat(r.catalogView().polarisClientSecret()).isEqualTo("test-only-catalog-credential");
        assertThat(r.catalogView().s3Id()).isEqualTo("lake-form");
        assertThat(r.objectStoreView().endpoint()).isEqualTo("https://minio-proxy.example.test:9099");
        assertThat(r.objectStoreView().storageProvider()).isEqualTo("MINIO");
    }

    // ── what a registration creates goes with the last datasource that reads it ──────────────────────────

    @Test
    void aRegistrationMarksTheRecordsItCreates_neverARecordItWritesOver() throws Exception {
        IcebergRegistration.Records created = register(formPayload(f -> { }));
        assertThat(created.catalog()).containsEntry(IcebergRegistration.REGISTERED_BY, "lake-form");
        assertThat(created.objectStore()).containsEntry(IcebergRegistration.REGISTERED_BY, "lake-form");

        CatalogConfig seeded = new CatalogConfig("rest", "https://polaris.example.test:8181/api/catalog", "lake", "lake",
                "direct", null, "POLARIS", null, "root", "stored-only-catalog-credential", null, null, null, null, null, "minio");
        S3StorageConfig seededStore = new S3StorageConfig("https://minio-proxy.example.test:9099", "us-east-1", "stored-key",
                "stored-only-store-credential", "true", "MINIO", null);
        IcebergRegistration.Records over = IcebergRegistration.compose("lake-form", formPayload(f -> { }),
                new DatasourceRegistryEntry("ICEBERG", "", "", null, "quickstart_catalog", null, null, null),
                seeded, seededStore, true);

        assertThat(over.catalog()).as("a seeded catalog written over stays unmarked").doesNotContainKey(IcebergRegistration.REGISTERED_BY);
        assertThat(over.objectStore()).doesNotContainKey(IcebergRegistration.REGISTERED_BY);
    }

    private static final Map<String, String> MARKED = Map.of(IcebergRegistration.REGISTERED_BY, "lake-form", "s3Id", "lake-form");

    @Test
    void aDeletedDatasourceTakesTheRecordsItsRegistrationCreated_whenNothingElseReadsThem() {
        IcebergRegistration.Removal removal = IcebergRegistration.removal("lake-form", "lake-form", MARKED, "lake-form",
                Map.of(IcebergRegistration.REGISTERED_BY, "lake-form"), Map.of("source-default", "", "target-iceberg",
                        "quickstart_catalog"), Map.of("quickstart_catalog", "minio"));

        assertThat(removal).isEqualTo(new IcebergRegistration.Removal(true, true, java.util.List.of()));
    }

    @Test
    void aSeededCatalogAndObjectStoreSurviveTheDeleteOfTheLastDatasourceThatReadsThem() {
        IcebergRegistration.Removal removal = IcebergRegistration.removal("target-iceberg", "quickstart_catalog",
                Map.of("catalogName", "quickstart_catalog", "s3Id", "minio"), "minio", Map.of("region", "us-east-1"),
                Map.of(), Map.of());

        assertThat(removal.catalog()).isFalse();
        assertThat(removal.objectStore()).isFalse();
        assertThat(removal.kept()).containsExactly(
                "catalogs/quickstart_catalog: not created by a datasource registration (a seeded or hand-written record stays)",
                "s3_storage/minio: not created by a datasource registration (a seeded or hand-written record stays)");
    }

    @Test
    void aCatalogAnotherDatasourceStillReadsStays_andSoDoesItsObjectStore_namingWhoReadsThem() {
        java.util.Map<String, String> others = new java.util.HashMap<>();
        others.put("lake-sr", "lake-form");          // a StarRocks entry on the same catalogId
        others.put("lake-copy", "lake-form");
        others.put("orders", null);                  // a JDBC datasource that reads no catalog
        IcebergRegistration.Removal removal = IcebergRegistration.removal("lake-form", "lake-form", MARKED, "lake-form",
                Map.of(IcebergRegistration.REGISTERED_BY, "lake-form"), others, Map.of());

        assertThat(removal.catalog()).isFalse();
        assertThat(removal.objectStore()).isFalse();
        assertThat(removal.kept()).containsExactly(
                "catalogs/lake-form: still read by datasource 'lake-copy', datasource 'lake-sr'",
                "s3_storage/lake-form: still read by catalog 'lake-form' (it stays)");
    }

    @Test
    void anObjectStoreAnotherCatalogOrADatasourceOfItsOwnIdReadsStays_theCatalogGoes() {
        IcebergRegistration.Removal readByCatalog = IcebergRegistration.removal("lake-form", "lake-form", MARKED, "lake-form",
                Map.of(IcebergRegistration.REGISTERED_BY, "lake-form"), Map.of(), Map.of("other-cat", "lake-form"));
        assertThat(readByCatalog.catalog()).isTrue();
        assertThat(readByCatalog.objectStore()).isFalse();
        assertThat(readByCatalog.kept()).containsExactly("s3_storage/lake-form: still read by catalog 'other-cat'");

        IcebergRegistration.Removal readByTarget = IcebergRegistration.removal("lake-form", "cat-1",
                Map.of(IcebergRegistration.REGISTERED_BY, "lake-form", "s3Id", "staging"), "staging",
                Map.of(IcebergRegistration.REGISTERED_BY, "lake-form"), Map.of("staging", ""), Map.of());
        assertThat(readByTarget.catalog()).isTrue();
        assertThat(readByTarget.kept())
                .containsExactly("s3_storage/staging: still read by datasource 'staging' (it reads the object store of its own id)");
    }

    /** The two maps hold the client secret and both keys of the object store. */
    @Test
    void theRecordsPrintNoCredential_andStillSayWhatWasRegistered() throws Exception {
        for (String mode : new String[] {"direct", "oidc"}) {
            assertThat(register(formPayload(f -> f.put("polarisAuthMode", mode))).toString())
                    .doesNotContain("test-only-catalog-credential", "test-only-store-credential", "test-only-store-key-id")
                    .contains("catalogUri=https://polaris.example.test:8181/api/catalog", "ClientSecret=***", "accessKey=***", "secretKey=***",
                            "region=us-east-1", "catalogId=lake-form");
        }
    }

    @Test
    void aDatasourceWhoseRecordsAreNotStoredRemovesNothingElse() {
        assertThat(IcebergRegistration.removal("lake-form", "lake-form", null, "lake-form", null, Map.of(), Map.of()))
                .isEqualTo(new IcebergRegistration.Removal(false, false, java.util.List.of()));
    }

    // ── a kept secret stays with the address it was given for ────────────────────────────────────────────

    private static final DatasourceRegistryEntry LAKE = new DatasourceRegistryEntry("ICEBERG", "", "", null, "lake-form", null, null, null);

    /** The form's payload as a page sends a saved datasource back: each secret masked or left out. */
    private static IcebergTargetConfig savedAgain(String secret, Consumer<Map<String, String>> change) throws Exception {
        return formPayload(f -> {
            for (String field : new String[] {"polarisClientSecret", "accessKey", "secretKey"}) {
                f.put(field, secret);
            }
            change.accept(f);
        });
    }

    /** A record that holds both sign-ins, so a changed mode finds a stored secret too. */
    private static CatalogConfig lakeCatalog(String mode) {
        String token = "https://polaris.example.test:8181/api/catalog/v1/oauth/tokens";
        return new CatalogConfig("rest", " https://polaris.example.test:8181/api/catalog ", "lake", "lake", mode, token, "POLARIS", null,
                "iron-ingestion", "kept-catalog-credential", null, token, "iron-ingestion", "kept-catalog-credential", null, "lake-form");
    }

    private static S3StorageConfig lakeStore(String provider) {
        return new S3StorageConfig("https://minio-proxy.example.test:9099", "us-east-1", "kept-store-key", "kept-store-credential", "true",
                provider, null);
    }

    @Test
    void aStoredClientSecretIsDemandedAgainWhenAnythingItWasGivenForChanges_namingTheField() throws Exception {
        Map<String, String> changes = Map.of("polarisTokenUri", "https://elsewhere.example.test/token", "catalogUri",
                "https://elsewhere.example.test/api/catalog", "polarisClientId", "another-client", "polarisAuthMode", "other");
        for (String mode : IcebergRegistration.AUTH_MODES) {
            for (String sent : new String[] {"***", ""}) {
                assertThat(IcebergRegistration.compose("lake-form", savedAgain(sent, f -> f.put("polarisAuthMode", mode)), LAKE,
                        lakeCatalog(mode), lakeStore("MINIO"), true).catalog())
                        .as("nothing changed: the stored secret is kept").doesNotContainKeys("polarisClientSecret", "oidcClientSecret");
                for (Map.Entry<String, String> change : changes.entrySet()) {
                    String value = "other".equals(change.getValue()) ? ("oidc".equals(mode) ? "direct" : "oidc") : change.getValue();
                    assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", savedAgain(sent, f -> {
                        f.put("polarisAuthMode", mode);
                        f.put(change.getKey(), value);
                    }), LAKE, lakeCatalog(mode), lakeStore("MINIO"), true)).as(mode + " " + change.getKey() + " sent '" + sent + "'")
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageStartingWith("polarisClientSecret is required again: " + change.getKey() + " changed")
                            .hasMessageNotContaining("kept-");
                }
            }
        }
    }

    @Test
    void theStoredKeysOfAnObjectStoreAreDemandedAgainWhenItsEndpointOrProviderChanges() throws Exception {
        Map<String, String> changes = Map.of("endpoint", "https://elsewhere.example.test:9000", "storageProvider", "IRONBUCKET");
        for (Map.Entry<String, String> change : changes.entrySet()) {
            for (String key : new String[] {"accessKey", "secretKey"}) {
                IcebergTargetConfig again = savedAgain("***", f -> {
                    f.put(change.getKey(), change.getValue());
                    f.put("accessKey".equals(key) ? "secretKey" : "accessKey", "given-anew");
                });
                assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", again, LAKE, lakeCatalog("direct"), lakeStore("MINIO"), true))
                        .as(change.getKey() + " " + key).isInstanceOf(IllegalArgumentException.class)
                        .hasMessageStartingWith(key + " is required again: " + change.getKey() + " changed").hasMessageNotContaining("kept-")
                        .hasMessageNotContaining("given-anew");
            }
        }
        // a store outside the S3 family needs no key, so none is demanded: the stored ones are emptied, they do not follow
        IcebergTargetConfig azure = savedAgain("", f -> f.put("storageProvider", "AZURE_BLOB"));
        assertThat(IcebergRegistration.compose("lake-form", azure, LAKE, lakeCatalog("direct"), lakeStore("MINIO"), true).objectStore())
                .containsEntry("accessKey", "").containsEntry("secretKey", "");
        assertThat(IcebergRegistration.compose("lake-form", azure, LAKE, lakeCatalog("direct"), lakeStore("AZURE_BLOB"), true).objectStore())
                .as("the same store keeps them").doesNotContainKeys("accessKey", "secretKey");
    }

    @Test
    void aNewDatasourceNeverUsesASecretAlreadyStoredUnderItsId() throws Exception {
        DatasourceRegistryEntry jdbc = new DatasourceRegistryEntry("POSTGRESQL", "jdbc:postgresql://h/db", "u", "p", null, null, null, null);
        for (DatasourceRegistryEntry stored : new DatasourceRegistryEntry[] {null, jdbc}) {
            assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", savedAgain("***", f -> { }), stored, lakeCatalog("direct"),
                    lakeStore("MINIO"), true)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("polarisClientSecret is required: this Iceberg datasource is new").hasMessageNotContaining("kept-");
            assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", savedAgain("***", f -> f.put("polarisClientSecret", "mine")),
                    stored, lakeCatalog("direct"), lakeStore("MINIO"), true)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("accessKey is required: this Iceberg datasource is new").hasMessageNotContaining("kept-");
        }
    }

    /** An object store whose login is an exchange at a token service holds a client secret no form can give again. */
    @Test
    void anObjectStoreWithATokenExchangeKeepsItsLoginOnlyAtItsOwnEndpoint() throws Exception {
        S3StorageConfig sts = new S3StorageConfig("https://minio-proxy.example.test:9099", "us-east-1", null, null, "true", "MINIO", null, "sts",
                "https://keycloak.example.test/token", "store-client", "kept-exchange-credential", null, null, null);

        assertThat(IcebergRegistration.compose("lake-form", savedAgain("", f -> { }), LAKE, lakeCatalog("direct"), sts, true).objectStore())
                .doesNotContainKeys("accessKey", "secretKey");
        IcebergTargetConfig moved = savedAgain("given", f -> f.put("endpoint", "https://elsewhere.example.test:9000"));
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", moved, LAKE, lakeCatalog("direct"), sts, true))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("endpoint changed, and s3_storage/lake-form signs in by a token exchange")
                .hasMessageNotContaining("kept-");
        assertThatThrownBy(() -> IcebergRegistration.compose("lake-form", savedAgain("given", f -> { }), null, lakeCatalog("direct"), sts, true))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("this Iceberg datasource is new, and s3_storage/lake-form");
    }
}
