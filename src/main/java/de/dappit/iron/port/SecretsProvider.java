// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.model.CatalogConfig;
import de.dappit.iron.model.DatasourceRegistryEntry;
import de.dappit.iron.model.IcebergTargetConfig;
import de.dappit.iron.model.S3StorageConfig;
import de.dappit.iron.model.VersionedSecret;
import de.dappit.iron.util.OneLine;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Port abstraction for secret/credential storage: the open edition brings an env-var and a Postgres-backed adapter, and an
 * adapter to a secret store implements it alike.
 */
public interface SecretsProvider {

    boolean isEnabled();

    DatasourceRegistryEntry readDatasourceEntry(String datasourceId);

    /**
     * Tenant-scoped datasource read. A {@code null}/blank {@code tenant} means "the configured default
     * tenant", so the single-tenant path is exactly {@link #readDatasourceEntry(String)}. A non-blank tenant is REFUSED by
     * default: a provider that cannot resolve under a tenant's own scope must not answer from the platform's
     * registry, which is what delegating would do. A multi-tenant Vault adapter overrides this to resolve the secret under a
     * per-tenant base-path.
     */
    default DatasourceRegistryEntry readDatasourceEntry(String tenant, String datasourceId) {
        if (isPlatformScope(tenant)) {
            return readDatasourceEntry(datasourceId);
        }
        throw refusedRead("read the datasource entry '" + datasourceId + "'", tenant);
    }

    /**
     * {@link #readDatasourceEntry(String, String)} for a WRITE: the entry as it is stored now, never a cached copy. A write
     * replaces the whole record, so what it keeps of the stored entry (a password the request omits) must be what is there,
     * or a change made in the store since the last read is undone without a word. A provider that caches reads
     * overrides this; one that does not answers with its ordinary read.
     */
    default DatasourceRegistryEntry readStoredDatasourceEntry(String tenant, String datasourceId) {
        return readDatasourceEntry(tenant, datasourceId);
    }

    /**
     * The reserved subject under which the SINGLE-TENANT DEFAULT scope declares its region
     * ({@code tenants/_default#region}). {@link #readTenantRegion} and
     * {@link #hasTenantBinding} answer for a blank scope from this key, and an operator declares it through the same
     * {@code writeTenantRegion} write as any tenant. No tenant may be named this: the resolve guard refuses it.
     */
    String DEFAULT_SCOPE_BINDING = "_default";

    /**
     * The tenant's declared REGION ({@code tenants/{tenant}#region}), or null when the tenant has none:
     * an operator-written unpin and a scope with no binding at all both read null here (a blank scope is the
     * single-tenant default, answered from {@link #DEFAULT_SCOPE_BINDING}). The difference is
     * {@link #hasTenantBinding}, which {@code RegionResidencyGuard#checkTenant} asks before it reads null as
     * unconstrained: unpinned is an answer only when an operator writes it.
     *
     * <p>Read through the same secrets plane as everything else rather than a config property: a residency
     * binding an operator can set per service is not a binding, it is a suggestion.
     */
    default String readTenantRegion(String tenant) {
        return null;
    }

    /**
     * Whether the tenant has a binding at ALL ({@code tenants/{tenant}} exists): pinned, marked unpinned, or
     * explicitly unpinned (an empty region). {@link #readTenantRegion} answers null for the last as for "no binding",
     * and the callers that must tell the two apart — the resolve guard (no binding is refused) and one
     * that only reports what a tenant has — ask this. A failure propagates, as on the
     * read: "could not tell" is never "there is none". The default answers from {@link #readTenantRegion}.
     */
    default boolean hasTenantBinding(String tenant) {
        return readTenantRegion(tenant) != null;
    }

    /**
     * The blob POLICY governing a storage target, as raw JSON, or null when the target has none.
     *
     * <p>Read through the same secrets plane as the target's connection details, for the reason stated
     * above about residency: an authorization policy an operator can set per service is not a policy, it
     * is a suggestion. It also keeps one target's configuration in one place, so nobody has to know that
     * credentials live here and rules live somewhere else.
     *
     * <p>Null means NO POLICY, which the evaluator treats as DENY — not as "unrestricted". Forgetting to
     * write a policy must never be the most permissive state in the system.
     *
     * <p>The default returns null: a provider that keeps no policies has none.
     */
    default String readBlobPolicyJson(String tenant, String targetId) {
        return null;
    }

