// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.util.Arrays;
import java.util.stream.Collectors;

public enum JobStatus {
    QUEUED,
    RUNNING,
    AWAITING_APPROVAL,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    /**
     * Every status a job can still leave, as a SQL {@code IN} list literal: {@code ('QUEUED','RUNNING','AWAITING_APPROVAL')}.
     * A statement that moves a job carries it, so the first write that ends a job wins and none opens it again.
     * Built from {@link #isTerminal()} and the constants' names only, so it can never carry caller-supplied text.
     */
    public static final String NOT_ENDED_SQL = Arrays.stream(values()).filter(status -> !status.isTerminal())
            .map(Enum::name).collect(Collectors.joining("','", "('", "')"));

    /**
     * Whether a job in this state has reached its conclusion: it never runs again (a retry is a NEW job), so an event
     * about it that arrives later is a replay or a straggler, not progress.
     */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
