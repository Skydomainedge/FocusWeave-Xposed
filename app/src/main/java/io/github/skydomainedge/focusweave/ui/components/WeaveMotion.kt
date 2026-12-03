// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.components

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.clearAndSetSemantics

/** Only the zero/disabled case is overridden. Platform MotionDurationScale handles nonzero scales. */
val LocalWeaveReduceMotion = staticCompositionLocalOf { false }

/** Re-evaluated at event time, including before the next recomposition after navigation. */
val LocalWeaveInteractionAllowed = staticCompositionLocalOf<() -> Boolean> { { true } }

@Composable
fun WeaveMotion(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    fun disabled(): Boolean = try {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
            !ValueAnimator.areAnimatorsEnabled()
    } catch (_: RuntimeException) {
        // SecurityException is included: unavailable settings must not prevent rendering.
        true
    }
    var reduce by remember(resolver) { mutableStateOf(disabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduce = disabled() }
        }
        val registered = try {
            resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
            true
        } catch (_: RuntimeException) {
            false
        }
        // Read again after registration to close the initial read/register race.
        // If observation is unavailable, keep the conservative no-motion fallback.
        reduce = if (registered) disabled() else true
        onDispose {
            if (registered) try {
                resolver.unregisterContentObserver(observer)
            } catch (_: RuntimeException) {
                // A provider/resolver failure during teardown cannot crash the host UI.
            }
        }
    }
    CompositionLocalProvider(LocalWeaveReduceMotion provides reduce, content = content)
}

/** State belongs to the caller, not this disposable visual disclosure. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeaveDisclosure(visible: Boolean, content: @Composable () -> Unit) {
    val parentInteraction = LocalWeaveInteractionAllowed.current
    val allowed = { parentInteraction() && visible }
    val contentBlock: @Composable () -> Unit = {
        CompositionLocalProvider(LocalWeaveInteractionAllowed provides allowed) {
            Column(modifier = (if (visible) Modifier else Modifier.clearAndSetSemantics {})
                .onPreviewKeyEvent { !allowed() },
                verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
        }
    }
    if (LocalWeaveReduceMotion.current) {
        if (visible) contentBlock()
    } else {
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(visible = visible,
            enter = expandVertically(animationSpec = motion.defaultSpatialSpec()) +
                fadeIn(animationSpec = motion.defaultEffectsSpec()),
            exit = shrinkVertically(animationSpec = motion.defaultSpatialSpec()) +
                fadeOut(animationSpec = motion.fastEffectsSpec())) {
            contentBlock()
        }
    }
}