    /**
     * Bind {@code tenant} to {@code region}, or UNPIN it with a null/blank region.
     *
     * <p>Refusing by default rather than silently succeeding: a provider that cannot persist the binding must
     * not let an operator believe residency was switched on. A no-op default here would produce the worst
     * possible outcome — an API that returns 200, a tenant that reads back UNPINNED, and a fail-closed guard
     * that therefore allows everything.
     */
    default void writeTenantRegion(String tenant, String region) {
        throw new UnsupportedOperationException(
                "this secrets provider cannot persist a tenant→region binding");
    }

    List<String> listDatasourceIds();

    /**
     * Org/tenant-scoped datasource listing — lists ids under the combined {@code scope}'s Vault base-path
     * (see {@link OrgContextPort#vaultScope}). A null/blank scope is the single-org default and is exactly
     * {@link #listDatasourceIds()}; a non-blank scope is REFUSED by default, because delegating would list the
     * platform's ids as the tenant's.
     */
    default List<String> listDatasourceIds(String scope) {
        if (isPlatformScope(scope)) {
            return listDatasourceIds();
        }
        throw refusedRead("list the datasource ids", scope);
    }

    void writeDatasourceEntry(String datasourceId, DatasourceRegistryEntry entry);

    /**
     * Org/tenant-scoped datasource write — persists under the combined {@code scope}'s Vault base-path
     * (see {@link OrgContextPort#vaultScope}), so an upsert lands where the scoped read/list looks. A null/blank scope is the
     * single-org default (exactly {@link #writeDatasourceEntry(String, DatasourceRegistryEntry)}); a non-blank scope is
     * REFUSED by default, because delegating would write a tenant's entry over the platform's.
     */
    default void writeDatasourceEntry(String scope, String datasourceId, DatasourceRegistryEntry entry) {
        if (isPlatformScope(scope)) {
            writeDatasourceEntry(datasourceId, entry);
            return;
        }
        throw refusedWrite("write the datasource entry '" + datasourceId + "'", scope);
    }

    List<String> listIcebergTargetIds();

    /**
     * Org/tenant-scoped Iceberg-target listing (mirrors {@link #listDatasourceIds(String)}).
     *
     * <p>An entry the caller's scope may not read (a 403) or that was deleted since the list (a 404) is left out; any
     * other failure to read an entry propagates and refuses the whole listing, naming the datasource — a shorter
     * list is read as the truth, so an outage must not shorten it. A null/blank scope is exactly
     * {@link #listIcebergTargetIds()}; a non-blank scope is REFUSED by default.
     */
    default List<String> listIcebergTargetIds(String scope) {
        if (isPlatformScope(scope)) {
            return listIcebergTargetIds();
        }
        throw refusedRead("list the Iceberg target ids", scope);
    }

    boolean deleteDatasourceEntry(String datasourceId);

    /**
     * Org/tenant-scoped datasource delete (mirrors {@link #writeDatasourceEntry(String, String, DatasourceRegistryEntry)}):
     * a null/blank scope is exactly {@link #deleteDatasourceEntry(String)}; a non-blank scope is REFUSED by default,
     * because delegating would delete the platform's entry.
     */
    default boolean deleteDatasourceEntry(String scope, String datasourceId) {
        if (isPlatformScope(scope)) {
            return deleteDatasourceEntry(datasourceId);
        }
        throw refusedWrite("delete the datasource entry '" + datasourceId + "'", scope);
    }

    /**
     * The Iceberg target config stored under {@code targetId}, or empty when there is none: no such entry, the entry is
     * not an Iceberg one, or the provider is disabled. Engine routing reads an empty answer as "not an Iceberg target",
     * so ONLY a definite absence may be empty — a failed read (a refused or unreachable Vault) PROPAGATES, naming the
     * target.
     */
    Optional<IcebergTargetConfig> readIcebergTarget(String targetId);

    /**
     * Tenant-scoped Iceberg-target read. Same contract as
     * {@link #readDatasourceEntry(String, String)}: a null/blank tenant is exactly {@link #readIcebergTarget(String)}, a
     * non-blank tenant is REFUSED by default, a multi-tenant adapter overrides to resolve under a per-tenant
     * base-path.
     */
    default Optional<IcebergTargetConfig> readIcebergTarget(String tenant, String targetId) {
        if (isPlatformScope(tenant)) {
            return readIcebergTarget(targetId);
        }
        throw refusedRead("read the Iceberg target '" + targetId + "'", tenant);
    }

    boolean deleteIcebergTarget(String targetId);

