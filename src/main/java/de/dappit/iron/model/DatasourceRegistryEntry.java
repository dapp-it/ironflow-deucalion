// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Vault-backed datasource registry entry.
 *
 * <p>Routing is driven by the explicit {@link #databaseType} field
 * (e.g. {@code "POSTGRESQL"}, {@code "MYSQL"}, {@code "STARROCKS"},
 * {@code "ICEBERG"}). When the Vault secret was written by an older client and
 * {@code databaseType} is {@code null}, callers fall back to URL-prefix
 * sniffing via {@link TargetType#fromJdbcUrl(String)}.</p>
 *
 * <p>{@link #catalogId} / {@link #catalogType} declare an external catalog
 * (already registered in the datasource — e.g. a StarRocks external Iceberg
 * catalog) that the datasource exposes for query routing. {@code null} for
 * plain JDBC datasources.</p>
 *
 * <p>{@link #iceberg} carries the Iceberg/Polaris/S3 configuration when this
 * entry represents an Iceberg datasource (i.e. {@code databaseType=ICEBERG}).
 * For JDBC datasources it is {@code null}. JDBC fields ({@link #url},
 * {@link #username}, {@link #password}) are <em>optional</em> when
 * {@code databaseType=ICEBERG} — Iceberg connects via the catalog config in
 * {@link #iceberg}, not a JDBC URL.</p>
 *
 * <p>The legacy {@code role} field has been removed: every datasource is
 * bidirectional and may serve as either a source or a target.</p>
 *
 * <p>{@link #region} declares WHERE this datasource's data physically lives —
 * the same shape {@code S3StorageConfig.region} already carries. It is purely DECLARATIVE at this step:
 * nothing routes or refuses on it yet (the fail-closed tenant→region guard is {@link RegionResidencyGuard}). {@code null} means
 * UNPINNED, which is every entry written before this field existed, so behaviour stays byte-identical
 * until an operator pins one deliberately.</p>
 *
 * <p>{@link #streamLoadBeHosts} declares the StarRocks BE hosts a Stream Load may follow the FE's redirect to,
 * besides the FE's own host: key {@link #STREAM_LOAD_BE_HOSTS_KEY} of the Vault secret, a comma-separated list.
 * Empty when the entry declares none — every entry written before it, and every one that is not a multi-BE StarRocks —
 * so a redirect may name the FE's host only. Never guessed: a host gets the credentials and the rows because it was
 * declared here.</p>
 *
 * <p>{@link #via} names the gear (the edge connector in a customer's network) through which the datasource is reached,
 * and {@link #route} the datasource's name in that gear's own configuration. Such an entry holds no url, username or
 * password: they stay in the customer's network. {@code null} for a datasource the platform connects to itself. The rule,
 * and the refusal of every path that would connect directly, is {@link SentinelGear}'s.</p>
 */
public record DatasourceRegistryEntry(
        String databaseType,
        String url,
        String username,
        String password,
        String catalogId,
        String catalogType,
        IcebergTargetConfig iceberg,
        String region,
        List<String> streamLoadBeHosts,
        String via,
        String route) {

    /** The secret key of {@link #via}: a gear id, by the registry id rule {@link #ID_PATTERN}. */
    public static final String VIA_KEY = "via";

    /** The secret key of {@link #route}: the gear's local name for the datasource, by {@link #ID_PATTERN} too. */
    public static final String ROUTE_KEY = "route";

    /**
     * The secret key declaring {@link #streamLoadBeHosts}: the StarRocks BE hosts, comma-separated — each a host name,
     * an IPv4 address or a bracketed IPv6 one, as a url carries it ({@link JdbcHostAllowlist}'s form), never a port.
     */
    public static final String STREAM_LOAD_BE_HOSTS_KEY = "streamLoadBeHosts";

    /**
     * The member of an Iceberg datasource's entry that names the {@code catalogs/<id>} record of the explorer's READ-ONLY
     * principal; that record's {@code s3Id} names the explorer's read-only object store. An entry that declares none is refused by
     * the explorer, which never opens a datasource with the ingestion's write principal. The operator declares it (no product door
     * writes it), and a write that keeps the datasource's catalog keeps it.
     */
    public static final String EXPLORER_CATALOG_KEY = "explorerCatalogId";

    private static final Pattern BE_HOST = Pattern.compile(JdbcHostAllowlist.HOST);

    /** Absent is none; every declared host is one {@link #STREAM_LOAD_BE_HOSTS_KEY} admits, the declared order kept. */
    public DatasourceRegistryEntry {
        streamLoadBeHosts = streamLoadBeHosts == null ? List.of() : List.copyOf(streamLoadBeHosts);
        for (String host : streamLoadBeHosts) {
            if (!BE_HOST.matcher(host).matches()) {
                throw new IllegalArgumentException(STREAM_LOAD_BE_HOSTS_KEY + " holds a member that is no host: each"
                        + " is a host name, an IPv4 address or a bracketed IPv6 one, without a port"
                        + JdbcHostAllowlist.underscoreNote(host));
            }
        }
    }

    /** The shape before {@link #via} and {@link #route}: a datasource the platform connects to itself. */
    public DatasourceRegistryEntry(String databaseType, String url, String username, String password,
            String catalogId, String catalogType, IcebergTargetConfig iceberg, String region,
            List<String> streamLoadBeHosts) {
        this(databaseType, url, username, password, catalogId, catalogType, iceberg, region, streamLoadBeHosts, null, null);
    }

    /** Whether the entry names a gear or a route, well-formed or not: such an entry is never connected to directly. */
    public boolean namesGear() {
        return via != null || route != null;
    }

    /** The shape before {@link #streamLoadBeHosts}: no BE host declared. */
    public DatasourceRegistryEntry(String databaseType, String url, String username, String password,
            String catalogId, String catalogType, IcebergTargetConfig iceberg, String region) {
        this(databaseType, url, username, password, catalogId, catalogType, iceberg, region, List.of());
    }

    /**
     * The BE hosts a {@link #STREAM_LOAD_BE_HOSTS_KEY} value declares, in its order: none for an absent or blank value.
     *
     * @throws IllegalArgumentException when a comma-separated member is empty or no host (the value is not echoed)
     */
    public static List<String> streamLoadBeHosts(String declared) {
        if (declared == null || declared.isBlank()) {
            return List.of();
        }
        List<String> hosts = new ArrayList<>();
        for (String member : declared.split(",", -1)) {
            String host = member.trim();
            if (!BE_HOST.matcher(host).matches()) {
                throw new IllegalArgumentException(STREAM_LOAD_BE_HOSTS_KEY + " holds a member that is no host: a"
                        + " comma-separated list of host names, IPv4 addresses or bracketed IPv6 ones, without ports"
                        + JdbcHostAllowlist.underscoreNote(host));
            }
            hosts.add(host);
        }
        return List.copyOf(hosts);
    }

    /**
     * What a registry entry's id may be — the ONE copy of the rule: 1–64 of {@code [A-Za-z0-9_.-]}, never a path, and
     * never the dot segment {@code .} or {@code ..}, which a URL normaliser (Vault's router, a proxy in front of it)
     * resolves to the PARENT of the registry. Applied by {@code DatasourceRegistry.requireValidDatasourceId}
     * (iron-catalog-core) and referenced by every {@code @Pattern} that guards an id at an HTTP edge — here rather
     * than in the registry core because the request records in this module carry it too, and this module is below
     * the core. A compile-time constant, so an annotation can name it.
     */
    public static final String ID_PATTERN = "^(?!\\.{1,2}$)[A-Za-z0-9_.-]{1,64}$";

    public DatasourceRegistryEntry(String databaseType, String url, String username, String password) {
        this(databaseType, url, username, password, null, null, null, null);
    }

    /** The older shape — region UNPINNED. Keeps every existing call site compiling and behaving identically. */
    public DatasourceRegistryEntry(String databaseType, String url, String username, String password,
            String catalogId, String catalogType, IcebergTargetConfig iceberg) {
        this(databaseType, url, username, password, catalogId, catalogType, iceberg, null);
    }

    /** The declared region, or {@code "unpinned"} when this entry does not name one. */
    public String regionOrUnpinned() {
        return region == null || region.isBlank() ? UNPINNED : region;
    }

    /** What an entry with no declared region reports — never null, so callers cannot forget the case. */
    public static final String UNPINNED = "unpinned";

    /**
     * A region as REQUESTED through the product (the {@code region} field on a datasource upsert),
     * validated once here for every door, GraphQL and REST alike. One shared resolver
     * per kind, no per-service copies.
     *
     * <p>Three answers, and the difference between the first two is the residency guard's fail direction:
     * <ul>
     *   <li>{@code null} (absent/blank) → {@code null}: the caller said nothing about residency, and the
     *       writer keeps an existing pin — a password rotation must not unpin an entry.
     *   <li>{@code "unpinned"} (any case) → the literal {@link #UNPINNED}: the caller DELIBERATELY cleared
     *       the pin. Kept literal rather than normalised to null precisely so it survives to the writer,
     *       where null would read as "said nothing" and quietly preserve the pin being cleared.
     *   <li>anything else → the one form of a region's name ({@link #normalizeRegion}); an unsafe value throws HERE with
     *       the reason, at the door, instead of where somebody first builds a name from it.
     * </ul>
     */
    public static String requestedRegion(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = normalizeRegion(raw);
        return normalized == null ? UNPINNED : normalized;
    }

    /** A region's name in its one form: lower-case letters, digits and hyphens, no leading or trailing hyphen. */
    private static final Pattern REGION_NAME = Pattern.compile("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$");

    /**
     * A region's name in the one form it is stored and compared in: lower case, no blanks around it. {@code null} for none, which is
     * {@code null}, blank or {@link #UNPINNED}.
     *
     * <p>{@code -r-} and {@code -t-} are reserved, and so is a name that ends in {@code -r} or {@code -t}: whoever builds a longer
     * name from a region sets such a mark between the region and what follows, and a region that held one would read as another's.
     *
     * @throws IllegalArgumentException for a name that breaks one of the two rules: refused, never cleaned up, because the cleaned
     *         name could be another region's
     */
    public static String normalizeRegion(String region) {
        if (region == null || region.isBlank() || UNPINNED.equalsIgnoreCase(region.trim())) {
            return null;
        }
        String normalized = region.trim().toLowerCase(Locale.ROOT);
        if (!REGION_NAME.matcher(normalized).matches()) {
            throw new IllegalArgumentException(OneLine.of("'" + region + "' cannot be the name of a region: expected letters, digits and "
                    + "hyphens, with no hyphen at either end (a cleaned-up name could be another region's)"));
        }
        if (normalized.contains("-r-") || normalized.contains("-t-") || normalized.endsWith("-r") || normalized.endsWith("-t")) {
            throw new IllegalArgumentException(OneLine.of("region '" + region + "' holds a reserved mark (-r- or -t-, or one of them cut off at "
                    + "its end): a name built from it could be read as another region's"));
        }
        return normalized;
    }

    /**
     * The secret key a RESIDENCY region is stored under — deliberately not {@code "region"}.
     *
     * <p>{@code region} was already taken in a datasource secret: it is the S3 client signing region, read
     * back by {@code readIcebergTarget} and written by the Iceberg config merge (and, in the env adapter,
     * defaulted from {@code S3_REGION}). Reusing it made every Iceberg datasource declare its bucket's
     * region as the place its data legally lives — so the residency guard would have refused or admitted a
     * pinned tenant on a value that means something else entirely. Two meanings, one key, and the wrong one
     * wired to a compliance decision: hence a separate key, and this note so it is never merged back.
     */
    public static final String RESIDENCY_KEY = "residencyRegion";

    public DatasourceRegistryEntry(
            String databaseType,
            String url,
            String username,
            String password,
            String catalogId,
            String catalogType) {
        this(databaseType, url, username, password, catalogId, catalogType, null, null);
    }

    @Override
    public String toString() {
        return SecretComponents.redacted(this);
    }
}