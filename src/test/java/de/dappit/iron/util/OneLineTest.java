// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.dappit.iron.api.IngestionStartRequest;
import de.dappit.iron.api.RequestRefusedException;
import de.dappit.iron.api.SettledInParent;
import de.dappit.iron.api.TablePolicyOverrides;
import de.dappit.iron.api.dto.NotFoundErrorDto;
import de.dappit.iron.model.DatasourceKind;
import de.dappit.iron.model.DatasourceRegistryEntry;
import de.dappit.iron.model.JdbcHostAllowlist;
import de.dappit.iron.model.JdbcUrlAllowlist;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.MeasureAggType;
import de.dappit.iron.model.RegionResidencyGuard;
import de.dappit.iron.model.StorageProvider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** What a caller wrote never begins a line of its own, neither in the log nor in a message. */
class OneLineTest {

    private static final String BREAKS = "[\\p{Cc}\\u2028\\u2029]";
    private static final String TEXT = "x'\nFAKE WARN\radmitted\u0085a\u2028b\u2029c\u001b[2K";

    @Test
    void everyControlCharacterAndLineSeparatorIsReplaced_andNothingElse() {
        assertThat(OneLine.of(TEXT)).isEqualTo("x'?FAKE WARN?admitted?a?b?c?[2K");
        assertThat(OneLine.of("Müller, (a) – 表\u00a0%")).isEqualTo("Müller, (a) – 表\u00a0%");
        assertThat(OneLine.of(List.of("a\nb", "c"))).isEqualTo("[a?b, c]");
        assertThat(OneLine.of(null)).isNull();
        assertThat(OneLine.breaks("a\u0085")).isTrue();
        assertThat(OneLine.breaks("a b")).isFalse();
    }

    @Test
    void aMessageThatQuotesACallersTextIsOneLine() {
        String url = "jdbc:postgresql://h:5432/d";
        Map<String, ThrowingCallable> refusals = new LinkedHashMap<>();
        refusals.put("the host allowlist", () -> JdbcHostAllowlist.require(url, TEXT, JdbcHostAllowlist.declared(List.of())));
        refusals.put("the url allowlist", () -> JdbcUrlAllowlist.require(url + "?x=1", TEXT));
        refusals.put("the job kind", () -> JobKind.require(TEXT));
        refusals.put("the partitioning column", () -> new IngestionStartRequest.PartitioningOptions("RANGE", List.of(TEXT)).requireValid());
        refusals.put("the policy", () -> RequestRefusedException.requirePolicy(TEXT));
        refusals.put("the policies of tables", () -> TablePolicyOverrides.parse(Map.of(TEXT, TEXT)));
        refusals.put("the datasource kind", () -> DatasourceKind.from(TEXT));
        refusals.put("the storage provider", () -> StorageProvider.resolveProvider(TEXT));
        refusals.put("the aggregate", () -> MeasureAggType.require(TEXT));
        refusals.put("the region", () -> DatasourceRegistryEntry.normalizeRegion(TEXT));
        refusals.put("the residency", () -> RegionResidencyGuard.check("eu", null, TEXT, TEXT));
        refusals.forEach((what, call) -> assertThat(catchThrowable(call)).as(what).isNotNull()
                .satisfies(refused -> assertThat(refused.getMessage()).as(what).contains("FAKE WARN").doesNotContainPattern(BREAKS)));
        for (String said : List.of(TableFilterRegex.noTablesMessage(TEXT, TEXT, 1), NotFoundErrorDto.of(TEXT).message(),
                SettledInParent.nothingLeft(TEXT, TEXT, 1))) {
            assertThat(said).contains("FAKE WARN").doesNotContainPattern(BREAKS);
        }
    }

    @Test
    void aLogLineThatQuotesACallersTextIsOneLine() {
        ListAppender<ILoggingEvent> lines = new ListAppender<>();
        lines.start();
        List<Logger> loggers = List.of((Logger) LoggerFactory.getLogger(JdbcHostAllowlist.class), (Logger) LoggerFactory.getLogger(JobKind.class),
                (Logger) LoggerFactory.getLogger(IngestionStartRequest.class));
        loggers.forEach(logger -> logger.addAppender(lines));
        try {
            catchThrowable(() -> JdbcHostAllowlist.require("jdbc:postgresql://h:5432/d", TEXT, JdbcHostAllowlist.declared(List.of())));
            JobKind.fromPersisted(TEXT);
            new IngestionStartRequest.TargetOptions(null, null, null, null, null, null, IngestionStartRequest.IcebergOptions.of(null, TEXT, null))
                    .toTableOptions(false);
        } finally {
            loggers.forEach(logger -> logger.detachAppender(lines));
        }
        assertThat(lines.list).hasSize(3).allSatisfy(line -> assertThat(line.getFormattedMessage()).contains("FAKE WARN").doesNotContainPattern(BREAKS));
    }
}
