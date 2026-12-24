// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import de.dappit.iron.model.DatasourceRegistryEntry;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.verification.VerificationMode;

/**
 * The port's scoped registry reads, lists, writes and deletes. A provider that does not
 * override one cannot resolve under a tenant's own scope, so it REFUSES a non-blank scope by name; delegating to the
 * scope-less method (what these defaults did) answers a tenant from the PLATFORM's entries, and lets a tenant's write or
 * delete land on the platform's. Only the Vault adapter overrides them. A null or blank scope is the single-tenant
 * default and stays exactly the scope-less call.
 */
class SecretsProviderTenantScopeTest {

    /** A secret that must appear in no refusal message: the refusal names the entry and the scope, never a value. */
    private static final String PASSWORD = "s3cr3t-pw-2064";
    private static final String SECRET_KEY = "s3cr3t-key-2064";

    private static final DatasourceRegistryEntry ENTRY = new DatasourceRegistryEntry("POSTGRESQL",
            "jdbc:postgresql://db:5432/app", "app", PASSWORD);

    /** One scoped default: how to call it under {@code scope}, and how to verify its scope-less sibling was (not) called. */
    private record Case(String id, ScopedCall scoped, ScopeLessVerify scopeLess) {
    }

    @FunctionalInterface
    private interface ScopedCall {
        Object call(SecretsProvider p, String scope);
    }

    @FunctionalInterface
    private interface ScopeLessVerify {
        void verify(SecretsProvider p, VerificationMode mode);
    }

    private static Named<Case> named(String method, String id, ScopedCall scoped, ScopeLessVerify scopeLess) {
        return Named.of(method, new Case(id, scoped, scopeLess));
    }

    /** Every scoped default, one case each, so a mutant of one default fails exactly its own case. */
    private static Stream<Named<Case>> cases() {
        return Stream.of(
                named("readDatasourceEntry(tenant, id)", "pg-main", (p, s) -> p.readDatasourceEntry(s, "pg-main"),
                        (p, m) -> verify(p, m).readDatasourceEntry("pg-main")),
                named("listDatasourceIds(scope)", null, (p, s) -> p.listDatasourceIds(s),
                        (p, m) -> verify(p, m).listDatasourceIds()),
                named("writeDatasourceEntry(scope, id, entry)", "pg-main", (p, s) -> {
                    p.writeDatasourceEntry(s, "pg-main", ENTRY);
                    return null;
                }, (p, m) -> verify(p, m).writeDatasourceEntry("pg-main", ENTRY)),
                named("deleteDatasourceEntry(scope, id)", "pg-main", (p, s) -> p.deleteDatasourceEntry(s, "pg-main"),
                        (p, m) -> verify(p, m).deleteDatasourceEntry("pg-main")),
                named("listIcebergTargetIds(scope)", null, (p, s) -> p.listIcebergTargetIds(s),
                        (p, m) -> verify(p, m).listIcebergTargetIds()),
                named("readIcebergTarget(tenant, id)", "lake", (p, s) -> p.readIcebergTarget(s, "lake"),
                        (p, m) -> verify(p, m).readIcebergTarget("lake")),
                named("deleteIcebergTarget(scope, id)", "lake", (p, s) -> p.deleteIcebergTarget(s, "lake"),
                        (p, m) -> verify(p, m).deleteIcebergTarget("lake")),
                named("readCatalog(tenant, id)", "polaris", (p, s) -> p.readCatalog(s, "polaris"),
                        (p, m) -> verify(p, m).readCatalog("polaris")));
    }

    private static SecretsProvider provider() {
        return mock(SecretsProvider.class, CALLS_REAL_METHODS);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void aNonBlankScopeIsRefusedByName_neverAnsweredFromThePlatformsEntries(Case c) {
        SecretsProvider p = provider();

        assertThatThrownBy(() -> c.scoped().call(p, "acme"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("tenant scope 'acme'")
                .hasMessageContaining("platform scope");
        assertThatThrownBy(() -> c.scoped().call(p, "acme/prod")).isInstanceOf(UnsupportedOperationException.class);
        c.scopeLess().verify(p, never());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void theRefusalNamesTheEntry_andNoSecret(Case c) {
        SecretsProvider p = provider();

        assertThatThrownBy(() -> c.scoped().call(p, "acme"))
                .satisfies(refusal -> {
                    assertThat(refusal.getMessage()).doesNotContain(PASSWORD).doesNotContain(SECRET_KEY)
                            .doesNotContain("password").doesNotContain("secretKey");
                    if (c.id() != null) {
                        assertThat(refusal.getMessage()).contains("'" + c.id() + "'");
                    }
                });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void aNullOrBlankScopeIsTheSingleTenantDefault_exactlyTheScopeLessCall(Case c) {
        SecretsProvider p = provider();

        c.scoped().call(p, null);
        c.scoped().call(p, "");
        c.scoped().call(p, "  ");

        c.scopeLess().verify(p, times(3));
    }
}
