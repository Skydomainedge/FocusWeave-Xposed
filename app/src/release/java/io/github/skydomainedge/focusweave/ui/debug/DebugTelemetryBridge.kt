// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.debug

import androidx.compose.runtime.Composable
import io.github.skydomainedge.focusweave.data.UiState

/**
 * Release compile-time no-op bridge.
 *
 * DEBUG_TELEMETRY_UI_ENABLED is a compile-time constant false so Kotlin/R8 eliminate all guarded
 * debug UI and client diagnostic calls with zero Release DEX residue.
 */
internal const val DEBUG_TELEMETRY_UI_ENABLED = false

internal object DebugClientLog {
    fun record(event: String, detail: String = "") {}
}

@Composable
internal fun DebugTelemetrySection(state: UiState) {
    // Release build: intentionally empty.
}
