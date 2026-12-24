// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * ONE named, shared SQL template: many saved {@link CustomQueryConfig}s may reference the same
 * template via {@link CustomQueryConfig#templateName()} instead of each embedding its own
 * {@code sqlTemplate} copy — so changing the query logic in ONE place updates every referencing
 * saved query, instead of copy-pasted SQL silently drifting apart. Stored in
 * {@link AppSettings#customQueryTemplates()}; the body uses the same {@code [token]} placeholder
 * renderer as inline templates.
 *
 * @param name unique name of the template (the settings-list key; configs reference it case-insensitively)
 * @param sql  the SQL template body ({@code [token]} placeholders)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CustomQueryTemplate(String name, String sql) {}