    /**
     * Org/tenant-scoped Iceberg-target delete (mirrors {@link #deleteDatasourceEntry(String, String)}): a null/blank scope is
     * exactly {@link #deleteIcebergTarget(String)}; a non-blank scope is REFUSED by default, because delegating
     * would delete the platform's target.
     */
    default boolean deleteIcebergTarget(String scope, String targetId) {
        if (isPlatformScope(scope)) {
            return deleteIcebergTarget(targetId);
        }
        throw refusedWrite("delete the Iceberg target '" + targetId + "'", scope);
    }

    Map<String, Object> readAppDatasourceSecret();

    /**
     * The JDBC host allowlist record ({@link de.dappit.iron.model.JdbcHostAllowlist#SECRET_PATH} beneath the
     * PLATFORM base path, never a tenant scope), or an EMPTY map when none is declared. Every other failure PROPAGATES:
     * "could not read the allowlist" is never "no allowlist", and neither admits a host. A provider that declares the
     * list in more than one place throws {@link de.dappit.iron.model.JdbcHostAllowlist.PartlyUnreadable} when only
     * some could be read, carrying what was.
     */
    default Map<String, Object> readJdbcHostAllowlist() {
        try {
            return readSecret(de.dappit.iron.model.JdbcHostAllowlist.SECRET_PATH);
        } catch (de.dappit.iron.service.SecretNotFoundException absent) {
            return Map.of();
        }
    }

    /**
     * A mesh service's OWN app-db login: the platform control record {@code control/app-db/<login>}, where
     * {@code <login>} is the service's client id. A control record is no registry entry: it is never listed, never a
     * dataset, explorer or ingestion source, and only the service whose client id it carries may read it.
     * Its keys are a JDBC registry entry's ({@code url}, {@code username}, {@code password}).
     *
     * <p>Refusing by default: a provider that holds no such records must never answer with some other login.
     */
    default DatasourceRegistryEntry readAppDbLogin(String login) {
        throw new UnsupportedOperationException("this secrets provider holds no app-db logins (control/app-db/<login>)");
    }

    /**
     * Reads the Iceberg catalog configuration stored under {@code catalogs/{catalogId}}. An Iceberg
     * datasource holds only a {@code catalogId} pointer; the catalog connection details live here,
     * decoupled so many targets can share one catalog. Returns empty when the secret is ABSENT, the
     * catalogId is blank, or the provider is disabled; a failed read (refused, unreachable) is not absence and
     * PROPAGATES. This is the sole source of catalog config — it is never sourced from {@code @Value} defaults,
     * Spring properties, or the environment.
     */
    default Optional<CatalogConfig> readCatalog(String catalogId) {
        return Optional.empty();
    }

    /**
     * Tenant-scoped catalog read (mirrors {@link #readDatasourceEntry(String, String)}): a null/blank tenant is exactly
     * {@link #readCatalog(String)}; a non-blank tenant is REFUSED by default, because delegating would answer a
     * tenant from the platform's {@code catalogs/<id>} record.
     */
    default Optional<CatalogConfig> readCatalog(String tenant, String catalogId) {
        if (isPlatformScope(tenant)) {
            return readCatalog(catalogId);
        }
        throw refusedRead("read the catalog '" + catalogId + "'", tenant);
    }

    /**
     * Reads the object-store configuration stored under {@code s3_storage/{s3Id}} — the endpoint and
     * credentials the Iceberg {@code FileIO} uses, reached from a {@link CatalogConfig} via its
     * {@code s3Id}. Returns empty when the secret is ABSENT, the s3Id is blank, or the provider is
     * disabled; a failed read (refused, unreachable) is not absence and PROPAGATES. The sole source of
     * object-store config for the Iceberg flow.
     */
    default Optional<S3StorageConfig> readS3Storage(String s3Id) {
        return Optional.empty();
    }

    /**
     * Tenant-scoped object-store read: the {@code s3_storage/<s3Id>} entry resolved from {@code tenant}'s OWN scope and from
     * no other (the same rule as {@link #readS3StorageValue(String, String, String, String)}). The
     * one-argument read has no scope and answers from the PLATFORM base path, so a multi-tenant caller served from it would get
     * the platform's endpoint and keys for a tenant.
     *
     * <p>A null/blank {@code tenant} is the single-tenant default and is exactly {@link #readS3Storage(String)}. A non-blank
     * tenant is REFUSED by default: a provider that cannot resolve under a tenant's own scope must not answer from the
     * platform's, which is what delegating would do. A multi-tenant adapter overrides.
     */
    default Optional<S3StorageConfig> readS3Storage(String tenant, String s3Id) {
        if (isPlatformScope(tenant)) {
            return readS3Storage(s3Id);
        }
        throw refusedRead("read the object-store entry '" + s3Id + "'", tenant);
    }

