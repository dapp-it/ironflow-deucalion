// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.List;

/**
 * A JDBC connection's url and login, as the datasource registry resolved them. {@code streamLoadBeHosts} carries the
 * entry's declared StarRocks BE hosts ({@link DatasourceRegistryEntry#streamLoadBeHosts}) to the Stream Load
 * of a StarRocks target; empty for every other endpoint, and for a StarRocks one that declares none.
 */
public record JdbcEndpoint(String url, String username, String password, List<String> streamLoadBeHosts) {

    public JdbcEndpoint {
        streamLoadBeHosts = streamLoadBeHosts == null ? List.of() : List.copyOf(streamLoadBeHosts);
    }

    /** An endpoint declaring no StarRocks BE host. */
    public JdbcEndpoint(String url, String username, String password) {
        this(url, username, password, List.of());
    }

    /**
     * The login is declared or refused — a username, and a password that is empty only
     * when it was declared empty (a passwordless login: StarRocks' {@code root}, a trust-auth PostgreSQL). A missing
     * password used to connect as {@code ""}. The one check every connection path shares; the url is never put in the
     * message (it may carry credentials).
     *
     * @param datasourceId the datasource the endpoint belongs to, named in the refusal; null when the caller has none
     * @return this endpoint
     * @throws IllegalArgumentException naming the datasource and what is missing
     */
    public JdbcEndpoint requireDeclaredLogin(String datasourceId) {
        String which = datasourceId == null ? "the datasource" : "datasource " + datasourceId;
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("No username is declared for " + which);
        }
        if (password == null) {
            throw new IllegalArgumentException("No password is declared for " + which
                    + ": declare it, or declare an empty one for a passwordless login");
        }
        return this;
    }

    @Override
    public String toString() {
        return SecretComponents.redacted(this);
    }
}
