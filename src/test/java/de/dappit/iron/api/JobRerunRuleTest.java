// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.IngestionJob;
import de.dappit.iron.model.IngestionTableRun;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.JobStatus;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

/** Which jobs can be run again. */
class JobRerunRuleTest {

    private static final IngestionTableRun RUN = new IngestionTableRun("tr-1", "job-1", "db", "src", "tgt", "sales",
            "orders", null, 1, ExecutionPolicy.TRUNCATE_THEN_INSERT, JobStatus.FAILED, "m", 0L, 0L, false, null, null, null);

    private static IngestionJob job(JobKind kind) {
        return new IngestionJob("job-1", "db", "sales", null, "src", "tgt", null, 1, ExecutionPolicy.TRUNCATE_THEN_INSERT,
                null, JobStatus.FAILED, "m", false, 1, 0, 0, false, kind, null, null, null, "alice");
    }

    @Test
    void anIngestionCanBeRunAgain() {
        assertThatCode(() -> JobRerunRule.require(job(JobKind.INGESTION))).doesNotThrowAnyException();
        assertThatCode(() -> JobRerunRule.requireForRun(RUN, Optional.of(job(JobKind.INGESTION)))).doesNotThrowAnyException();
    }

    /** Every constant but one, by exclusion: a kind added later is refused until somebody decides otherwise. */
    @ParameterizedTest
    @NullSource
    @EnumSource(value = JobKind.class, mode = EnumSource.Mode.EXCLUDE, names = "INGESTION")
    void everyOtherKindIsRefused_inASentenceForAPerson(JobKind kind) {
        assertThat(JobRerunRule.canRerun(kind)).isFalse();
        assertThatThrownBy(() -> JobRerunRule.require(job(kind))).isInstanceOf(RequestRefusedException.class)
                .hasMessageStartingWith("Job job-1 cannot be run again: ").hasMessageEndingWith(" Nothing was started.")
                .hasMessageNotContaining("de.dappit").hasMessageNotContaining("_");
        assertThatThrownBy(() -> JobRerunRule.requireForRun(RUN, Optional.of(job(kind))))
                .isInstanceOf(RequestRefusedException.class);
    }

    @Test
    void aRunWhoseJobIsNotFoundIsRefused() {
        assertThatThrownBy(() -> JobRerunRule.requireForRun(RUN, Optional.empty()))
                .isInstanceOf(RequestRefusedException.class).hasMessageContaining("tr-1").hasMessageContaining("not found");
    }
}
