// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import de.dappit.iron.util.OneLine;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The rule of a datasource that is reached only through a gear, the edge connector in a customer's network
 * ({@link DatasourceRegistryEntry#via}): what such an entry may hold, and the one refusal of every path that would connect
 * to it directly. It fails closed: an entry that names a gear or a route is refused whatever else it holds, a url slipped
 * in beside the gear included. This release has no connection through a gear, so every use of such an entry is refused.
 *
 * <p>No message repeats a url, a username, a password, or a {@code via} or {@code route} that is no id (it may be any of
 * the three, put under the wrong key).
 */
public final class SentinelGear {

    /** The refusal's code: it starts the message, and the API doors hand it out as data. */
    public static final String REQUIRED = "SENTINEL_GEAR_REQUIRED";

    private static final Pattern ID = Pattern.compile(DatasourceRegistryEntry.ID_PATTERN);

    private SentinelGear() {
    }

    /**
     * Refuses {@code entry} when it names a gear. Every place that turns an entry into a connection calls this before it
     * reads the url; a test of Iron-Flow's build holds it.
     *
     * @throws Required naming the datasource and the gear
     */
    public static void requireDirect(String datasourceId, DatasourceRegistryEntry entry) {
        if (entry != null && entry.namesGear()) {
            throw new Required(datasourceId, entry.via());
        }
    }

    /**
     * {@link #requireDirect(String, DatasourceRegistryEntry)} for a record read raw, which no
     * {@link DatasourceRegistryEntry} was made of.
     *
     * @throws Required naming the record and the gear
     */
    public static void requireDirect(String recordName, Map<String, ?> data) {
        if (data == null) {
            return;
        }
        String via = declared(data, DatasourceRegistryEntry.VIA_KEY);
        if (via != null || declared(data, DatasourceRegistryEntry.ROUTE_KEY) != null) {
            throw new Required(recordName, via);
        }
    }

    /** The {@code via} or {@code route} a stored record declares, as it stands there: a blank one is declared, not absent. */
    public static String declared(Map<String, ?> data, String key) {
        Object value = data.get(key);
        return value == null ? null : value.toString();
    }

    /**
     * What every door that WRITES an entry asks: one that names a gear is well-formed ({@link #violation}); any other passes.
     *
     * @throws IllegalArgumentException naming the datasource and what is wrong, never a value
     */
    public static void requireWellFormed(String datasourceId, DatasourceRegistryEntry entry) {
        String violation = entry.namesGear() ? violation(entry) : null;
        if (violation != null) {
            throw new IllegalArgumentException(OneLine.of("Datasource gear entry is invalid for id " + datasourceId + ": " + violation));
        }
    }

    /**
     * What is wrong with an entry that names a gear or a route, or {@code null} when it is well-formed: it names both, each
     * by the registry id rule, and holds no url, no username, no password (an empty one is a declared one), no Iceberg
     * configuration and no StarRocks BE host, each of which is an address or a login of a direct connection.
     */
    public static String violation(DatasourceRegistryEntry entry) {
        if (!isId(entry.via())) {
            return entry.via() == null
                    ? "it declares a route and no gear (via)"
                    : "its gear (via) is no gear id";
        }
        if (!isId(entry.route())) {
            return entry.route() == null || entry.route().isBlank()
                    ? "it names a gear (via) and no route, the datasource's name in that gear"
                    : "its route is no name a gear can hold";
        }
        if (entry.url() != null && !entry.url().isBlank()) {
            return beside("a url");
        }
        if (entry.username() != null && !entry.username().isBlank()) {
            return beside("a username");
        }
        if (entry.password() != null) {
            return beside("a password");
        }
        if (entry.iceberg() != null || TargetType.fromDatabaseType(entry.databaseType()) == TargetType.ICEBERG) {
            return "an ICEBERG datasource is not reached through a gear (via)";
        }
        if (!entry.streamLoadBeHosts().isEmpty()) {
            return beside(DatasourceRegistryEntry.STREAM_LOAD_BE_HOSTS_KEY);
        }
        return null;
    }

    private static String beside(String what) {
        return "it holds " + what + " beside its gear (via): the address and the login of a datasource reached through a"
                + " gear stay with the gear";
    }

    private static boolean isId(String value) {
        return value != null && ID.matcher(value).matches();
    }

    /**
     * The gear refusal in {@code error} or its causes, or {@code null}: for a door that hands the code out as data, and for
     * a caller that answers other failures with an empty result and must not answer this one so.
     */
    public static Required in(Throwable error) {
        int depth = 0;
        for (Throwable t = error; t != null && depth < 32; t = t.getCause(), depth++) {
            if (t instanceof Required required) {
                return required;
            }
        }
        return null;
    }

    /** A direct connection to a datasource that is reached only through its gear, refused. */
    public static final class Required extends IllegalArgumentException {

        private static final long serialVersionUID = 1L;

        private Required(String datasourceId, String via) {
            super(OneLine.of(REQUIRED + ": datasource '" + datasourceId + "' is reached only through "
                    + (isId(via) ? "the gear '" + via + "'" : "a gear, which its entry does not name validly,")
                    + " and is never connected to directly; this release has no connection through a gear, so the datasource"
                    + " cannot be used"));
        }
    }
}
