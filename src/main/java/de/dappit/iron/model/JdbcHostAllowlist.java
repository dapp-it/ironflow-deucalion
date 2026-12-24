// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.port.SecretsProvider;
import de.dappit.iron.util.OneLine;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The hosts a registered datasource may connect to: ONE allowlist of {@code host:port} endpoints, declared in
 * the registry and judged where an entry is written and where a connection opens — the same doors as the driver
 * parameter allowlist ({@link JdbcUrlAllowlist}), on the host and port it reads from the url.
 *
 * <p><b>Why.</b> Whoever may register a datasource (a {@code catalog:manage} holder) could name any host, so the
 * platform could be made to connect anywhere its network reaches. Widening the list is a separate grant
 * ({@code egress:jdbc-hosts:manage}, the realm's admin only), so registering a datasource can no longer choose where the
 * platform connects.
 *
 * <p><b>The record.</b> {@link #SECRET_PATH} beneath the PLATFORM base path, never a tenant scope: {@link #HOSTS} lists
 * the admitted endpoints as {@code host:port}, comma-separated, each port declared (an entry has no default port); the
 * one-time migration stamps {@link #MIGRATED_AT}. A host is compared lower-cased, an IPv6 address as spelled
 * (bracketed). A url without a port is judged at the port its driver connects to without one.
 *
 * <p><b>Fail closed, three ways, never confused.</b> An endpoint not on a declared list is REFUSED, naming it; an UNSET
 * list refuses every host (no permissive mode, no runtime guessing — a deployment declares its hosts or runs the
 * migration); a list that cannot be read or is malformed is UNVERIFIABLE — refused too, but said and logged as "could
 * not be checked", never as "not allowed", and never as allowed. A list read only in part ({@link PartlyUnreadable})
 * admits what was read, and every other endpoint is unverifiable.
 *
 * <p><b>Where the list is read.</b> A door holding the registry reads it there ({@link #registry}); a door handed a bare
 * url ({@code JdbcConnections}, {@code R2dbcConnectionFactoryFactory}) reads the source its process installed at startup
 * ({@link #install}) and refuses when there is none — so an opening that can run before the installation, while the
 * application context is refreshed, judges against the source it holds instead.
 */
public final class JdbcHostAllowlist {

    private static final Logger LOG = LoggerFactory.getLogger(JdbcHostAllowlist.class);

    /** Where the allowlist lives, beneath the platform base path: {@code <base-path>/egress/jdbc-hosts}. */
    public static final String SECRET_PATH = "egress/jdbc-hosts";

    /** The record's member declaring the admitted endpoints: {@code host:port}, comma-separated ({@code ""}: none). */
    public static final String HOSTS = "hosts";

    /** The record's member the one-time migration stamps when it seeded the list: an ISO-8601 instant. */
    public static final String MIGRATED_AT = "migratedAt";

    /** The grant that widens or narrows the list, in {@link GrantMatcher}'s {@code <type>:<id>:<action>} shape. */
    public static final String MANAGE_GRANT = "egress:jdbc-hosts:manage";

    /** One host as a url may carry it ({@link JdbcUrlAllowlist}'s form): a name or IPv4 address, or bracketed IPv6. */
    static final String HOST = "[A-Za-z0-9.-]{1,253}|\\[[0-9A-Fa-f:]{2,39}\\]";

    private static final Pattern HOST_ONLY = Pattern.compile(HOST);
    private static final Pattern UNDERSCORED = Pattern.compile("[A-Za-z0-9.-]*_[A-Za-z0-9._-]*(?:[:/][^@]*)?");
    private static final Pattern HOST_PORT = Pattern.compile("(" + HOST + "):([0-9]{1,5})");

    /** The source the doors without a registry in hand judge against; null until the process installs one. */
    private static final AtomicReference<Source> INSTALLED = new AtomicReference<>();

    private JdbcHostAllowlist() {
    }

    /**
     * What a refusal adds when {@code address} begins with a host name but for its underscore (a container name may have
     * one; the JDK reads no host from a URL that names it, so a StarRocks Stream Load could never be sent there): why,
     * and the way out. Empty for anything else, and never the name itself.
     */
    static String underscoreNote(String address) {
        return UNDERSCORED.matcher(address).matches()
                ? "; the name has an underscore ('_'), which no host name may have here: give the host a name or a"
                        + " network alias without one"
                : "";
    }

    /** One endpoint: a host (lower-cased; an IPv6 address bracketed) and a TCP port, both declared. */
    public record HostPort(String host, int port) implements Comparable<HostPort> {

        private static final Comparator<HostPort> ORDER =
                Comparator.comparing(HostPort::host).thenComparingInt(HostPort::port);

        public HostPort {
            if (host == null || !HOST_ONLY.matcher(host).matches()) {
                throw new IllegalArgumentException("a JDBC host is a name, an IPv4 address or a bracketed IPv6 one");
            }
            if (port < 1 || port > 65_535) {
                throw new IllegalArgumentException("a JDBC port is a TCP port (1-65535)");
            }
            host = host.toLowerCase(Locale.ROOT);
        }

        /**
         * {@code host:port} — the port is part of the entry, never defaulted.
         *
         * @throws IllegalArgumentException for anything else, never echoing it
         */
        public static HostPort parse(String hostPort) {
            Matcher m = HOST_PORT.matcher(hostPort == null ? "" : hostPort.trim());
            int port = m.matches() ? Integer.parseInt(m.group(2)) : 0;
            if (port >= 1 && port <= 65_535) {
                return new HostPort(m.group(1), port);
            }
            throw new IllegalArgumentException("a JDBC host allowlist entry is host:port (a name, an IPv4 address"
                    + " or a bracketed IPv6 one, and a port 1-65535)"
                    + underscoreNote(hostPort == null ? "" : hostPort.trim()));
        }

        @Override
        public int compareTo(HostPort other) {
            return ORDER.compare(this, other);
        }

        @Override
        public String toString() {
            return host + ":" + port;
        }
    }

    /** The allowlist the registry declares: its endpoints, sorted, and the migration's stamp when it seeded them. */
    public record Declared(Set<HostPort> hosts, String migratedAt) {

        public Declared {
            hosts = Collections.unmodifiableSet(new TreeSet<>(Objects.requireNonNull(hosts, "hosts")));
        }

        public boolean admits(HostPort endpoint) {
            return hosts.contains(endpoint);
        }

        /** These endpoints and {@code more}: nothing declared is removed or changed. */
        public Declared with(Collection<HostPort> more) {
            Set<HostPort> all = new TreeSet<>(hosts);
            all.addAll(more);
            return new Declared(all, migratedAt);
        }

        /** These endpoints without {@code endpoint}. */
        public Declared without(HostPort endpoint) {
            Set<HostPort> rest = new TreeSet<>(hosts);
            rest.remove(endpoint);
            return new Declared(rest, migratedAt);
        }

        /** This declaration, stamped by the migration at {@code instant}. */
        public Declared migrated(String instant) {
            return new Declared(hosts, Objects.requireNonNull(instant, "instant"));
        }

        /**
         * The declaration a registry record holds: EMPTY when there is no record (the list is UNSET).
         *
         * @throws IllegalStateException when the record exists but is not one (no {@link #HOSTS} member, a member of
         *                               the wrong type, an entry that is not {@code host:port}) — never echoing it
         */
        public static Optional<Declared> fromRecord(Map<String, Object> data) {
            if (data == null || data.isEmpty()) {
                return Optional.empty();
            }
            if (!(data.get(HOSTS) instanceof String list)) {
                throw new IllegalStateException("the JDBC host allowlist record (" + SECRET_PATH + ") is malformed: its '"
                        + HOSTS + "' member is not a comma-separated list of host:port");
            }
            Object stamp = data.get(MIGRATED_AT);
            if (stamp != null && !(stamp instanceof String)) {
                throw new IllegalStateException("the JDBC host allowlist record (" + SECRET_PATH + ") is malformed: its '"
                        + MIGRATED_AT + "' member is not an instant");
            }
            Set<HostPort> hosts = new TreeSet<>();
            if (!list.isBlank()) {
                String[] entries = list.split(",", -1);
                for (int i = 0; i < entries.length; i++) {
                    try {
                        hosts.add(HostPort.parse(entries[i]));
                    } catch (IllegalArgumentException notAnEntry) {
                        throw new IllegalStateException("the JDBC host allowlist record (" + SECRET_PATH
                                + ") is malformed: entry " + (i + 1) + " is not host:port", notAnEntry);
                    }
                }
            }
            return Optional.of(new Declared(hosts, (String) stamp));
        }

        /** The registry record this declaration is: {@link #HOSTS}, and {@link #MIGRATED_AT} once stamped. */
        public Map<String, Object> toRecord() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put(HOSTS, String.join(",", hosts.stream().map(HostPort::toString).toList()));
            if (migratedAt != null) {
                data.put(MIGRATED_AT, migratedAt);
            }
            return data;
        }
    }

    /** Where a door reads the declared allowlist. */
    @FunctionalInterface
    public interface Source {

        /**
         * The declared allowlist, or EMPTY when none is declared.
         *
         * @throws PartlyUnreadable when the list is declared in more than one place and only some could be read
         * @throws RuntimeException when it cannot be read or is malformed — never an empty answer for that
         */
        Optional<Declared> read();
    }

    /** A process's installation of its source ({@link #install}); closing it uninstalls exactly that source. */
    public interface Installation extends AutoCloseable {

        @Override
        void close();
    }

    /** The allowlist the registry declares, read through {@code secrets} at every judgement (its cache bounds the cost). */
    public static Source registry(SecretsProvider secrets) {
        return registry(() -> secrets);
    }

    /**
     * As {@link #registry(SecretsProvider)}, the provider resolved at every judgement instead of when the source is made:
     * for an installation that must exist before the provider's own bean does.
     */
    public static Source registry(java.util.function.Supplier<? extends SecretsProvider> secrets) {
        Objects.requireNonNull(secrets, "no secrets provider supplier");
        return () -> Declared.fromRecord(Objects.requireNonNull(secrets.get(), "no secrets provider")
                .readJdbcHostAllowlist());
    }

    /** A fixed declaration admitting exactly {@code hosts} — a test's, or a tool's that declares its own. */
    public static Source declared(Collection<HostPort> hosts) {
        Declared declared = new Declared(Set.copyOf(hosts), null);
        return () -> Optional.of(declared);
    }

    /**
     * Installs {@code source} for the doors handed a bare url ({@link #requireInstalled}), replacing the one installed
     * before; closing the answer restores that one, unless another was installed since.
     */
    public static Installation install(Source source) {
        Objects.requireNonNull(source, "source");
        Source previous = INSTALLED.getAndSet(source);
        return () -> INSTALLED.compareAndSet(source, previous);
    }

    /**
     * The endpoint {@code url} connects to — its one host, lower-cased, and its port (the url's own, or its driver's
     * without one) — judged by nothing but the url's form: what the one-time migration seeds from, and what an
     * allowlist entry for the url must name.
     *
     * @throws JdbcUrlAllowlist.Refused when the url's form or parameters are refused
     */
    public static HostPort endpointOf(String url, String datasourceId) {
        return JdbcUrlAllowlist.endpoint(url, datasourceId);
    }

    /**
     * The endpoint {@code url} connects to, when {@code source} declares it.
     *
     * @param datasourceId the registry id the url belongs to, named in the refusal; null for a url reaching a
     *                     connection without one
     * @throws JdbcUrlAllowlist.Refused when the url's form or parameters are refused (judged first)
     * @throws Refused                  when the endpoint is not on the declared list, or no list is declared
     * @throws Unverifiable             when the list cannot be read or is malformed
     */
    public static HostPort require(String url, String datasourceId, Source source) {
        HostPort endpoint = JdbcUrlAllowlist.endpoint(url, datasourceId);
        Optional<Declared> declared;
        try {
            declared = Objects.requireNonNull(source, "no JDBC host allowlist source").read();
            Objects.requireNonNull(declared, "the JDBC host allowlist source answered nothing");
        } catch (PartlyUnreadable partly) {
            if (partly.readable().admits(endpoint)) {
                return endpoint;
            }
            String cause = (partly.getCause() == null ? partly : partly.getCause()).getClass().getSimpleName();
            LOG.warn("JDBC host allowlist could NOT be checked for {} ({}) — refused: part of the allowlist could not be"
                    + " read, and the part that could does not hold it. This is not a refusal of the host.",
                    subject(datasourceId), endpoint, partly);
            throw new Unverifiable(prefix(datasourceId, false) + "part of the JDBC host allowlist could not be read ("
                    + cause + "), and the part that could does not admit '" + endpoint + "', so it is not admitted",
                    partly);
        } catch (RuntimeException unreadable) {
            LOG.warn("JDBC host allowlist could NOT be checked for {} ({}) — refused: an allowlist that cannot be read"
                    + " admits nothing. This is not a refusal of the host.", subject(datasourceId), endpoint, unreadable);
            throw new Unverifiable(prefix(datasourceId, false) + "the JDBC host allowlist could not be read ("
                    + unreadable.getClass().getSimpleName() + "), so nothing is admitted", unreadable);
        }
        if (declared.isEmpty()) {
            LOG.warn("JDBC host allowlist is NOT SET — refused {} for {}: every host is refused until an admin declares"
                    + " the list ({}) or the one-time migration seeds it", endpoint, subject(datasourceId), SECRET_PATH);
            throw new Refused(prefix(datasourceId, true) + "the JDBC host allowlist is not set, so every host is refused"
                    + " (an admin declares it, and an upgrade runs the one-time migration first:"
                    + " docs/runbooks/jdbc-host-allowlist.md)");
        }
        if (!declared.get().admits(endpoint)) {
            LOG.warn("JDBC host allowlist REFUSED {} for {}: not on the allowlist", endpoint, subject(datasourceId));
            throw new Refused(prefix(datasourceId, true) + "'" + endpoint + "' is not on the JDBC host allowlist (an admin"
                    + " adds it with " + MANAGE_GRANT + ")");
        }
        return endpoint;
    }

    /**
     * {@link #require(String, String, Source)} against the source this process installed ({@link #install}) — for a
     * door handed a bare url, with no registry in hand.
     *
     * @throws Unverifiable when the process installed none: nothing is admitted then
     */
    public static HostPort requireInstalled(String url, String datasourceId) {
        Source source = INSTALLED.get();
        if (source == null) {
            HostPort endpoint = JdbcUrlAllowlist.endpoint(url, datasourceId);
            LOG.warn("JDBC host allowlist could NOT be checked for {} ({}) — refused: this process installed no"
                    + " allowlist source", subject(datasourceId), endpoint);
            throw new Unverifiable(prefix(datasourceId, false) + "this process installed no JDBC host allowlist, so"
                    + " nothing is admitted", null);
        }
        return require(url, datasourceId, source);
    }

    private static String prefix(String datasourceId, boolean refused) {
        String verdict = refused ? "is refused" : "could not be checked";
        return datasourceId == null ? "JDBC host " + verdict + ": "
                : "Datasource host " + verdict + " for id " + OneLine.of(datasourceId) + ": ";
    }

    private static String subject(String datasourceId) {
        return datasourceId == null ? "a url with no registry id" : "datasource '" + OneLine.of(datasourceId) + "'";
    }

    /** A host the allowlist refuses — not on it, or no list declared: an {@link IllegalArgumentException} (a 400). */
    public static final class Refused extends IllegalArgumentException {

        private static final long serialVersionUID = 1L;

        private Refused(String message) {
            super(message);
        }
    }

    /**
     * A list declared in more than one place, of which only some could be read: the OSS plane's
     * operator variable read, the one-time migration's stored record not. What was read admits its endpoints; every
     * other endpoint could not be checked — refused, never as "not allowed", and never admitted. Thrown by a source (or
     * the secrets port it reads); anything that does not judge it treats it as the whole list unreadable.
     */
    public static final class PartlyUnreadable extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        private final transient Declared readable;

        /**
         * @param readable what could be read: the endpoints it declares are admitted
         * @param cause    why the rest could not be
         */
        public PartlyUnreadable(Declared readable, IllegalStateException cause) {
            super("part of the JDBC host allowlist could not be read: " + Objects.requireNonNull(cause, "cause")
                    .getMessage(), cause);
            this.readable = Objects.requireNonNull(readable, "readable");
        }

        /** The part of the list that could be read. */
        public Declared readable() {
            return readable;
        }
    }

    /**
     * The allowlist could not be checked — unreadable, malformed, or not installed: an {@link IllegalStateException},
     * never a 400 and never "allowed".
     */
    public static final class Unverifiable extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        private Unverifiable(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
