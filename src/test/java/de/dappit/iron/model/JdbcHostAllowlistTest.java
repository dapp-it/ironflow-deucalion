// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.dappit.iron.model.JdbcHostAllowlist.Declared;
import de.dappit.iron.model.JdbcHostAllowlist.HostPort;
import de.dappit.iron.port.SecretsProvider;
import de.dappit.iron.service.SecretNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * The JDBC host allowlist, judged once here for every door that applies it: an endpoint on the declared list
 * is admitted; one off it is refused naming the host AND port; an UNSET list refuses every host; a list that cannot be
 * read, or is malformed, is "could not be checked" — refused as well, but never said or logged as "not allowed", and
 * never admitted. A url without a port is judged at the port its driver connects to.
 */
class JdbcHostAllowlistTest {

    private static final JdbcHostAllowlist.Source SEEDED = JdbcHostAllowlist.declared(List.of(
            HostPort.parse("source-db:5432"), HostPort.parse("starrocks:9030"), HostPort.parse("mysql-source:3306"),
            HostPort.parse("[::1]:5432")));

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(JdbcHostAllowlist.class);

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    @Test
    void anEndpointOnTheListIsAdmitted_atItsOwnPortOrTheOneItsDriverConnectsTo() {
        assertThat(JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src", SEEDED))
                .isEqualTo(new HostPort("source-db", 5432));
        assertThat(JdbcHostAllowlist.require("jdbc:postgresql://SOURCE-DB/source?sslmode=require", "src", SEEDED))
                .as("no port: pgJDBC connects to 5432; a host compares lower-cased")
                .isEqualTo(new HostPort("source-db", 5432));
        assertThat(JdbcHostAllowlist.require("jdbc:mysql://mysql-source/sales?useSSL=false", null, SEEDED))
                .as("no port: Connector/J connects to 3306").isEqualTo(new HostPort("mysql-source", 3306));
        assertThat(JdbcHostAllowlist.require("jdbc:mysql://starrocks:9030/source_sr", "sr", SEEDED))
                .isEqualTo(new HostPort("starrocks", 9030));
        assertThat(JdbcHostAllowlist.require("jdbc:postgresql://[::1]:5432/db", "v6", SEEDED))
                .isEqualTo(new HostPort("[::1]", 5432));
    }

    @Test
    void anEndpointOffTheListIsRefusedNamingItsHostAndPort_aSecondPortOnAListedHostIncluded() {
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://evil.example:5432/x", "pg-x", SEEDED))
                .isInstanceOf(JdbcHostAllowlist.Refused.class)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Datasource host is refused for id pg-x: 'evil.example:5432' is not on the JDBC host"
                        + " allowlist (an admin adds it with egress:jdbc-hosts:manage)");
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:6432/source", null, SEEDED))
                .isInstanceOf(JdbcHostAllowlist.Refused.class)
                .hasMessageStartingWith("JDBC host is refused: 'source-db:6432' is not on the JDBC host allowlist");
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:mysql://source-db/x", "my", SEEDED))
                .as("Connector/J's default port is judged, not the listed host's other port")
                .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("'source-db:3306'");
        assertThat(logs.list).anySatisfy(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getFormattedMessage()).contains("REFUSED evil.example:5432 for datasource 'pg-x'")
                    .contains("not on the allowlist");
        });
    }

    @Test
    void anUnsetListRefusesEveryHost_andSaysItIsNotSet() {
        JdbcHostAllowlist.Source unset = Optional::empty;

        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src", unset))
                .isInstanceOf(JdbcHostAllowlist.Refused.class)
                .hasMessage("Datasource host is refused for id src: the JDBC host allowlist is not set, so every host is"
                        + " refused (an admin declares it, and an upgrade runs the one-time migration first:"
                        + " docs/runbooks/jdbc-host-allowlist.md)");
        assertThat(logs.list).anySatisfy(e -> assertThat(e.getFormattedMessage()).contains("is NOT SET")
                .contains("source-db:5432"));
    }

    @Test
    void aDeclaredEmptyListAdmitsNothing_asAListOffWhichTheHostIs() {
        JdbcHostAllowlist.Source none = JdbcHostAllowlist.registry(provider(Map.of(JdbcHostAllowlist.HOSTS, "")));

        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src", none))
                .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("is not on the JDBC host allowlist");
    }

    @Test
    void anUnreadableList_isCouldNotBeChecked_neverNotAllowed_andNeverAdmitted() {
        IllegalStateException sealed = new IllegalStateException("Vault is sealed");
        JdbcHostAllowlist.Source unreadable = () -> {
            throw sealed;
        };

        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src", unreadable))
                .isInstanceOf(JdbcHostAllowlist.Unverifiable.class)
                .isNotInstanceOf(IllegalArgumentException.class)
                .hasMessage("Datasource host could not be checked for id src: the JDBC host allowlist could not be read"
                        + " (IllegalStateException), so nothing is admitted")
                .hasCause(sealed);
        assertThat(logs.list).anySatisfy(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getFormattedMessage()).contains("could NOT be checked for datasource 'src'")
                    .contains("This is not a refusal of the host").doesNotContain("REFUSED");
            assertThat(e.getThrowableProxy().getMessage()).isEqualTo("Vault is sealed");
        });
    }

    @Test
    void aMalformedRecord_isCouldNotBeChecked_neverEchoingIt() {
        for (Map<String, Object> malformed : List.<Map<String, Object>>of(
                Map.of("note", "no hosts member"),
                Map.of(JdbcHostAllowlist.HOSTS, List.of("source-db:5432")),
                Map.of(JdbcHostAllowlist.HOSTS, "source-db"),
                Map.of(JdbcHostAllowlist.HOSTS, "source-db:5432,,target-db:5432"),
                Map.of(JdbcHostAllowlist.HOSTS, "source-db:99999"),
                Map.of(JdbcHostAllowlist.HOSTS, "s3cret@evil:5432"),
                Map.of(JdbcHostAllowlist.HOSTS, "source-db:5432", JdbcHostAllowlist.MIGRATED_AT, 42))) {
            assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src",
                    JdbcHostAllowlist.registry(provider(malformed))))
                    .as(malformed.toString())
                    .isInstanceOf(JdbcHostAllowlist.Unverifiable.class)
                    .hasMessageContaining("could not be checked")
                    .cause().hasMessageContaining("is malformed").message().doesNotContain("s3cret");
        }
    }

    /**
     * A list declared in two places of which one could not be read (the OSS plane: the operator's variable read, the
     * migration's stored record not): what was read admits its endpoints, and every other endpoint
     * is "could not be checked" — never "not allowed", never admitted.
     */
    @Test
    void aListReadInPart_admitsWhatWasRead_andEveryOtherEndpointCouldNotBeChecked() {
        IllegalStateException sealed = new IllegalStateException("the stored record cannot be decrypted");
        JdbcHostAllowlist.Source partly = () -> {
            throw new JdbcHostAllowlist.PartlyUnreadable(new Declared(Set.of(HostPort.parse("source-db:5432")), null),
                    sealed);
        };

        assertThat(JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src", partly))
                .isEqualTo(new HostPort("source-db", 5432));
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://warehouse:5439/dw", "dw", partly))
                .isInstanceOf(JdbcHostAllowlist.Unverifiable.class)
                .isNotInstanceOf(IllegalArgumentException.class)
                .hasMessage("Datasource host could not be checked for id dw: part of the JDBC host allowlist could not"
                        + " be read (IllegalStateException), and the part that could does not admit 'warehouse:5439', so"
                        + " it is not admitted")
                .hasRootCause(sealed);
        assertThat(logs.list).anySatisfy(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getFormattedMessage()).contains("could NOT be checked for datasource 'dw' (warehouse:5439)")
                    .contains("This is not a refusal of the host").doesNotContain("REFUSED");
        });
        assertThat(logs.list).noneSatisfy(e -> assertThat(e.getFormattedMessage()).contains("source-db"));
    }

    @Test
    void theRegistryReadsTheRecordThroughTheSecretsPort_anAbsentSecretIsUnset_anyOtherFailurePropagates() {
        SecretsProvider absent = mock(SecretsProvider.class);
        when(absent.readJdbcHostAllowlist()).thenCallRealMethod();
        when(absent.readSecret(JdbcHostAllowlist.SECRET_PATH)).thenThrow(new SecretNotFoundException("404"));
        assertThat(JdbcHostAllowlist.registry(absent).read()).isEmpty();

        SecretsProvider denied = mock(SecretsProvider.class);
        when(denied.readJdbcHostAllowlist()).thenCallRealMethod();
        when(denied.readSecret(JdbcHostAllowlist.SECRET_PATH)).thenThrow(new IllegalStateException("403"));
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:5432/source", "src",
                JdbcHostAllowlist.registry(denied))).isInstanceOf(JdbcHostAllowlist.Unverifiable.class);

        SecretsProvider seeded = mock(SecretsProvider.class);
        when(seeded.readJdbcHostAllowlist()).thenCallRealMethod();
        when(seeded.readSecret(JdbcHostAllowlist.SECRET_PATH))
                .thenReturn(Map.of(JdbcHostAllowlist.HOSTS, " source-db:5432 , Target-DB:5432"));
        assertThat(JdbcHostAllowlist.registry(seeded).read()).contains(
                new Declared(Set.of(new HostPort("source-db", 5432), new HostPort("target-db", 5432)), null));
    }

    /** The installer exists before the provider's own bean does, so its source resolves the provider late. */
    @Test
    void aSupplierRegistryResolvesItsProviderAtEveryJudgement_notWhenTheSourceIsMade() {
        java.util.concurrent.atomic.AtomicReference<SecretsProvider> holder = new java.util.concurrent.atomic.AtomicReference<>();
        JdbcHostAllowlist.Source source = JdbcHostAllowlist.registry(holder::get);   // made before any provider exists

        assertThatThrownBy(source::read).isInstanceOf(NullPointerException.class).hasMessage("no secrets provider");
        holder.set(provider(Map.of(JdbcHostAllowlist.HOSTS, "source-db:5432")));
        assertThat(source.read()).contains(new Declared(Set.of(new HostPort("source-db", 5432)), null));
        holder.set(provider(Map.of(JdbcHostAllowlist.HOSTS, "other-db:5432")));
        assertThat(source.read()).as("read at every judgement: the provider's current answer counts")
                .contains(new Declared(Set.of(new HostPort("other-db", 5432)), null));
        assertThatThrownBy(() -> JdbcHostAllowlist.registry((java.util.function.Supplier<SecretsProvider>) null))
                .isInstanceOf(NullPointerException.class).hasMessage("no secrets provider supplier");
    }

    @Test
    void aUrlTheParameterAllowlistRefusesIsRefusedAsSuch_beforeAnyHostIsJudged() {
        JdbcHostAllowlist.Source unread = () -> {
            throw new AssertionError("the allowlist must not be read for a refused url");
        };

        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:mysql://source-db:3306/x?allowLoadLocalInfile=true",
                "my", unread)).isInstanceOf(JdbcUrlAllowlist.Refused.class).hasMessageContaining("allowLoadLocalInfile");
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:0/x", "pg", unread))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class).hasMessageContaining("not a TCP port");
        assertThatThrownBy(() -> JdbcHostAllowlist.require("jdbc:postgresql://source-db:65536/x", "pg", unread))
                .isInstanceOf(JdbcUrlAllowlist.Refused.class).hasMessageContaining("not a TCP port");
    }

    @Test
    void theRecordRoundTrips_addingKeepsEveryDeclaredEntry_andRemovingRemovesOnlyThatOne() {
        Declared declared = JdbcHostAllowlist.Declared.fromRecord(Map.of(JdbcHostAllowlist.HOSTS,
                "target-db:5432,source-db:5432")).orElseThrow();
        Declared widened = declared.with(List.of(HostPort.parse("starrocks:9030"), HostPort.parse("source-db:5432")));
        Declared stamped = widened.migrated("2026-11-14T10:00:00Z");

        assertThat(stamped.toRecord()).containsExactly(
                Map.entry(JdbcHostAllowlist.HOSTS, "source-db:5432,starrocks:9030,target-db:5432"),
                Map.entry(JdbcHostAllowlist.MIGRATED_AT, "2026-11-14T10:00:00Z"));
        assertThat(Declared.fromRecord(stamped.toRecord())).contains(stamped);
        assertThat(stamped.without(HostPort.parse("starrocks:9030")).hosts())
                .containsExactly(HostPort.parse("source-db:5432"), HostPort.parse("target-db:5432"));
        assertThat(new Declared(Set.of(), null).toRecord()).containsExactly(Map.entry(JdbcHostAllowlist.HOSTS, ""));
    }

    @Test
    void anEntryNamesItsPort_neverDefaulted_andIsRefusedWithoutEchoingWhatWasGiven() {
        assertThat(HostPort.parse("[FD00::12]:3306")).isEqualTo(new HostPort("[fd00::12]", 3306));
        for (String notAnEntry : new String[] {"source-db", "source-db:", ":5432", "source-db:0", "::1:5432",
                "s3cret@host:5432", "host:5432/db", "", null}) {
            assertThatThrownBy(() -> HostPort.parse(notAnEntry)).as(String.valueOf(notAnEntry))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("a JDBC host allowlist entry is host:port (a name, an IPv4 address or a bracketed IPv6"
                            + " one, and a port 1-65535)");
        }
    }

    /** A container name with an underscore is no host here, and the refusal says which character it is. */
    @Test
    void aHostWithAnUnderscoreIsRefusedNamingTheUnderscore_inAnEntryAndInAUrl_neverEchoingIt() {
        assertThatThrownBy(() -> HostPort.parse("star_rocks:9030"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("underscore").hasMessageNotContaining("star_rocks");
        for (String url : new String[] {"jdbc:mysql://star_rocks:9030/demo", "jdbc:mysql://star_rocks", "jdbc:postgresql://a_b/x?ssl=true"}) {
            assertThat(JdbcUrlAllowlist.refusal(url)).as(url).contains("underscore").doesNotContain("star_rocks").doesNotContain("a_b");
        }
        assertThat(JdbcUrlAllowlist.refusal("jdbc:mysql://user_x:pw@host:9030/demo")).as("user info is its own mistake")
                .contains("no user info").doesNotContain("underscore");
        assertThat(JdbcUrlAllowlist.refusal("jdbc:mysql://star-rocks:9030/my_db")).as("a database may have one").isNull();
    }

    @Test
    void aDoorWithoutTheRegistryInHand_refusesWhenItsProcessInstalledNoList_andJudgesTheOneItInstalled() {
        assertThatThrownBy(() -> JdbcHostAllowlist.requireInstalled("jdbc:postgresql://source-db:5432/x", null))
                .isInstanceOf(JdbcHostAllowlist.Unverifiable.class)
                .hasMessage("JDBC host could not be checked: this process installed no JDBC host allowlist, so nothing"
                        + " is admitted");

        try (JdbcHostAllowlist.Installation first = JdbcHostAllowlist.install(SEEDED)) {
            assertThatCode(() -> JdbcHostAllowlist.requireInstalled("jdbc:postgresql://source-db:5432/x", null))
                    .doesNotThrowAnyException();
            JdbcHostAllowlist.Installation second = JdbcHostAllowlist.install(Optional::empty);
            assertThatThrownBy(() -> JdbcHostAllowlist.requireInstalled("jdbc:postgresql://source-db:5432/x", null))
                    .isInstanceOf(JdbcHostAllowlist.Refused.class).hasMessageContaining("not set");
            second.close();
            assertThatCode(() -> JdbcHostAllowlist.requireInstalled("jdbc:postgresql://source-db:5432/x", null))
                    .as("closing an installation restores the one before it").doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> JdbcHostAllowlist.requireInstalled("jdbc:postgresql://source-db:5432/x", null))
                .isInstanceOf(JdbcHostAllowlist.Unverifiable.class);
    }

    private static SecretsProvider provider(Map<String, Object> record) {
        SecretsProvider secrets = mock(SecretsProvider.class);
        when(secrets.readJdbcHostAllowlist()).thenReturn(record);
        return secrets;
    }
}
