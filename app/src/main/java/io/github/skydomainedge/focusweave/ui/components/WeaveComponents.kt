// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.data.BlockReason
import io.github.skydomainedge.focusweave.data.InstalledApp
import io.github.skydomainedge.focusweave.data.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Product layout choices, not exported Material token values. */
object WeaveLayout {
    val gutter = 20.dp
    val wideGutter = 32.dp
    val sectionGap = 24.dp
    val itemGap = 12.dp
    val inset = 16.dp
    val rowMinimum = 64.dp
    val readingWidth = 840.dp
    val railThreshold = 840.dp
}

@Composable
fun PageTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionTitle(title: String, supporting: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun GroupSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(content = content)
    }
}

@Composable
fun SettingSwitch(title: String, description: String, checked: Boolean,
                  enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = WeaveLayout.rowMinimum)
        .toggleable(value = checked, enabled = enabled, role = Role.Switch,
            onValueChange = { if (interactionAllowed()) onChange(it) })
        .padding(WeaveLayout.inset), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
fun ChoiceRow(title: String, description: String, selected: Boolean,
              enabled: Boolean = true, onClick: () -> Unit) {
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = WeaveLayout.rowMinimum)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton,
            onClick = { if (interactionAllowed()) onClick() })
        .padding(WeaveLayout.inset), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null, enabled = enabled,
            modifier = Modifier.clearAndSetSemantics { })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Notice(title: String, body: String, isError: Boolean = false, onRetry: (() -> Unit)? = null) {
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer) {
        Column(Modifier.padding(WeaveLayout.inset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { if (isError) liveRegion = LiveRegionMode.Polite })
            Text(body, style = MaterialTheme.typography.bodyMedium)
            if (onRetry != null) TextButton(onClick = { if (interactionAllowed()) onRetry() }) { Text(stringResource(R.string.fw_retry)) }
        }
    }
}

@Composable
fun AppAvatar(app: InstalledApp, size: Dp = 48.dp) {
    val context = LocalContext.current
    val key = AppIconCache.key(app.packageName, app.uid)
    val epoch by remember(app.packageName) { AppIconCache.epochFor(app.packageName) }
        .collectAsState(initial = AppIconCache.currentEpoch(app.packageName))
    var bitmap by remember(key, epoch) { mutableStateOf(AppIconCache.get(key)) }
    LaunchedEffect(key, epoch) {
        if (bitmap == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.packageManager.getApplicationIcon(app.packageName)
                        .toBitmap(96, 96)
                        .asImageBitmap()
                }.getOrNull()
            }
            if (loaded != null && AppIconCache.putIfCurrent(app.packageName, key, epoch, loaded)) {
                bitmap = loaded
            }
        }
    }
    val rendered = bitmap
    if (rendered != null) Image(rendered, contentDescription = null, modifier = Modifier.size(size).clip(MaterialTheme.shapes.medium))
    else Surface(modifier = Modifier.size(size), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Text(app.label.take(1), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun appBlockReason(app: InstalledApp): String? = when (app.blockedReason) {
    BlockReason.NON_ORDINARY_UID -> stringResource(R.string.fw_block_system_uid)
    BlockReason.SHARED_UID -> stringResource(R.string.fw_block_shared_uid)
    BlockReason.APP_DISABLED -> stringResource(R.string.fw_block_disabled)
    null -> null
}

@Composable
fun MetaRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = WeaveLayout.inset, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, label: String) {
    val interactionAllowed = LocalWeaveInteractionAllowed.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val reduce = LocalWeaveReduceMotion.current
    val spec = if (reduce) snap<androidx.compose.ui.graphics.Color>()
        else MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()
    val outline by animateColorAsState(if (focused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant, spec, label = "search focus border")
    val fill by animateColorAsState(if (focused) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surfaceContainerHigh, spec, label = "search focus surface")
    // Product search capsule: CircleShape is a semantic full corner, not a made-up fixed radius.
    Surface(modifier = Modifier.fillMaxWidth(), shape = CircleShape, color = fill,
        border = BorderStroke(if (focused) 2.dp else 1.dp, outline)) {
        TextField(value = value, onValueChange = { if (interactionAllowed()) onChange(it) }, interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().heightIn(min = WeaveLayout.rowMinimum),
            label = { Text(label) }, singleLine = true,
            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_search), contentDescription = null) },
            trailingIcon = if (value.isNotEmpty()) {
                { IconButton(onClick = { if (interactionAllowed()) onChange("") }) {
                    Icon(painterResource(R.drawable.ic_ui_close), contentDescription = stringResource(R.string.fw_clear_search))
                } }
            } else null,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = fill, unfocusedContainerColor = fill,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus() }))
    }
}

@Composable
fun StateNotices(state: UiState, onRefresh: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(WeaveLayout.itemGap)) {
        state.localError?.let {
            Notice(stringResource(R.string.fw_save_error), it, isError = true, onRetry = onRefresh)
        }
        state.scanError?.let {
            Notice(stringResource(R.string.fw_scan_error), it, isError = true, onRetry = onRefresh)
        }
        if (state.notices.isNotEmpty()) {
            Notice(stringResource(R.string.fw_identity_notices), state.notices.joinToString("\n"))
        }
    }
}
