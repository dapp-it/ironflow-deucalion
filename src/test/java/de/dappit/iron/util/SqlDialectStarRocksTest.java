// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * StarRocks impersonates MySQL completely on the wire (product name "MySQL", version() "8.0.33", and even
 * &#64;&#64;version_comment a bare build number — measured live 2026-08-24), so the ONLY reliable tell is a
 * probe of a StarRocks-only function. Without it, DDL was generated MySQL-flavoured and StarRocks refused it
 * ("Unexpected input '6'" on DATETIME(6)) — the plain-StarRocks target path had never worked.
 */
class SqlDialectStarRocksTest {

    private static Connection mysqlWire(boolean probeSucceeds) throws SQLException {
        return mysqlWire("MySQL", probeSucceeds ? null : new SQLException("FUNCTION db.current_version does not exist", "42000", 1305));
    }

    /** A server of the MySQL wire that names itself {@code product} and answers the probe, or refuses it with {@code refusal}. */
    private static Connection mysqlWire(String product, SQLException refusal) throws SQLException {
        Connection c = mock(Connection.class);
        DatabaseMetaData md = mock(DatabaseMetaData.class);
        when(c.getMetaData()).thenReturn(md);
        when(md.getDatabaseProductName()).thenReturn(product);
        Statement st = mock(Statement.class);
        when(c.createStatement()).thenReturn(st);
        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true);
        if (refusal == null) {
            when(st.executeQuery(anyString())).thenReturn(rs);
        } else {
            when(st.executeQuery(anyString())).thenThrow(refusal).thenReturn(rs);
        }
        return c;
    }

    @Test
    @DisplayName("a MySQL-wire server that answers current_version() is StarRocks")
    void probeIdentifiesStarRocks() throws SQLException {
        SqlDialect d = SqlDialect.of(mysqlWire(true));
        assertThat(d).isEqualTo(SqlDialect.STARROCKS);
        assertThat(d.isMySqlFamily()).as("StarRocks keeps every MySQL-family behaviour (backticks, catalog-as-schema)").isTrue();
        assertThat(d.isStarRocks()).isTrue();
        assertThat(d.quoteIdentifier("col")).isEqualTo("`col`");
    }

    @Test
    @DisplayName("a genuine MySQL refuses the probe and stays MYSQL_FAMILY")
    void genuineMySqlStaysMySql() throws SQLException {
        SqlDialect d = SqlDialect.of(mysqlWire(false));
        assertThat(d).isEqualTo(SqlDialect.MYSQL_FAMILY);
        assertThat(d.isStarRocks()).isFalse();
    }

    /**
     * What the servers answered when they were asked: MySQL 9.7.4 and 8.4.13 give 1305 with a database in the url, 1046 without one, and
     * 1370 to a user without the right to run functions; MariaDB 11.8.10 gives 1305 with a database and without (2026-12-31).
     */
    @Test
    @DisplayName("each measured way to say that the function is not there is an answer, and is asked for once")
    void eachMeasuredWayToSayThatTheFunctionIsNotThereIsAnAnswer() throws SQLException {
        for (SQLException missing : List.of(new SQLException("FUNCTION probe.current_version does not exist", "42000", 1305),
                new SQLException("No database selected", "3D000", 1046),
                new SQLException("execute command denied to user 'reader'@'%' for routine 'probe.current_version'", "42000", 1370))) {
            for (String product : List.of("MySQL", "MariaDB")) {
                Connection c = mysqlWire(product, missing);
                assertThat(SqlDialect.of(c)).as(product + " " + missing.getErrorCode()).isEqualTo(SqlDialect.MYSQL_FAMILY);
                assertThat(SqlDialect.of(c)).as("kept").isEqualTo(SqlDialect.MYSQL_FAMILY);
                verify(c, times(1)).createStatement();
            }
        }
    }

    @Test
    @DisplayName("a probe that times out or fails is no answer: it is said, not kept, and the next caller asks again")
    void aProbeThatTimesOutOrFailsIsNoAnswer() throws SQLException {
        for (SQLException failed : List.of(new SQLTimeoutException("Statement cancelled due to timeout or client request"),
                new SQLException("Communications link failure", "08S01", 0),
                new SQLException("Query execution was interrupted", "70100", 1317),
                new SQLException("Backend node not found. Check if any backend node is down.", "HY000", 1064),
                new SQLException("FUNCTION current_version does not exist"))) {
            Connection starRocks = mysqlWire("MySQL", failed);
            assertThatThrownBy(() -> SqlDialect.of(starRocks)).as(failed.getMessage()).isInstanceOf(SQLException.class)
                    .hasMessageContaining("StarRocks or MySQL is not known").hasMessageContaining(failed.getMessage()).hasCause(failed)
                    .satisfies(e -> assertThat(((SQLException) e).getSQLState()).isEqualTo(failed.getSQLState()))
                    .satisfies(e -> assertThat(((SQLException) e).getErrorCode()).isEqualTo(failed.getErrorCode()));
            assertThat(SqlDialect.of(starRocks)).as("asked again").isEqualTo(SqlDialect.STARROCKS);
        }
    }

    @Test
    @DisplayName("a probe without a row is no answer either")
    void aProbeWithoutARowIsNoAnswer() throws SQLException {
        Connection c = mysqlWire(true);
        when(c.createStatement().executeQuery("SELECT current_version()").next()).thenReturn(false);
        assertThatThrownBy(() -> SqlDialect.of(c)).isInstanceOf(SQLException.class).hasMessageContaining("StarRocks or MySQL is not known");
    }

    @Test
    @DisplayName("detection is cached per connection — DDL generation must not probe once per column")
    void detectionIsCachedPerConnection() throws SQLException {
        Connection c = mysqlWire(true);
        assertThat(SqlDialect.of(c)).isEqualTo(SqlDialect.STARROCKS);
        assertThat(SqlDialect.of(c)).isEqualTo(SqlDialect.STARROCKS);
        verify(c, times(1)).createStatement();
    }
}
