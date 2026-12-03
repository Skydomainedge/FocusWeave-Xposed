// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.screens

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.data.FocusRepository
import io.github.skydomainedge.focusweave.data.UiState
import io.github.skydomainedge.focusweave.ui.components.*
import io.github.skydomainedge.focusweave.ui.debug.DEBUG_TELEMETRY_UI_ENABLED
import io.github.skydomainedge.focusweave.ui.debug.DebugTelemetrySection
import java.text.NumberFormat

@Composable
private fun ResponsiveList(
    listState: LazyListState,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = if (maxWidth >= WeaveLayout.railThreshold) WeaveLayout.wideGutter else WeaveLayout.gutter
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = margin, vertical = WeaveLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(WeaveLayout.sectionGap),
            content = content
        )
    }
}

// Dimensions are product choices from UI_ARCHITECTURE.md, not additional Material tokens.
// The route owner constrains readable width and consumes scaffold / IME insets.
@Composable
fun OverviewScreen(
    state: UiState,
    repository: FocusRepository,
    listState: LazyListState,
    onOpenApps: () -> Unit
) {
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    var technicalExpanded by rememberSaveable { mutableStateOf(false) }
    val activeCount = state.snapshot.rules.count { it.enabled }
    val configuredCount = state.snapshot.rules.size
    ResponsiveList(listState) {
        item(key = "local-control") {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Image(painterResource(R.drawable.ic_focusweave), contentDescription = null, modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
                        Text(stringResource(R.string.ov_local_control), style = MaterialTheme.typography.titleMedium)
                    }
                    // One accessible switch row, one mutation. The visual switch has no second callback.
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .toggleable(
                                value = state.snapshot.enabled,
                                role = Role.Switch,
                                onValueChange = { if (interactionAllowed()) repository.updateGlobal(enabled = it) }
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(if (state.snapshot.enabled) R.string.ov_enabled else R.string.ov_disabled),
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(stringResource(R.string.ov_control_description), style = MaterialTheme.typography.bodyLarge)
                        }
                        Switch(checked = state.snapshot.enabled, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { })
                    }
                    Text(stringResource(R.string.ov_local_not_runtime), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item(key = "rules") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SectionTitle(stringResource(R.string.ov_rules_title))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pluralStringResource(R.plurals.ov_active_rules, activeCount, activeCount), style = MaterialTheme.typography.titleLarge)
                    Text(pluralStringResource(R.plurals.ov_configured_rules, configuredCount, configuredCount), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = { if (interactionAllowed()) onOpenApps() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.ov_manage_apps))
                }
            }
        }
        item(key = "state-notices") { StateNotices(state = state, onRefresh = repository::refresh) }
        item(key = "framework") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SectionTitle(stringResource(R.string.ov_framework_title))
                GroupSurface {
                    MetaRow(stringResource(R.string.ov_connection), stringResource(if (state.connected) R.string.ov_connected else R.string.ov_disconnected))
                    if (state.connected) MetaRow(stringResource(R.string.ov_framework_version), state.framework)
                    MetaRow(stringResource(R.string.ov_commit_status), submissionText(state))
                }
                Text(stringResource(R.string.ov_commit_boundary), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "technical") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DisclosureHeading(stringResource(R.string.ov_technical_title), technicalExpanded) { technicalExpanded = !technicalExpanded }
                WeaveDisclosure(visible = technicalExpanded) {
                    GroupSurface {
                        MetaRow(stringResource(R.string.ov_android), stringResource(R.string.ov_android_value, Build.VERSION.RELEASE, localeNumber(Build.VERSION.SDK_INT)))
                        MetaRow(stringResource(R.string.ov_target_sdk), localeNumber(LocalContext.current.applicationInfo.targetSdkVersion))
                        MetaRow(stringResource(R.string.ov_framework_api), state.api?.let { localeNumber(it) } ?: stringResource(R.string.ov_unavailable))
                        MetaRow(stringResource(R.string.ov_api_requirement), stringResource(if (state.connected && (state.api ?: 0) >= 102) R.string.ov_api_met else R.string.ov_api_unconfirmed))
                        MetaRow(stringResource(R.string.ov_route), stringResource(when {
                            Build.VERSION.SDK_INT > 37 -> R.string.ov_route_unsupported
                            Build.VERSION.SDK_INT == 37 -> R.string.ov_route_37
                            Build.VERSION.SDK_INT >= 35 -> R.string.ov_route_35
                            else -> R.string.ov_route_32
                        }))
                        // Preserve the exact service-reported scope string; never replace system with android.
                        MetaRow(stringResource(R.string.ov_scope), state.scope)
                        MetaRow(stringResource(R.string.ov_revision), localeNumber(state.snapshot.revision))
                        MetaRow(stringResource(R.string.ov_schema), localeNumber(1))
                        MetaRow(stringResource(R.string.ov_synced_revision), state.syncedRevision?.let { localeNumber(it) } ?: stringResource(R.string.ov_not_submitted))
                        MetaRow(stringResource(R.string.ov_scan), pluralStringResource(R.plurals.ov_scanned_apps, state.apps.size, state.apps.size))
                        MetaRow(stringResource(R.string.ov_user_scope), stringResource(R.string.ov_user_scope_body))
                        SettingSwitch(
                            title = stringResource(R.string.ov_experimental_title),
                            description = stringResource(R.string.ov_experimental_body),
                            checked = state.snapshot.experimental37,
                            onChange = { repository.updateGlobal(experimental = it) }
                        )
                    }
                    Text(stringResource(R.string.ov_scope_instruction), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item(key = "safety") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle(stringResource(R.string.ov_safety_title))
                Text(stringResource(R.string.ov_safety_body), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (DEBUG_TELEMETRY_UI_ENABLED) {
            item(key = "debug-telemetry") { DebugTelemetrySection(state = state) }
        }
    }
}

@Composable
fun GuideScreen(listState: LazyListState) {
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    ResponsiveList(listState) {
        item(key = "intro") { PageTitle(stringResource(R.string.gd_title), stringResource(R.string.gd_intro)) }
        item(key = "start") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SectionTitle(stringResource(R.string.gd_start_title))
                GuideParagraph(R.string.gd_step_one_title, R.string.gd_step_one_body)
                GuideParagraph(R.string.gd_step_two_title, R.string.gd_step_two_body)
                GuideParagraph(R.string.gd_step_three_title, R.string.gd_step_three_body)
            }
        }
        item(key = "incoming") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SectionTitle(stringResource(R.string.gd_incoming_title), stringResource(R.string.gd_incoming_intro))
                GuideParagraph(R.string.gd_gain_title, R.string.gd_gain_body)
                GuideParagraph(R.string.gd_transient_title, R.string.gd_transient_body)
                GuideParagraph(R.string.gd_duck_title, R.string.gd_duck_body)
                GuideParagraph(R.string.gd_sources_title, R.string.gd_sources_body)
            }
        }
        item(key = "outgoing") { GuideParagraph(R.string.gd_polite_title, R.string.gd_polite_body) }
        item(key = "safety") { GuideParagraph(R.string.gd_safety_title, R.string.gd_safety_body) }
        item(key = "details") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DisclosureHeading(stringResource(R.string.gd_details_title), detailsExpanded) { detailsExpanded = !detailsExpanded }
                WeaveDisclosure(visible = detailsExpanded) {
                    GuideParagraph(R.string.gd_save_title, R.string.gd_save_body)
                    GuideParagraph(R.string.gd_limits_title, R.string.gd_limits_body)
                    GuideParagraph(R.string.gd_identity_title, R.string.gd_identity_body)
                    GuideParagraph(R.string.gd_compatibility_title, R.string.gd_compatibility_body)
                    GuideParagraph(R.string.gd_dsp_title, R.string.gd_dsp_body)
                }
            }
        }
    }
}

@Composable
private fun GuideParagraph(title: Int, body: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DisclosureHeading(title: String, expanded: Boolean, onClick: () -> Unit) {
    val stateLabel = stringResource(if (expanded) R.string.ov_expanded else R.string.ov_collapsed)
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { stateDescription = stateLabel }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (expanded) R.string.ov_collapse else R.string.ov_expand))
        }
    }
}

@Composable
private fun localeNumber(value: Number): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(value, locale) { NumberFormat.getIntegerInstance(locale).format(value) }
}

// Repository owns localized status text. Never parse translated prose as a state key.
@Composable
private fun submissionText(state: UiState): String = state.sync
