// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.screens

import android.text.BidiFormatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.data.*
import io.github.skydomainedge.focusweave.ui.components.*

private fun wrapped(value: String): String = BidiFormatter.getInstance().unicodeWrap(value)
private fun InstalledApp.matches(query: String): Boolean = label.contains(query, true) ||
    packageName.contains(query, true) || uid.toString().contains(query)
private fun UiState.ruleFor(app: InstalledApp): Rule = snapshot.rules.find {
    it.packageName == app.packageName && it.uid == app.uid
} ?: Rule(app.packageName, app.uid)

// Spacing values below are product choices from CONTRACT.md, not Material tokens.
@Composable
private fun ScreenList(listState: LazyListState, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val margin = if (maxWidth >= WeaveLayout.railThreshold) WeaveLayout.wideGutter else WeaveLayout.gutter
        LazyColumn(
            state = listState,
            modifier = Modifier.widthIn(max = WeaveLayout.readingWidth).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content
        )
    }
}

@Composable
private fun SectionGap() { Spacer(Modifier.height(24.dp)) }

@Composable
private fun Identity(app: InstalledApp, fullPackage: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppAvatar(app)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(wrapped(app.packageName), style = MaterialTheme.typography.bodySmall,
                maxLines = if (fullPackage) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.al_identity, wrapped(app.uid.toString()), app.targetSdk),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(if (app.enabled) R.string.al_app_enabled else R.string.al_app_disabled),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AppsScreen(
    state: UiState, repository: FocusRepository, listState: LazyListState,
    query: String, onQuery: (String) -> Unit, showSystem: Boolean, onShowSystem: (Boolean) -> Unit,
    onOpen: (String) -> Unit
) {
    val filtered = remember(state.apps, query, showSystem) {
        state.apps.filter { (showSystem || !it.system) && it.matches(query) }
    }
    val configured = filtered.filter { state.ruleFor(it).customized }
    val other = filtered.filterNot { state.ruleFor(it).customized }
    ScreenList(listState) {
        item("title") { PageTitle(stringResource(R.string.al_title), stringResource(R.string.al_scope)) }
        item("search") { SearchField(query, onQuery, stringResource(R.string.al_search)) }
        item("filters") { SettingSwitch(stringResource(R.string.al_show_system),
            pluralStringResource(R.plurals.al_visible, filtered.size, filtered.size), showSystem, onChange = onShowSystem) }
        item("notices") { StateNotices(state, repository::refresh) }
        if (state.loading) item("loading") { Column { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.al_loading)) } }
        if (filtered.isEmpty() && !state.loading) item("empty") {
            Notice(stringResource(R.string.al_empty), stringResource(R.string.al_empty_help), onRetry = repository::refresh)
        }
        listOf(configured to R.string.al_configured, other to R.string.al_available).forEach { (apps, title) ->
            if (apps.isNotEmpty()) {
                item("heading_$title") { Column { SectionGap(); SectionTitle(stringResource(title),
                    pluralStringResource(R.plurals.al_group_count, apps.size, apps.size)) } }
                itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                    val rule = state.ruleFor(app)
                    val action = stringResource(R.string.al_open_rule, app.label)
                    val shape = groupedRowShape(index, apps.size)
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.clip(shape).clickable(onClickLabel = action) { onOpen(app.packageName) }) {
                            Identity(app)
                            Text(appBlockReason(app) ?: stringResource(when {
                                rule.enabled && !state.snapshot.enabled -> R.string.al_rule_waiting
                                rule.enabled -> R.string.al_rule_on
                                rule.customized -> R.string.al_rule_saved
                                else -> R.string.al_rule_off
                            }), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RuleDetailScreen(
    state: UiState, app: InstalledApp, repository: FocusRepository,
    listState: LazyListState, onSources: () -> Unit
) {
    val rule = state.ruleFor(app)
    var details by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val blockReason = appBlockReason(app)
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    fun edit(transform: (Rule) -> Rule) {
        if (interactionAllowed()) repository.updateRule(app.packageName, transform)
    }
    ScreenList(listState) {
        item("identity") { GroupSurface { Identity(app, fullPackage = true) } }
        item("notices") { StateNotices(state, repository::refresh) }
        item("master") {
            Column {
                SectionGap()
                GroupSurface {
                    SettingSwitch(stringResource(R.string.rd_enable), blockReason ?: stringResource(R.string.rd_enable_help),
                        rule.enabled, enabled = blockReason == null, onChange = { value -> edit { it.copy(enabled = value) } })
                }
                if (!state.snapshot.enabled) Text(stringResource(R.string.rd_master_off), Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item("incoming_heading") { Column { SectionGap(); SectionTitle(stringResource(R.string.rd_incoming), stringResource(R.string.rd_incoming_help)) } }
        item("incoming") { GroupSurface {
            SettingSwitch(stringResource(R.string.rd_gain), stringResource(R.string.rd_gain_help), rule.ignoreGain,
                enabled = app.ordinaryUid, onChange = { value -> edit { it.copy(ignoreGain = value) } })
            HorizontalDivider()
            SettingSwitch(stringResource(R.string.rd_transient), stringResource(R.string.rd_transient_help), rule.ignoreTransient,
                enabled = app.ordinaryUid, onChange = { value -> edit { it.copy(ignoreTransient = value) } })
        } }
        item("duck") { GroupSurface {
            Column(Modifier.selectableGroup()) {
                Text(stringResource(R.string.rd_duck), Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall)
                ChoiceRow(stringResource(R.string.rd_duck_system), stringResource(R.string.rd_duck_system_help), rule.duck == Duck.SYSTEM,
                    enabled = app.ordinaryUid, onClick = { edit { it.copy(duck = Duck.SYSTEM) } })
                ChoiceRow(stringResource(R.string.rd_duck_ignore), stringResource(R.string.rd_duck_ignore_help), rule.duck == Duck.IGNORE,
                    enabled = app.ordinaryUid, onClick = { edit { it.copy(duck = Duck.IGNORE) } })
                ChoiceRow(stringResource(R.string.rd_duck_callback), stringResource(R.string.rd_duck_callback_help), rule.duck == Duck.APP_CALLBACK,
                    enabled = app.ordinaryUid, onClick = { edit { it.copy(duck = Duck.APP_CALLBACK) } })
            }
        } }
        item("sources") { GroupSurface {
            Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = app.ordinaryUid,
                onClickLabel = stringResource(R.string.rd_sources_action), onClick = onSources).padding(16.dp)) {
                Text(stringResource(R.string.rd_sources), style = MaterialTheme.typography.titleSmall)
                Text(if (rule.sources.isEmpty()) stringResource(R.string.sp_all) else
                    pluralStringResource(R.plurals.sp_selected, rule.sources.size, rule.sources.size), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.rd_sources_help), style = MaterialTheme.typography.bodySmall)
            }
        } }
        item("outgoing_heading") { Column { SectionGap(); SectionTitle(stringResource(R.string.rd_outgoing), stringResource(R.string.rd_outgoing_help)) } }
        item("outgoing") { GroupSurface {
            SettingSwitch(stringResource(R.string.rd_polite), stringResource(R.string.rd_polite_help), rule.polite,
                enabled = app.ordinaryUid, onChange = { value -> edit { it.copy(polite = value) } })
        } }
        item("safety") { Column {
            SectionGap()
            TextButton(onClick = { details = !details }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (details) R.string.rd_hide_details else R.string.rd_show_details))
            }
            WeaveDisclosure(visible = details) {
                Notice(stringResource(R.string.rd_safety), stringResource(R.string.rd_safety_help))
                MetaRow(stringResource(R.string.rd_type), stringResource(if (app.system) R.string.rd_system else R.string.rd_user))
                if (app.sharedUid) MetaRow(stringResource(R.string.rd_shared), app.uidPackages.joinToString("\n") { wrapped(it) })
            }
        } }
    }
}

@Composable
fun SourcesScreen(
    state: UiState, app: InstalledApp, repository: FocusRepository, listState: LazyListState,
    query: String, onQuery: (String) -> Unit, showSystem: Boolean, onShowSystem: (Boolean) -> Unit
) {
    val rule = state.ruleFor(app)
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    var confirmClear by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val visible = remember(state.apps, query, showSystem) {
        state.apps.filter { it.ordinaryUid && (showSystem || !it.system) && it.matches(query) }
    }
    // Existing saved entries remain removable even if absent from the current scan/filter.
    val unavailable = rule.sources.filter { pkg -> state.apps.none { it.packageName == pkg && it.ordinaryUid } }
    ScreenList(listState) {
        item("title") { PageTitle(stringResource(R.string.sp_title), app.label) }
        item("scope") { Notice(stringResource(R.string.sp_scope), stringResource(R.string.sp_scope_help)) }
        item("selection") { Column(Modifier.padding(vertical = 16.dp)) {
            Text(pluralStringResource(R.plurals.sp_selected, rule.sources.size, rule.sources.size), style = MaterialTheme.typography.titleMedium)
            if (rule.sources.isEmpty()) Text(stringResource(R.string.sp_all), style = MaterialTheme.typography.bodyMedium)
            else {
                Text(rule.sources.joinToString("\n") { wrapped(it) }, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { if (interactionAllowed()) confirmClear = true }, enabled = app.ordinaryUid,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sp_clear)) }
            }
            if (!app.ordinaryUid) Text(stringResource(R.string.sp_target_blocked), color = MaterialTheme.colorScheme.error)
        } }
        item("search") { SearchField(query, onQuery, stringResource(R.string.sp_search)) }
        item("filters") { SettingSwitch(stringResource(R.string.al_show_system), stringResource(R.string.sp_filter_help), showSystem, onChange = onShowSystem) }
        item("notices") { StateNotices(state, repository::refresh) }
        if (state.loading) item("loading") { Column { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.al_loading)) } }
        if (visible.isEmpty() && !state.loading) item("empty") {
            Notice(stringResource(R.string.sp_empty), stringResource(R.string.sp_empty_help), onRetry = repository::refresh)
        }
        item("heading") { Column { SectionGap(); SectionTitle(stringResource(R.string.sp_candidates)) } }
        itemsIndexed(visible, key = { _, source -> "source_${source.packageName}" }) { index, source ->
            val checked = source.packageName in rule.sources
            val sameUid = source.uid == app.uid
            val sharedUid = source.sharedUid
            val enabled = app.ordinaryUid && (checked || (!sameUid && !sharedUid && rule.sources.size < 32))
            val reason = when {
                sameUid -> stringResource(R.string.sp_same_uid)
                sharedUid -> stringResource(R.string.sp_shared_uid)
                !checked && rule.sources.size >= 32 -> stringResource(R.string.sp_limit)
                else -> null
            }
            SourceChoice(source.label, source.packageName, source.uid, checked, enabled, reason,
                shape = groupedRowShape(index, visible.size), app = source) { value ->
                if (!interactionAllowed()) return@SourceChoice
                if (!value && rule.sources.size == 1) confirmClear = true
                else repository.updateRule(app.packageName) { current ->
                    val next = io.github.skydomainedge.focusweave.ui.SourceSelection.update(
                        current.sources, source.packageName, value, sameUid, sharedUid)
                    // Queued rapid removals must not silently broaden to an empty whitelist.
                    // Only the explicitly confirmed dialog below may save an empty list.
                    current.copy(sources = next)
                }
            }
        }
        if (unavailable.isNotEmpty()) {
            item("unavailable_heading") { Column { SectionGap(); SectionTitle(stringResource(R.string.sp_unavailable)) } }
            itemsIndexed(unavailable, key = { _, pkg -> "saved_$pkg" }) { index, pkg ->
                SourceChoice(wrapped(pkg), pkg, null, true, app.ordinaryUid, stringResource(R.string.sp_unavailable_help),
                    shape = groupedRowShape(index, unavailable.size)) {
                    if (!interactionAllowed()) return@SourceChoice
                    if (rule.sources.size == 1) confirmClear = true
                    else repository.updateRule(app.packageName) { current ->
                        current.copy(sources = (current.sources - pkg).ifEmpty { current.sources })
                    }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.sp_clear_title)) },
        text = { Text(stringResource(R.string.sp_clear_help)) },
        confirmButton = { TextButton(onClick = {
            if (interactionAllowed()) {
                confirmClear = false
                repository.updateRule(app.packageName) { it.copy(sources = emptyList()) }
            }
        }, enabled = app.ordinaryUid) { Text(stringResource(R.string.sp_clear_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.sp_cancel)) } }
    )
}

@Composable
private fun SourceChoice(
    title: String, pkg: String, uid: Int?, checked: Boolean, enabled: Boolean,
    reason: String?, shape: Shape, app: InstalledApp? = null, onChange: (Boolean) -> Unit
) {
    // Selection changes are immediate, including when reduced motion is requested.
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    val containerColor = if (checked) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainer
    val contentColor = when {
        checked -> MaterialTheme.colorScheme.onSecondaryContainer
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = containerColor, contentColor = contentColor, shape = shape,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { if (interactionAllowed()) onChange(it) })
            .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app != null) { AppAvatar(app); Spacer(Modifier.width(16.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(wrapped(pkg), style = MaterialTheme.typography.bodySmall)
                if (uid != null) Text(stringResource(R.string.sp_uid, wrapped(uid.toString())), style = MaterialTheme.typography.bodySmall)
                if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall,
                    color = if (checked) contentColor else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(16.dp))
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}
