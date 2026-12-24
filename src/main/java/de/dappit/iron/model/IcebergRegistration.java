// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.port.SecretsProvider;
import de.dappit.iron.service.SecretNotFoundException;
import de.dappit.iron.util.OneLine;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What registering an Iceberg datasource writes to Vault: the three records the catalog client resolves
 * ({@code IcebergCatalogFactory.buildCatalog}), never the inline config it does not read.
 *
 * <pre>
 * datasources/{id}        databaseType=ICEBERG + catalogId (a pointer) + the ingestion options (partitionBy, ...)
 * catalogs/{catalogId}    the catalog's address, name, warehouse, auth mode and that mode's token endpoint and client, s3Id
 * s3_storage/{s3Id}       the object store's provider, endpoint, region, keys and path style
 * </pre>
 *
 * <p>Why it is one place: the Iceberg form wrote the whole registration inline into {@code datasources/<id>},
 * while the catalog client reads {@code catalogs/<catalogId>} and {@code s3_storage/<s3Id>}, so a target created through the
 * product failed at its first job ("Iceberg catalog config not found in Vault at catalogs/<id>"). Here the registration is
 * judged by the reader's rules and split into the records the reader reads.
 *
 * <ul>
 *   <li><b>Ids.</b> A datasource keeps the catalog it already points at, else its own id names its catalog; a catalog keeps
 *       the object store it already points at, else its id names its object store (the reader's own fall-backs).</li>
 *   <li><b>Refused by name, nothing guessed.</b> The catalog address, its name, its warehouse, the auth mode
 *       ({@code direct} or {@code oidc}: {@code IcebergCatalogFactory.applyCatalogAuth} reads nothing else, and any other
 *       value was silently taken as {@code direct}), the mode's token endpoint, client id and realm; for an S3-family store
 *       its endpoint. The catalog's address and its token endpoint carry a client credential and must be {@code https}
 *       unless the plane declares a plain-http catalog (the open-source edition's host plane does, by
 *       {@code app.ingestion.iceberg.catalog-tls-required}: its catalog client accepts what this accepts; a plane that
 *       declares none takes {@link CatalogHop#TLS_ALWAYS}, and its refusal names no variable); the object-store
 *       endpoint must be {@code https} unless the plane declares a plain-http store ({@code app.ingestion.s3.tls-required}).</li>
 *   <li><b>Secrets are write-only.</b> The client secret and the store's keys are written when given; when omitted the
 *       stored ones are kept (they are never read back to a form), and with none stored the registration is refused. A read
 *       answers {@link #MASKED_SECRET} for one; sent back, it is no new secret, so it keeps the stored one too.</li>
 *   <li><b>A kept secret stays with the address it was given for.</b> The stored client secret is kept only while the
 *       catalog address, the auth mode, the token endpoint and the client id are the stored ones, and the store's keys only
 *       while its endpoint and provider are: otherwise whoever may edit a datasource could send a secret they cannot read to
 *       an address of their own. A changed one demands the secret again and names the field. A datasource that is new as an
 *       Iceberg datasource never takes a secret already stored under its id, and an object store that signs in by a token
 *       exchange keeps its endpoint and provider, because no form can give that login again.</li>
 *   <li><b>Only what the registration names is written.</b> A stored record keeps every field this does not set (a
 *       residency pin, a declared trust, an STS mode).</li>
 *   <li><b>What a registration creates goes with the last datasource that reads it</b>: a catalog or
 *       object-store record the registration CREATES carries {@link #REGISTERED_BY}; deleting a datasource removes such a
 *       record once nothing else reads it ({@link #removal}). A record the registration only writes over (a seeded one,
 *       the platform's shared catalog) is never marked, so no datasource delete removes it.</li>
 * </ul>
 */
public final class IcebergRegistration {

    /** The catalog auth modes the catalog client reads: {@code direct} (Polaris' own token endpoint) or {@code oidc}. */
    public static final Set<String> AUTH_MODES = Set.of("direct", "oidc");

    /** What a read answers in place of a secret ({@link #masked}). */
    public static final String MASKED_SECRET = "***";

    /**
     * The member a registration writes into a catalog or object-store record it CREATES - the id of the datasource
     * whose registration created it. Such a record lives as long as a datasource reads it ({@link #removal}); a record
     * without it (seeded, hand-written) outlives every datasource delete. A registration over a stored record never adds it.
     */
    public static final String REGISTERED_BY = "registeredBy";

    /**
     * How the plane judges the catalog hop: whether it requires TLS, and, when it does, whether the plane has a
     * declaration that could accept a plain-http catalog - what the refusal of one may tell the person to do. The open-source
     * edition's plane has one ({@code app.ingestion.iceberg.catalog-tls-required}); a plane that reads none registers with TLS
     * always, so a refusal that named the variable there named a remedy that does not exist.
     */
    public enum CatalogHop {
        /** TLS required unless the plane declares a plain-http catalog; the refusal names that declaration. */
        TLS_UNLESS_DECLARED,
        /** The plane declares a plain-http catalog: an http address is accepted. */
        PLAIN_DECLARED,
        /** TLS required and the plane cannot declare otherwise; the refusal names no variable. */
        TLS_ALWAYS;

        /** The open-source plane's own switch: {@code app.ingestion.iceberg.catalog-tls-required}. */
        public static CatalogHop declared(boolean catalogTlsRequired) {
            return catalogTlsRequired ? TLS_UNLESS_DECLARED : PLAIN_DECLARED;
        }

        boolean tlsRequired() {
            return this != PLAIN_DECLARED;
        }

        /** Why a plain-http catalog address is refused, in the words the person reads. */
        String refusal() {
            return this == TLS_ALWAYS
                    ? "the catalog hop carries a client credential, so on this edition the catalog must be https"
                    : "the catalog hop carries a client credential (a plane with a plain-http catalog declares it with "
                    + "APP_INGESTION_ICEBERG_CATALOG_TLS_REQUIRED=false)";
        }
    }

    /**
     * What deleting an Iceberg datasource removes besides its own entry, and why it keeps the rest.
     *
     * @param catalog     whether the catalog record it reads goes
     * @param objectStore whether the object-store record that catalog reads goes
     * @param kept        each stored record that stays, with the reason (the datasources or catalogs that still read it)
     */
    public record Removal(boolean catalog, boolean objectStore, List<String> kept) {
        public Removal {
            kept = List.copyOf(kept);
        }
    }

    /** The three records of one registration: the catalog and object-store fields to write, and the thin datasource entry. */
    public record Records(String catalogId, Map<String, String> catalog, String s3Id, Map<String, String> objectStore,
                          DatasourceRegistryEntry datasource) {

        /** The catalog record's fields as the catalog client reads them (the Vault adapter's {@code readCatalog} mapping). */
        public CatalogConfig catalogView() {
            return new CatalogConfig(catalog.get("catalogType"), catalog.get("catalogUri"), catalog.get("catalogName"),
                    catalog.get("warehousePath"), catalog.get("polarisAuthMode"), catalog.get("polarisTokenUri"),
                    catalog.get("polarisRealm"), catalog.get("polarisRealmHeaderName"), catalog.get("polarisClientId"),
                    catalog.get("polarisClientSecret"), catalog.get("polarisScope"), catalog.get("oidcTokenUri"),
                    catalog.get("oidcClientId"), catalog.get("oidcClientSecret"), catalog.get("oidcScope"), catalog.get("s3Id"));
        }

        /** The object-store record's fields as the catalog client reads them (the Vault adapter's {@code readS3Storage} mapping). */
        public S3StorageConfig objectStoreView() {
            return new S3StorageConfig(objectStore.get("endpoint"), objectStore.get("region"), objectStore.get("accessKey"),
                    objectStore.get("secretKey"), objectStore.get("pathStyleAccess"), objectStore.get("storageProvider"),
                    objectStore.get("s3CrtEnabled"));
        }

        /** The two maps hold the catalog's client secret and the object store's keys. */
        @Override
        public String toString() {
            return SecretComponents.redacted(this);
        }
    }

    /** The four sign-in fields of a catalog record that its auth mode reads, as the catalog client does. */
    public record SignIn(String tokenUri, String clientId, String clientSecret, String scope) {

        /** The {@code oidc*} fields for {@code oidc}, else the {@code polaris*} ones; a record may hold both. */
        public static SignIn of(CatalogConfig catalog) {
            return oidc(catalog.polarisAuthMode())
                    ? new SignIn(catalog.oidcTokenUri(), catalog.oidcClientId(), catalog.oidcClientSecret(), catalog.oidcScope())
                    : new SignIn(catalog.polarisTokenUri(), catalog.polarisClientId(), catalog.polarisClientSecret(), catalog.polarisScope());
        }

        @Override
        public String toString() {
            return SecretComponents.redacted(this);
        }
    }

    private IcebergRegistration() {
    }

    /** Whether {@code mode} is {@code oidc}; every other value, blank included, is read as {@code direct} by the catalog client. */
    public static boolean oidc(String mode) {
        return "oidc".equalsIgnoreCase(mode);
    }

    /** {@link #MASKED_SECRET} where there is a secret, null where there is none. */
    public static String masked(String secret) {
        return notBlank(secret) ? MASKED_SECRET : null;
    }

    /**
     * Registers Iceberg datasource {@code datasourceId} under {@code scope} through {@code secrets}: reads what is stored,
     * {@link #compose composes} the records and writes them - the object store, then the catalog, then the datasource that
     * points at them, so a refused write never leaves a datasource pointing at a record that is not there. The one
     * registration every door runs (before it, a door wrote an
     * inline config no catalog client reads). The caller holds the protected-datasource guard; only a definite not-found
     * reads as "nothing stored", any other failed read refuses the write as itself. The entry is read as it is stored now
     * ({@link SecretsProvider#readStoredDatasourceEntry}), never from a cache: the write replaces it whole. The catalog and the object store are
     * read as stored ({@link SecretsProvider#readStoredCatalog}), never as the plane's own declarations fill them.
     *
     * @param catalogTlsRequired     false only where the plane declares a plain-http catalog
     * @param objectStoreTlsRequired false only where the plane declares a plain-http object store
     * @return the records written
     */
    public static Records register(SecretsProvider secrets, String scope, String datasourceId, IcebergTargetConfig cfg,
                                   boolean catalogTlsRequired, boolean objectStoreTlsRequired) {
        return register(secrets, scope, datasourceId, cfg, CatalogHop.declared(catalogTlsRequired), objectStoreTlsRequired);
    }

    /** {@link #register(SecretsProvider, String, String, IcebergTargetConfig, boolean, boolean)} on a plane whose catalog hop is {@code catalogHop}. */
    public static Records register(SecretsProvider secrets, String scope, String datasourceId, IcebergTargetConfig cfg,
                                   CatalogHop catalogHop, boolean objectStoreTlsRequired) {
        DatasourceRegistryEntry stored;
        try {
            stored = secrets.readStoredDatasourceEntry(scope, datasourceId);
        } catch (SecretNotFoundException absent) {
            stored = null;
        }
        String catalogId = stored != null && notBlank(stored.catalogId()) ? stored.catalogId() : datasourceId;
        CatalogConfig storedCatalog = secrets.readStoredCatalog(scope, catalogId).orElse(null);
        String s3Id = storedCatalog != null && notBlank(storedCatalog.s3Id()) ? storedCatalog.s3Id() : catalogId;
        S3StorageConfig storedStore = secrets.readStoredS3Storage(scope, s3Id).orElse(null);
        Records records = compose(datasourceId, cfg, stored, storedCatalog, storedStore, catalogHop, objectStoreTlsRequired);
        secrets.writeS3Storage(scope, records.s3Id(), records.objectStore());
        secrets.writeCatalog(scope, records.catalogId(), records.catalog());
        secrets.writeDatasourceEntry(scope, datasourceId, records.datasource());
        return records;
    }

    /**
     * The config a registered datasource resolves to (the reverse of {@link #compose}): the catalog's and the
     * object store's fields from their records, the ingestion options from the datasource entry - the Vault adapter's
     * chain resolution, for a provider that stores the same three records. The sign-in fields are those of the stored
     * auth mode ({@link SignIn}).
     *
     * @param options the datasource entry's own Iceberg options, or null when it holds none
     */
    public static IcebergTargetConfig resolved(CatalogConfig catalog, S3StorageConfig store, IcebergTargetConfig options) {
        IcebergTargetConfig o = options;
        SignIn signIn = SignIn.of(catalog);
        return new IcebergTargetConfig(
                catalog.catalogType(), catalog.catalogUri(), catalog.catalogName(), catalog.warehousePath(),
                store.region(), store.accessKey(), store.secretKey(), store.endpoint(), store.pathStyleAccess(),
                store.s3CrtEnabled(), catalog.polarisAuthMode(), signIn.tokenUri(), catalog.polarisRealm(),
                catalog.polarisRealmHeaderName(), signIn.clientId(), signIn.clientSecret(), signIn.scope(),
                o == null ? null : o.catalogCredentialVaultPath(), o == null ? null : o.createTableIfNotExists(),
                o == null ? null : o.partitionBy(), o == null ? null : o.autoSchemaChange(), store.storageProvider());
    }

    /** {@link #compose(String, IcebergTargetConfig, DatasourceRegistryEntry, CatalogConfig, S3StorageConfig, boolean, boolean)} on a plane whose catalog hop is TLS. */
    public static Records compose(String datasourceId, IcebergTargetConfig cfg, DatasourceRegistryEntry stored,
                                  CatalogConfig storedCatalog, S3StorageConfig storedStore, boolean objectStoreTlsRequired) {
        return compose(datasourceId, cfg, stored, storedCatalog, storedStore, true, objectStoreTlsRequired);
    }

    /**
     * The records registering {@code datasourceId} with {@code cfg} writes.
     *
     * @param stored        the stored datasource entry, or null when there is none (a new datasource)
     * @param storedCatalog the stored catalog record the datasource points at, or null
     * @param storedStore   the stored object-store record that catalog points at, or null
     * @param catalogTlsRequired     false only where the plane declares a plain-http catalog
     * @param objectStoreTlsRequired false only where the plane declares a plain-http object store
     * @throws IllegalArgumentException naming the field, never echoing a secret
     */
    public static Records compose(String datasourceId, IcebergTargetConfig cfg, DatasourceRegistryEntry stored,
                                  CatalogConfig storedCatalog, S3StorageConfig storedStore, boolean catalogTlsRequired,
                                  boolean objectStoreTlsRequired) {
        return compose(datasourceId, cfg, stored, storedCatalog, storedStore, CatalogHop.declared(catalogTlsRequired),
                objectStoreTlsRequired);
    }

    /**
     * {@link #compose(String, IcebergTargetConfig, DatasourceRegistryEntry, CatalogConfig, S3StorageConfig, boolean, boolean)}
     * for a plane that says how its catalog hop is judged ({@link CatalogHop}), and so what a refusal may tell the person to do.
     */
    public static Records compose(String datasourceId, IcebergTargetConfig cfg, DatasourceRegistryEntry stored,
                                  CatalogConfig storedCatalog, S3StorageConfig storedStore, CatalogHop catalogHop,
                                  boolean objectStoreTlsRequired) {
        if (cfg == null) {
            throw new IllegalArgumentException("an Iceberg datasource needs its registration (the nested 'iceberg' input)");
        }
        String catalogId = notBlank(stored == null ? null : stored.catalogId()) ? stored.catalogId() : datasourceId;
        String s3Id = storedCatalog != null && notBlank(storedCatalog.s3Id()) ? storedCatalog.s3Id() : catalogId;

        String mode = required(cfg.polarisAuthMode(), "polarisAuthMode",
                "the catalog authentication: direct (Polaris' own token endpoint) or oidc (a Keycloak client)")
                .trim().toLowerCase(Locale.ROOT);
        if (!AUTH_MODES.contains(mode)) {
            throw new IllegalArgumentException(OneLine.of("polarisAuthMode must be direct or oidc (the modes the catalog client reads); "
                    + "it was '" + cfg.polarisAuthMode().trim() + "'"));
        }
        boolean oidc = oidc(mode);

        Map<String, String> catalog = new LinkedHashMap<>();
        putIfGiven(catalog, "catalogType", cfg.catalogType());
        String catalogUri = required(cfg.catalogUri(), "catalogUri", "the catalog's REST address");
        catalog.put("catalogUri", catalogHop.tlsRequired() ? https(catalogUri, "catalogUri", catalogHop.refusal())
                : absolute(catalogUri, "catalogUri"));
        catalog.put("catalogName", required(cfg.catalogName(), "catalogName", "the catalog's name in the REST catalog").trim());
        catalog.put("warehousePath", required(cfg.warehousePath(), "warehousePath",
                "the catalog's warehouse (for Polaris, the catalog's name)").trim());
        catalog.put("polarisAuthMode", mode);
        String prefix = oidc ? "oidc" : "polaris";
        String tokenUri = required(cfg.polarisTokenUri(), "polarisTokenUri", "the token endpoint of the " + mode + " mode");
        catalog.put(prefix + "TokenUri", catalogHop.tlsRequired()
                ? https(tokenUri, "polarisTokenUri", "the token request carries the client secret")
                : absolute(tokenUri, "polarisTokenUri"));
        catalog.put(prefix + "ClientId", required(cfg.polarisClientId(), "polarisClientId", "the catalog client's id").trim());
        String storedSecret = storedCatalog == null ? null
                : oidc ? storedCatalog.oidcClientSecret() : storedCatalog.polarisClientSecret();
        boolean known = stored != null && (notBlank(stored.catalogId()) || "ICEBERG".equalsIgnoreCase(stored.databaseType()));
        if (isSecret(cfg.polarisClientSecret())) {
            catalog.put(prefix + "ClientSecret", cfg.polarisClientSecret());
        } else if (!isSecret(storedSecret)) {
            throw new IllegalArgumentException("polarisClientSecret is required: catalogs/" + catalogId
                    + " holds no client secret for the " + mode + " mode (it is write-only: give it once, it is kept)");
        } else {
            requireSameDestination("polarisClientSecret", known, changedSignIn(storedCatalog, mode, catalogUri, tokenUri, cfg.polarisClientId()));
        }
        putIfGiven(catalog, prefix + "Scope", cfg.polarisScope());
        catalog.put("polarisRealm", required(cfg.polarisRealm(), "polarisRealm",
                "the catalog's realm, sent on every catalog and token request").trim());
        putIfGiven(catalog, "polarisRealmHeaderName", cfg.polarisRealmHeaderName());
        catalog.put("s3Id", s3Id);
        if (storedCatalog == null) {
            catalog.put(REGISTERED_BY, datasourceId);
        }

        StorageProvider provider = StorageProvider.resolveProvider(blankToNull(cfg.storageProvider()));
        boolean s3Family = provider != StorageProvider.GCS && provider != StorageProvider.AZURE_BLOB;
        Map<String, String> store = new LinkedHashMap<>();
        putIfGiven(store, "storageProvider", cfg.storageProvider());
        if (s3Family) {
            String endpoint = required(cfg.endpoint(), "endpoint", "the object store's address");
            store.put("endpoint", objectStoreTlsRequired
                    ? https(endpoint, "endpoint", "the object-store hop carries its keys (a plane with a plain-http store "
                    + "declares it with APP_INGESTION_S3_TLS_REQUIRED=false)")
                    : absolute(endpoint, "endpoint"));
        } else {
            putIfGiven(store, "endpoint", cfg.endpoint());
        }
        putIfGiven(store, "region", cfg.region());
        putIfGiven(store, "pathStyleAccess", cfg.pathStyleAccess());
        putIfGiven(store, "s3CrtEnabled", cfg.s3CrtEnabled());
        List<String> moved = storedStore == null ? List.of() : changedStore(storedStore, cfg);
        boolean sts = storedStore != null && storedStore.stsMode();
        if (sts && (!known || !moved.isEmpty())) {
            throw new IllegalArgumentException((known ? String.join(" and ", moved) + " changed" : "this Iceberg datasource is new")
                    + ", and s3_storage/" + s3Id + " signs in by a token exchange, a login this registration cannot give again: declare the"
                    + " object store where that login was declared");
        }
        boolean needed = s3Family && !sts;
        writeOnly(store, "accessKey", cfg.accessKey(), storedStore == null ? null : storedStore.accessKey(), needed, s3Id, known, moved);
        writeOnly(store, "secretKey", cfg.secretKey(), storedStore == null ? null : storedStore.secretKey(), needed, s3Id, known, moved);
        if (storedStore == null) {
            store.put(REGISTERED_BY, datasourceId);
        }

        // The datasource is the pointer plus the ingestion options; the catalog and object-store fields live in their records.
        IcebergTargetConfig options = new IcebergTargetConfig(null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                cfg.createTableIfNotExists(), cfg.partitionBy(), cfg.autoSchemaChange(), null);
        DatasourceRegistryEntry datasource = new DatasourceRegistryEntry("ICEBERG",
                stored == null || stored.url() == null ? "" : stored.url(),
                stored == null || stored.username() == null ? "" : stored.username(),
                stored == null ? null : blankToNull(stored.password()),
                catalogId,
                stored == null ? null : stored.catalogType(),
                options,
                stored == null ? null : stored.region());
        return new Records(catalogId, catalog, s3Id, store, datasource);
    }

    /**
     * What deleting Iceberg datasource {@code datasourceId} removes besides its own entry: the catalog it reads
     * and the object store that catalog reads, each only when a registration created it ({@link #REGISTERED_BY}) and
     * nothing else reads it - another datasource naming the catalog (a StarRocks entry on the same catalogId included),
     * another catalog naming the object store, a datasource whose own id names the object store (the object-store
     * read's fall-back for a JDBC target), or the catalog itself when it stays.
     *
     * @param catalogId          the catalog the datasource reads (its catalogId, else its own id: the catalog client's fall-back)
     * @param catalog            that catalog's stored record, or null when there is none
     * @param s3Id               the object store that catalog reads (its s3Id, else the catalog id)
     * @param store              that object store's stored record, or null when there is none
     * @param datasourceCatalogs every OTHER datasource of the scope and the catalog it reads (null: none). Must be complete
     *                           whenever a record is marked: a datasource left out would lose its catalog
     * @param catalogStores      every OTHER catalog of the scope and the object store it reads; complete when the store is marked
     */
    public static Removal removal(String datasourceId, String catalogId, Map<String, ?> catalog, String s3Id,
                                  Map<String, ?> store, Map<String, String> datasourceCatalogs,
                                  Map<String, String> catalogStores) {
        List<String> kept = new ArrayList<>();
        boolean removeCatalog = false;
        if (catalog != null) {
            Set<String> readers = new TreeSet<>();
            datasourceCatalogs.forEach((id, read) -> {
                if (catalogId.equals(read)) {
                    readers.add("datasource '" + id + "'");
                }
            });
            removeCatalog = removable(catalog, "catalogs/" + catalogId, readers, kept);
        }
        boolean removeStore = false;
        if (store != null) {
            Set<String> readers = new TreeSet<>();
            if (catalog != null && !removeCatalog) {
                readers.add("catalog '" + catalogId + "' (it stays)");
            }
            catalogStores.forEach((id, read) -> {
                if (s3Id.equals(read)) {
                    readers.add("catalog '" + id + "'");
                }
            });
            if (datasourceCatalogs.containsKey(s3Id)) {
                readers.add("datasource '" + s3Id + "' (it reads the object store of its own id)");
            }
            removeStore = removable(store, "s3_storage/" + s3Id, readers, kept);
        }
        return new Removal(removeCatalog, removeStore, kept);
    }

    private static boolean removable(Map<String, ?> record, String path, Set<String> readers, List<String> kept) {
        Object registeredBy = record.get(REGISTERED_BY);
        if (registeredBy == null || registeredBy.toString().isBlank()) {
            kept.add(path + ": not created by a datasource registration (a seeded or hand-written record stays)");
            return false;
        }
        if (!readers.isEmpty()) {
            kept.add(path + ": still read by " + String.join(", ", readers));
            return false;
        }
        return true;
    }

    private static void writeOnly(Map<String, String> record, String field, String given, String stored, boolean needed,
                                  String s3Id, boolean known, List<String> moved) {
        if (isSecret(given)) {
            record.put(field, given);
        } else if (needed && !isSecret(stored)) {
            throw new IllegalArgumentException(field + " is required: s3_storage/" + s3Id
                    + " holds none (it is write-only: give it once, it is kept)");
        } else if (needed) {
            requireSameDestination(field, known, moved);
        } else if (isSecret(stored) && (!known || !moved.isEmpty())) {
            record.put(field, "");   // a store that needs no key: the one given for another store is emptied, it does not follow
        }
    }

    /** Refuses to keep the stored secret {@code field} for a new Iceberg datasource, and for one of which {@code changed} is no longer as stored. */
    private static void requireSameDestination(String field, boolean known, List<String> changed) {
        if (!known) {
            throw new IllegalArgumentException(field + " is required: this Iceberg datasource is new, and a secret already stored under its"
                    + " id is not used for it");
        }
        if (!changed.isEmpty()) {
            throw new IllegalArgumentException(field + " is required again: " + String.join(" and ", changed)
                    + " changed, and the stored one is kept only for what it was given for");
        }
    }

    /** The fields of the sign-in that are not the stored ones; the stored client secret was given for all of them together. */
    private static List<String> changedSignIn(CatalogConfig stored, String mode, String catalogUri, String tokenUri, String clientId) {
        SignIn before = SignIn.of(stored);
        List<String> changed = new ArrayList<>();
        if (oidc(stored.polarisAuthMode()) != oidc(mode)) {
            changed.add("polarisAuthMode");
        }
        addIfChanged(changed, "catalogUri", stored.catalogUri(), catalogUri);
        addIfChanged(changed, "polarisTokenUri", before.tokenUri(), tokenUri);
        addIfChanged(changed, "polarisClientId", before.clientId(), clientId);
        return changed;
    }

    /** Which of the object store's endpoint and provider {@code cfg} changes; one it leaves out stays as stored. */
    private static List<String> changedStore(S3StorageConfig stored, IcebergTargetConfig cfg) {
        List<String> changed = new ArrayList<>();
        if (notBlank(cfg.endpoint())) {
            addIfChanged(changed, "endpoint", stored.endpoint(), cfg.endpoint());
        }
        if (notBlank(cfg.storageProvider()) && providerOf(stored) != StorageProvider.resolveProvider(cfg.storageProvider())) {
            changed.add("storageProvider");
        }
        return changed;
    }

    /** The stored provider as it is read, or null when the record names one that does not exist: no provider equals that. */
    private static StorageProvider providerOf(S3StorageConfig stored) {
        try {
            return StorageProvider.resolveProvider(blankToNull(stored.storageProvider()));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static void addIfChanged(List<String> changed, String field, String stored, String given) {
        if (stored == null || !stored.trim().equals(given.trim())) {
            changed.add(field);
        }
    }

    /**
     * Whether {@code value} is a secret: not left out, and not the mask a read answers for one. Asked of a stored value too, because an
     * earlier version stored the mask it was sent back.
     */
    private static boolean isSecret(String value) {
        return notBlank(value) && !MASKED_SECRET.equals(value.trim());
    }

    private static String required(String value, String field, String what) {
        if (!notBlank(value)) {
            throw new IllegalArgumentException(field + " is required: " + what);
        }
        return value;
    }

    /** An absolute https address; the refusal shows its scheme and authority only (an address may carry a user or a query). */
    private static String https(String value, String field, String why) {
        String uri = absolute(value, field);
        if (!uri.regionMatches(true, 0, "https://", 0, "https://".length())) {
            throw new IllegalArgumentException(field + " must be https (" + shown(uri) + "): " + why);
        }
        return uri;
    }

    private static String absolute(String value, String field) {
        String uri = value.trim();
        try {
            URI parsed = URI.create(uri);
            String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("https") || scheme.equals("http")) && parsed.getHost() != null && parsed.getUserInfo() == null) {
                return uri;
            }
        } catch (IllegalArgumentException unparsable) {
            // refused below without echoing the value
        }
        throw new IllegalArgumentException(field + " must be an absolute https address without a user or password");
    }

    private static String shown(String uri) {
        URI parsed = URI.create(uri);
        return parsed.getScheme() + "://" + parsed.getHost() + (parsed.getPort() >= 0 ? ":" + parsed.getPort() : "");
    }

    private static void putIfGiven(Map<String, String> record, String field, String value) {
        if (notBlank(value)) {
            record.put(field, value.trim());
        }
    }

    private static String blankToNull(String value) {
        return notBlank(value) ? value : null;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
