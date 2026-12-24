// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.service;

import de.dappit.iron.model.AppSettings;

public record AppSettingsChangedEvent(AppSettings previous, AppSettings current) {}