    /**
     * The catalog record STORED at {@code catalogs/{catalogId}} under {@code scope}, and nothing else - empty when
     * none is stored. What a registration reads ({@link de.dappit.iron.model.IcebergRegistration#register}) to decide which
     * records it creates and which write-only secrets are already held. A provider whose {@link #readCatalog(String, String)}
     * answers only stored records is this (the default); one that fills an absent record or field from the plane's own
     * declarations (the environment provider) overrides it, or a registration would take the plane's catalog for a stored
     * one and never mark what it creates.
     */
    default Optional<CatalogConfig> readStoredCatalog(String scope, String catalogId) {
        return readCatalog(scope, catalogId);
    }

    /** The object-store record STORED at {@code s3_storage/{s3Id}}, by the rule of {@link #readStoredCatalog}. */
    default Optional<S3StorageConfig> readStoredS3Storage(String scope, String s3Id) {
        return readS3Storage(scope, s3Id);
    }

    /**
     * Writes {@code fields} into the catalog record {@code catalogs/{catalogId}} under {@code scope} (what an Iceberg
     * datasource registration writes, {@link de.dappit.iron.model.IcebergRegistration}): each given field over the stored one,
     * every stored field not given kept (a residency pin, a declared trust, a write-only secret). Refusing by default: a
     * provider that cannot write the record must not let a registration look saved.
     */
    default void writeCatalog(String scope, String catalogId, Map<String, String> fields) {
        throw new UnsupportedOperationException(OneLine.of("this secrets provider cannot write a catalog record (catalogs/" + catalogId + ")"));
    }

    /** {@link #writeCatalog} for the object-store record {@code s3_storage/{s3Id}}. Refusing by default. */
    default void writeS3Storage(String scope, String s3Id, Map<String, String> fields) {
        throw new UnsupportedOperationException(OneLine.of("this secrets provider cannot write an object-store record (s3_storage/" + s3Id + ")"));
    }

    String readCatalogValue(String key, String fallback);

    String readS3StorageValue(String key, String fallback, String targetId);

    /**
     * Tenant-scoped {@link #readS3StorageValue(String, String, String)}: the object-store
     * value of {@code targetId}, resolved from the tenant's OWN scope and from no other. The three-argument read has no
     * scope and answers from the PLATFORM base path, so a multi-tenant caller holding a tenant's target was served
     * whatever the platform's {@code s3_storage/<id>} said.
     *
     * <p>A null/blank {@code tenant} is the single-tenant default and is exactly the three-argument read. A non-blank
     * tenant is REFUSED by default: a provider that cannot resolve under a tenant's own scope must not answer from the
     * platform's, which is what delegating would do. A multi-tenant adapter overrides.
     */
    default String readS3StorageValue(String tenant, String key, String fallback, String targetId) {
        if (isPlatformScope(tenant)) {
            return readS3StorageValue(key, fallback, targetId);
        }
        throw refusedRead("read the object-store value '" + key + "' of target '" + targetId + "'", tenant);
    }

    String readOptionalValue(String secretPath, String key, String fallback);

    /**
     * One member of the platform's datasource entry {@code datasourceId} as it is stored, a member no
     * {@link DatasourceRegistryEntry} component carries and that an operator declares on the entry (the explorer's read principal,
     * {@link DatasourceRegistryEntry#EXPLORER_CATALOG_KEY}). Null when the entry declares no such member or there is no entry; any
     * other failure propagates. The default answers null: a provider that keeps no registry declares nothing, and a caller that needs
     * the member refuses without it.
     */
    default String readDatasourceValue(String datasourceId, String key) {
        return null;
    }

    /**
     * Tenant-scoped {@link #readOptionalValue(String, String, String)}: one value of the secret at
     * {@code secretPath} under {@code tenant}'s OWN scope, and from no other. The three-argument read has no scope and answers
     * from the PLATFORM base path, so a multi-tenant caller reading a tenant's catalog record
     * ({@code catalogs/<id>}: the StarRocks reader's client id and secret, the token endpoint) was served whatever the
     * platform's record of the same id said (the object-store values follow the same rule).
     *
     * <p>A null/blank {@code tenant} is the single-tenant default and is exactly the three-argument read. A non-blank
     * tenant is REFUSED by default: a provider that cannot resolve under a tenant's own scope must not answer from the
     * platform's, which is what delegating would do. A multi-tenant adapter overrides. Only a definite "no such secret"
     * answers {@code fallback}; any other failure propagates.
     */
    default String readOptionalValue(String tenant, String secretPath, String key, String fallback) {
        if (isPlatformScope(tenant)) {
            return readOptionalValue(secretPath, key, fallback);
        }
        throw refusedRead("read '" + key + "' of '" + secretPath + "'", tenant);
    }

