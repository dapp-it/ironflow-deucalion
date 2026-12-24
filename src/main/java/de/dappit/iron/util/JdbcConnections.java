// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import de.dappit.iron.model.JdbcEndpoint;
import de.dappit.iron.model.JdbcHostAllowlist;
import de.dappit.iron.model.JdbcUrlAllowlist;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Single entry point for opening a JDBC {@link Connection} from a
 * {@link JdbcEndpoint}. Replaces the {@code DriverManager.getConnection(url,
 * username, password)} triple-arg pattern that was duplicated across 9+ call
 * sites.
 *
 * <p>Centralising the call gives one place to add JDBC driver-loading guards,
 * tracing, or metrics without a sweep across the codebase.
 */
public final class JdbcConnections {

    private JdbcConnections() {}

    /**
     * Opens a {@link Connection} for {@code endpoint}. Caller closes.
     *
     * @throws JdbcUrlAllowlist.Refused     when the url (as it reaches here, rewrites included) is one the driver
     *                                      parameter allowlist refuses — before the driver sees it
     * @throws JdbcHostAllowlist.Refused    when its host and port are not on the JDBC host allowlist, judged
     *                                      against the source this process installed
     * @throws JdbcHostAllowlist.Unverifiable when that allowlist cannot be checked
     */
    public static Connection open(JdbcEndpoint endpoint) throws SQLException {
        if (endpoint == null) {
            throw new IllegalArgumentException("JdbcEndpoint is required");
        }
        JdbcUrlAllowlist.require(endpoint.url(), null);
        JdbcHostAllowlist.requireInstalled(endpoint.url(), null);
        return DriverManager.getConnection(endpoint.url(), endpoint.username(), endpoint.password());
    }

    /**
     * Opens a {@link Connection} from raw URL + credentials. Prefer
     * {@link #open(JdbcEndpoint)} when an endpoint object is available.
     *
     * @throws JdbcUrlAllowlist.Refused as {@link #open(JdbcEndpoint)}, and the host allowlist's refusals as there
     */
    public static Connection open(String url, String username, String password) throws SQLException {
        JdbcHostAllowlist.requireInstalled(requireUrl(url), null);
        return DriverManager.getConnection(url, username, password);
    }

    /**
     * {@link #open(String, String, String)}, the host and port judged against {@code hosts} — the source the caller
     * holds (its registry's, {@code DatasourceRegistry.hostAllowlist()}) — instead of the one this process installed:
     * for an opening that can run before the installation, while the application context is refreshed.
     * A null source, or one that cannot be read, admits nothing.
     *
     * @throws JdbcUrlAllowlist.Refused       as {@link #open(JdbcEndpoint)}
     * @throws JdbcHostAllowlist.Refused      when the host and port are not on {@code hosts}' list, or it declares none
     * @throws JdbcHostAllowlist.Unverifiable when {@code hosts} is null or cannot be read
     */
    public static Connection open(String url, String username, String password, JdbcHostAllowlist.Source hosts)
            throws SQLException {
        JdbcHostAllowlist.require(requireUrl(url), null, hosts);
        return DriverManager.getConnection(url, username, password);
    }

    /** {@code url}, once it is present and its driver's parameter allowlist admits it. */
    private static String requireUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("JDBC URL is required");
        }
        JdbcUrlAllowlist.require(url, null);
        return url;
    }
}
