// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.debug

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.skydomainedge.focusweave.BuildConfig
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.data.UiState
import io.github.skydomainedge.focusweave.ui.components.GroupSurface
import io.github.skydomainedge.focusweave.ui.components.LocalWeaveInteractionAllowed
import io.github.skydomainedge.focusweave.ui.components.MetaRow
import io.github.skydomainedge.focusweave.ui.components.WeaveDisclosure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Debug-only read-only P0 telemetry summary and copy panel (compile-time isolated in src/debug). */
internal const val DEBUG_TELEMETRY_UI_ENABLED = true

internal object DebugClientLog {
    internal const val MAX_EVENTS = 48
    internal const val ADB_COLLECT_COMMAND = "python3 tools/collect_p0_log.py --scenario P0-01"
    internal const val ADB_LOGCAT_COMMAND = "adb logcat -v monotonic -s FocusWeaveP0:D FocusWeave:I FocusWeave:W"

    data class ClientEvent(val seq: Long, val event: String, val detail: String)

    private val lock = Any()
    private val buffer = ArrayDeque<ClientEvent>(MAX_EVENTS)
    private var nextSeq = 0L
    private val mutableEvents = MutableStateFlow<List<ClientEvent>>(emptyList())
    val events: StateFlow<List<ClientEvent>> = mutableEvents.asStateFlow()

    fun record(event: String, detail: String = "") {
        val snapshot = synchronized(lock) {
            nextSeq += 1L
            if (buffer.size >= MAX_EVENTS) buffer.removeFirst()
            buffer.addLast(ClientEvent(nextSeq, event.take(48), detail.take(160)))
            buffer.toList()
        }
        mutableEvents.value = snapshot
    }

    internal fun clearForTest() {
        synchronized(lock) {
            buffer.clear()
            nextSeq = 0L
        }
        mutableEvents.value = emptyList()
    }

    internal fun formatDiagnosticJson(
        state: UiState,
        sdkInt: Int,
        release: String,
        abis: List<String>,
        versionName: String,
        versionCode: Int,
        recentEvents: List<ClientEvent>
    ): String {
        val route = when {
            sdkInt > 37 -> "API_GT_37_UNSUPPORTED"
            sdkInt == 37 -> "API37_EXPERIMENTAL_UNVERIFIED"
            sdkInt >= 35 -> "API35_36_RETAINS_TOP_FGS_ELIGIBILITY"
            sdkInt >= 32 -> "API32_34_STABLE_LOSS"
            else -> "API_LT_32_UNSUPPORTED"
        }
        val rulesArray = JSONArray()
        state.snapshot.rules.sortedBy { it.packageName }.forEach { r ->
            rulesArray.put(
                JSONObject()
                    .put("pkg", r.packageName)
                    .put("uid", r.uid)
                    .put("enabled", r.enabled)
                    .put("ignoreGain", r.ignoreGain)
                    .put("ignoreTransient", r.ignoreTransient)
                    .put("duck", r.duck.name)
                    .put("polite", r.polite)
                    .put("sourceCount", r.sources.size)
            )
        }
        val eventsArray = JSONArray()
        recentEvents.forEach { e ->
            eventsArray.put(
                JSONObject()
                    .put("seq", e.seq)
                    .put("event", e.event)
                    .put("detail", e.detail)
            )
        }
        return JSONObject()
            .put("schema", "p0-client-snapshot/v1")
            .put("buildType", "debug")
            .put("logcatTag", "FocusWeaveP0")
            .put("eventPrefix", "FW_P0_V1")
            .put(
                "device",
                JSONObject()
                    .put("release", release)
                    .put("sdk", sdkInt)
                    .put("abis", JSONArray(abis))
                    .put("appVersion", versionName)
                    .put("versionCode", versionCode)
                    .put("route", route)
            )
            .put(
                "framework",
                JSONObject()
                    .put("connected", state.connected)
                    .put("api", state.api ?: JSONObject.NULL)
            )
            .put(
                "snapshot",
                JSONObject()
                    .put("revision", state.snapshot.revision)
                    .put("syncedRevision", state.syncedRevision ?: JSONObject.NULL)
                    .put("enabled", state.snapshot.enabled)
                    .put("experimental37", state.snapshot.experimental37)
                    .put("activeRules", state.snapshot.rules.count { it.enabled })
                    .put("configuredRules", state.snapshot.rules.size)
                    .put("scannedApps", state.apps.size)
                    .put("hasLocalError", state.localError != null)
                    .put("hasScanError", state.scanError != null)
                    .put("rules", rulesArray)
            )
            .put("clientEvents", eventsArray)
            .toString(2)
    }
}

@Composable
internal fun DebugTelemetrySection(state: UiState) {
    val context = LocalContext.current
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    val clientEvents by DebugClientLog.events.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var lastCopiedLabel by remember { mutableStateOf<String?>(null) }

    val diagnosticJson = remember(state, clientEvents) {
        DebugClientLog.formatDiagnosticJson(
            state = state,
            sdkInt = Build.VERSION.SDK_INT,
            release = Build.VERSION.RELEASE ?: "",
            abis = Build.SUPPORTED_ABIS.toList(),
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            recentEvents = clientEvents
        )
    }

    fun copyToClipboard(label: String, text: String) {
        if (!interactionAllowed()) return
        val manager = context.getSystemService(ClipboardManager::class.java)
        manager?.setPrimaryClip(ClipData.newPlainText(label, text))
        lastCopiedLabel = label
    }

    val stateLabel = stringResource(if (expanded) R.string.ov_expanded else R.string.ov_collapsed)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(
            onClick = { if (interactionAllowed()) expanded = !expanded },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { stateDescription = stateLabel }
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(stringResource(R.string.dbg_p0_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (expanded) R.string.ov_collapse else R.string.ov_expand))
            }
        }
        WeaveDisclosure(visible = expanded) {
            Text(
                stringResource(R.string.dbg_p0_boundary_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            GroupSurface {
                MetaRow(stringResource(R.string.dbg_p0_channel_label), stringResource(R.string.dbg_p0_channel_value))
                MetaRow(
                    stringResource(R.string.dbg_p0_client_events_label),
                    stringResource(R.string.dbg_p0_client_events_value, clientEvents.size, DebugClientLog.MAX_EVENTS)
                )
            }
            val copyCollectLabel = stringResource(R.string.dbg_p0_copy_collect_cmd)
            val copyLogcatLabel = stringResource(R.string.dbg_p0_copy_logcat_cmd)
            val copySummaryLabel = stringResource(R.string.dbg_p0_copy_summary)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { copyToClipboard(copyCollectLabel, DebugClientLog.ADB_COLLECT_COMMAND) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(copyCollectLabel)
                }
                OutlinedButton(
                    onClick = { copyToClipboard(copyLogcatLabel, DebugClientLog.ADB_LOGCAT_COMMAND) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(copyLogcatLabel)
                }
                Button(
                    onClick = { copyToClipboard(copySummaryLabel, diagnosticJson) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(copySummaryLabel)
                }
            }
            lastCopiedLabel?.let { copied ->
                Text(
                    stringResource(R.string.dbg_p0_copied_feedback, copied),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                SelectionContainer {
                    Text(
                        text = diagnosticJson,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        }
    }
}
