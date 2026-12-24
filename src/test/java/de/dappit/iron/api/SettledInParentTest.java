// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.dappit.iron.api.SettledInParent.Copy;
import de.dappit.iron.api.SettledInParent.Row;
import de.dappit.iron.model.ExecutionPolicy;
import de.dappit.iron.model.JobKind;
import de.dappit.iron.model.JobStatus;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which tables a rerun leaves out, and every reason not to answer: none of them reads as "nothing succeeded". */
class SettledInParentTest {

    private static final Copy COPY = new Copy(null, "src", "tgt", null, "sales", ExecutionPolicy.APPEND_ONLY);

    private static Row row(String job, String skips, JobStatus status, Copy copy, int counted, String table, boolean succeeded) {
        return new Row(job, skips, JobKind.INGESTION, status, copy, counted, table, succeeded);
    }

    private static String refusal(Copy copy, Row... rows) {
        return assertThrows(RequestRefusedException.class, () -> SettledInParent.tables("p", copy, List.of(rows))).getMessage();
    }

    @Test
    void whatSucceededInTheParentAndWhatWaitsForAnApprovalThereIsLeftOut_theRestKeepsItsOrder() {
        Set<String> settled = SettledInParent.tables("p", COPY, List.of(
                row("p", null, JobStatus.CANCELLED, COPY, 1, "orders", true),
                row("p", null, JobStatus.CANCELLED, COPY, 1, "waits", false)));

        assertEquals(Set.of("orders", "waits"), settled);
        assertEquals(List.of("zoo", "items"), SettledInParent.rest(List.of("zoo", "orders", "items", "waits"), settled));
    }

    @Test
    void aParentThatSettledNothingLeavesNothingOut_becauseItWasFoundAndSaysSo() {
        assertEquals(Set.of(), SettledInParent.tables("p", COPY, List.of(row("p", null, JobStatus.FAILED, COPY, 0, null, false))));
    }

    @Test
    void whatTheParentItselfLeftOutCounts_itNeverRanThoseTables() {
        assertEquals(Set.of("a", "b"), SettledInParent.tables("p", COPY, List.of(
                row("p", "g", JobStatus.FAILED, COPY, 1, "b", true),
                row("g", null, JobStatus.CANCELLED, COPY, 1, "a", true))));
        assertTrue(refusal(COPY, row("p", "g", JobStatus.FAILED, COPY, 1, "b", true)).contains("Job g was not found"));
    }

    @Test
    void aParentThatIsNotFoundOrHasNotEndedIsRefusedByName() {
        assertTrue(refusal(COPY).contains("Job p was not found"));
        assertTrue(refusal(COPY, row("p", null, JobStatus.RUNNING, COPY, 0, null, false)).contains("Job p is RUNNING"));
        assertTrue(refusal(COPY, row("p", null, JobStatus.QUEUED, COPY, 0, null, false)).contains("Job p is QUEUED"));
    }

    @Test
    void aParentThatCopiedSomethingElseIsRefused_whicheverPartDiffers() {
        Row parent = row("p", null, JobStatus.FAILED, COPY, 0, null, false);
        ExecutionPolicy policy = ExecutionPolicy.APPEND_ONLY;
        for (Copy other : List.of(new Copy("org-b", "src", "tgt", null, "sales", policy),
                new Copy(null, "src2", "tgt", null, "sales", policy), new Copy(null, "src", "tgt2", null, "sales", policy),
                new Copy(null, "src", "tgt", "db2", "sales", policy), new Copy(null, "src", "tgt", null, "hr", policy),
                new Copy(null, "src", "tgt", null, "sales", ExecutionPolicy.DROP_AND_RECREATE))) {
            assertTrue(refusal(other, parent).contains("Job p is not the same copy"), other.toString());
        }
        assertEquals(Set.of(), SettledInParent.tables("p", new Copy("", "src", "tgt", "", "sales", policy), List.of(parent)),
                "one edition stores an absent database as an empty text, the other as none");
    }

    @Test
    void aParentWhoseRecordsDoNotCoverItsSuccessesIsRefused_andOneThatIsNoIngestionToo() {
        assertTrue(refusal(COPY, row("p", null, JobStatus.FAILED, COPY, 2, "a", true)).contains("records of only 1"));
        assertTrue(refusal(COPY, row("p", null, JobStatus.FAILED, COPY, 1, "a", false)).contains("records of only 0"),
                "a table that waits for an approval is no success");
        assertTrue(refusal(COPY, new Row("p", null, JobKind.CUSTOM_QUERY, JobStatus.FAILED, COPY, 0, null, false))
                .contains("is not an ingestion"));
    }
}
