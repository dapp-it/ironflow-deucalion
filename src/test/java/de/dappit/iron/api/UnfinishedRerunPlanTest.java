// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.dappit.iron.api.IngestionStartRequest.TablePolicyOverride;
import de.dappit.iron.api.UnfinishedRerunPlan.Settled;
import de.dappit.iron.api.dto.FilteredRerunInputDto;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.IngestionJob;
import de.dappit.iron.model.IngestionTableRun;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.JobStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What "rerun what did not finish" reruns. */
class UnfinishedRerunPlanTest {

    private static final ExecutionPolicy JOB = ExecutionPolicy.APPEND_ONLY;

    private static IngestionJob job(JobStatus status, int total, int succeeded) {
        return new IngestionJob("job-1", "db", "sales", "^.*$", "src", "tgt", null, 1, JOB, null, status,
                "m", false, total, succeeded, 0, false, JobKind.INGESTION, null, null, null, "alice");
    }

    private static IngestionTableRun run(String table, JobStatus status, ExecutionPolicy policy) {
        return new IngestionTableRun("tr-" + table, "job-1", "db", "src", "tgt", "sales", table, null, 1, policy,
                status, "m", 0L, 0L, false, null, null, null);
    }

    private static List<TablePolicyOverride> overrides(IngestionJob job, long succeeded, long awaiting) {
        return UnfinishedRerunPlan.overrides(job, new Settled(succeeded, awaiting), Map.of(), List.of());
    }

    private static String refusal(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(RequestRefusedException.class, call).getMessage();
    }

    @Test
    void aJobOfWhichMostTablesNeverStartedCanBeRerun_andNoTableIsNamed() {
        assertEquals(List.of(), overrides(job(JobStatus.CANCELLED, 10_000, 39), 39, 0));
        assertEquals(List.of(), overrides(job(JobStatus.FAILED, 0, 0), 0, 0), "a job that found no table yet");
        assertEquals(List.of(), overrides(job(JobStatus.AWAITING_APPROVAL, 3, 1), 1, 1), "one failed beside one that waits");
    }

    @Test
    void eachTableKeepsItsPolicy_fromTheLaunchWhenItNeverStarted_fromItsRecordWhenItDid_andASettledTableStatesNone() {
        List<TablePolicyOverride> kept = UnfinishedRerunPlan.overrides(job(JobStatus.CANCELLED, 9, 1), new Settled(1, 1),
                Map.of("sales.never_started", "DROP_AND_RECREATE", "sales.done", "DROP_AND_RECREATE",
                        "sales.waits", "DROP_AND_RECREATE"),
                List.of(run("done", JobStatus.SUCCEEDED, ExecutionPolicy.DROP_AND_RECREATE),
                        run("failed", JobStatus.FAILED, ExecutionPolicy.TRUNCATE_THEN_INSERT),
                        run("waits", JobStatus.AWAITING_APPROVAL, ExecutionPolicy.DROP_AND_RECREATE)));

        assertEquals(List.of(new TablePolicyOverride("sales", "failed", ExecutionPolicy.TRUNCATE_THEN_INSERT),
                new TablePolicyOverride("sales", "never_started", ExecutionPolicy.DROP_AND_RECREATE)), kept);
    }

    @Test
    void nothingToRerunWhenEveryTableIsSettled() {
        assertTrue(refusal(() -> overrides(job(JobStatus.SUCCEEDED, 3, 3), 3, 0)).contains("every table succeeded"));
        assertTrue(refusal(() -> overrides(job(JobStatus.AWAITING_APPROVAL, 3, 2), 2, 1)).contains("nothing to rerun"));
    }

    @Test
    void aJobThatHasNotEndedIsRefused_whatItDidNotFinishIsNotKnownYet() {
        assertTrue(refusal(() -> overrides(job(JobStatus.RUNNING, 3, 1), 1, 0)).contains("job-1 is RUNNING"));
        assertTrue(refusal(() -> overrides(job(JobStatus.QUEUED, 0, 0), 0, 0)).contains("job-1 is QUEUED"));
    }

    @Test
    void aJobWhoseRecordsDoNotCoverItsSuccessesIsRefused_itWouldRunFinishedTablesAgain() {
        assertTrue(refusal(() -> overrides(job(JobStatus.FAILED, 5, 3), 1, 0))
                .contains("counted 3 succeeded table(s) but has records of only 1"));
    }

    @Test
    void aSuccessCountsOnlyForTheSameCopy_soARerunThatLeavesTablesOutCannotChangeIt() {
        IngestionJob job = job(JobStatus.FAILED, 3, 1);
        UnfinishedRerunPlan.requireSameCopy(job, "src", "tgt", "db", JOB);

        assertTrue(refusal(() -> UnfinishedRerunPlan.requireSameCopy(job, "other", "tgt", "db", JOB)).contains("change the source"));
        assertTrue(refusal(() -> UnfinishedRerunPlan.requireSameCopy(job, "src", "other", "db", JOB)).contains("change the target"));
        assertTrue(refusal(() -> UnfinishedRerunPlan.requireSameCopy(job, "src", "tgt", null, JOB)).contains("change the database"));
        assertTrue(refusal(() -> UnfinishedRerunPlan.requireSameCopy(job, "src", "tgt", "db",
                ExecutionPolicy.TRUNCATE_THEN_INSERT)).contains("change the execution policy"));
    }

    @Test
    void theGraphqlInputMapsToTheRequest_andAnAbsentUnfinishedOnlyIsTheWholeLaunch() {
        FilteredRerunRequest absent = new FilteredRerunInputDto(null, null, null, null, null, null).toRequest();
        FilteredRerunRequest asked = new FilteredRerunInputDto(null, "src", "tgt", "db", "APPEND_ONLY", true).toRequest();

        assertFalse(absent.unfinishedOnly());
        assertTrue(asked.unfinishedOnly());
        assertEquals(ExecutionPolicy.APPEND_ONLY, asked.executionPolicy());
        assertEquals("src", asked.sourceId());
    }

    @Test
    void theRestBodyCarriesUnfinishedOnly_andALegacyBodyWithoutItStillReadsAsTheWholeLaunch() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

        assertTrue(mapper.readValue("{\"unfinishedOnly\":true}", FilteredRerunRequest.class).unfinishedOnly());
        FilteredRerunRequest legacy = mapper.readValue("{\"tables\":[\"a\"]}", FilteredRerunRequest.class);
        assertFalse(legacy.unfinishedOnly());
        assertEquals(List.of("a"), legacy.tables());
    }
}
