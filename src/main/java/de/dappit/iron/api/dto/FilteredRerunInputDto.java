// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.api.dto;

import de.dappit.iron.api.FilteredRerunRequest;
import de.dappit.iron.api.RequestRefusedException;
import java.util.List;

public record FilteredRerunInputDto(
        List<String> tables,
        String sourceId,
        String targetId,
        String database,
        String executionPolicy,
        Boolean unfinishedOnly) {

    /** The one mapping every GraphQL fetcher uses: an absent {@code unfinishedOnly} is the whole launch again. */
    public FilteredRerunRequest toRequest() {
        return new FilteredRerunRequest(tables, sourceId, targetId, database,
                RequestRefusedException.requirePolicy(executionPolicy), Boolean.TRUE.equals(unfinishedOnly));
    }
}