    Map<String, Object> readSecret(String secretPath);

    void writeSecret(String secretPath, Map<String, Object> data);

    /**
     * The secret at {@code secretPath} WITH its current version, read UNCACHED — the start of a check-and-set update.
     * Absent → {@code de.dappit.iron.service.SecretNotFoundException}. Refusing by default: a provider that cannot
     * version must not pretend to.
     */
    default VersionedSecret readVersioned(String secretPath) {
        throw new UnsupportedOperationException("this secrets provider has no versioned read");
    }

    /**
     * A CHECK-AND-SET write: applied only while the secret is still at {@code expectedVersion} ({@code 0}: it must not
     * exist yet); answers the new version. Any other current version throws
     * {@code de.dappit.iron.service.SecretVersionConflictException} and writes NOTHING — a concurrent writer won.
     */
    default long writeCas(String secretPath, Map<String, Object> data, long expectedVersion) {
        throw new UnsupportedOperationException("this secrets provider has no check-and-set write");
    }

    /** The current version of {@code secretPath} from its metadata — no data is read; {@code 0} when absent. */
    default long currentVersion(String secretPath) {
        throw new UnsupportedOperationException("this secrets provider has no versions");
    }

    /**
     * The key names directly under {@code folderPath} — names only, no secret data; a sub-folder keeps its trailing
     * {@code /}; empty when the folder holds nothing. Refusing by default: a provider that cannot list must not answer
     * "nothing there".
     */
    default List<String> listKeys(String folderPath) {
        throw new UnsupportedOperationException("this secrets provider cannot list");
    }

    /**
     * The key names at the ROOT of the scope tree ({@link OrgContextPort#vaultScope}): with {@code org} null,
     * the top of the secrets store, where every tenant and org scope keeps its folder; with an org, that org's folder,
     * where its tenants ({@code <org>/<tenant>}) keep theirs. Names only, no secret data; a sub-folder keeps its
     * trailing {@code /}. The platform's own folder (its base path) is never answered: its registry is the null scope.
     * What the JDBC host allowlist's migration enumerates, so a registry nothing else names is still read. Refusing by
     * default: a provider that cannot enumerate must not answer "there is nothing".
     */
    default List<String> listScopeKeys(String org) {
        throw new UnsupportedOperationException("this secrets provider cannot enumerate scopes");
    }

    void invalidate();

    void invalidate(String secretPath);

    // ── the one refusal every scoped default shares ───────────────────────────────────

    /**
     * Whether {@code scope} is the platform itself: null or blank, the single-tenant default. Every scoped default answers
     * it exactly as its scope-less sibling and REFUSES any other scope ({@link #refusedRead}, {@link #refusedWrite}).
     */
    private static boolean isPlatformScope(String scope) {
        return scope == null || scope.isBlank();
    }

    /**
     * The refusal of a scoped READ or LIST under a non-blank scope the provider cannot resolve under: a provider that does
     * not override the scoped method has no tenant folders, so delegating to the scope-less method would answer the tenant
     * from the PLATFORM's entries. Names the operation (with its entry) and the scope, an org or tenant name, and nothing
     * read from an entry, so the message is safe to log and to return.
     *
     * @param operation what was asked, naming its entry ("read the Iceberg target 'lake'")
     */
    private static UnsupportedOperationException refusedRead(String operation, String scope) {
        return refused(operation, scope, "answer it from");
    }

    /**
     * The refusal of a scoped WRITE or DELETE under a non-blank scope the provider cannot resolve under: delegating to the
     * scope-less method would write or delete the PLATFORM's entry on a tenant's behalf. Same message shape as
     * {@link #refusedRead}.
     */
    private static UnsupportedOperationException refusedWrite(String operation, String scope) {
        return refused(operation, scope, "apply it to");
    }

    private static UnsupportedOperationException refused(String operation, String scope, String outcome) {
        return new UnsupportedOperationException(OneLine.of("this secrets provider cannot " + operation + " under tenant scope '"
                + scope + "': refusing to " + outcome + " the platform scope"));
    }
}
