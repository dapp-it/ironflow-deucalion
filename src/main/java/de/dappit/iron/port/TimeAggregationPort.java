// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.port;

import de.dappit.iron.api.SchemaTimeAggregationPreview;
import de.dappit.iron.api.SchemaTimeAggregationRequest;
import de.dappit.iron.api.SchemaTimeAggregationResult;
import de.dappit.iron.api.SchemaTimeAggregationSelectionRequest;
import de.dappit.iron.api.TimeAggregationRequest;
import reactor.core.publisher.Mono;

public interface TimeAggregationPort {
    // `scope` is the combined org/tenant Vault scope (see OrgContextPort#vaultScope); null = single-org
    // default. It is captured at the GraphQL entrypoint and threaded in because aggregation runs the
    // Vault read on a worker executor (CompletableFuture) where the reactive org-context is gone.
    Mono<String> enqueue(String scope, TimeAggregationRequest request);
    Mono<SchemaTimeAggregationResult> enqueueSchema(String scope, SchemaTimeAggregationRequest request);
    Mono<SchemaTimeAggregationPreview> previewSchema(String scope, SchemaTimeAggregationRequest request);
    Mono<SchemaTimeAggregationResult> enqueueSchemaSelection(String scope, SchemaTimeAggregationSelectionRequest request);
}
