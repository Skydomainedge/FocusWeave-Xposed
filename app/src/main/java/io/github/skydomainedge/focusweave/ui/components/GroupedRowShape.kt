// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape

/** Product grouping policy, using the theme's public corner sizes rather than fixed radii. */
@Composable
fun groupedRowShape(index: Int, count: Int): Shape {
    val outer = MaterialTheme.shapes.large
    val inner = MaterialTheme.shapes.extraSmall
    // Start/end corners also preserve the group silhouette in RTL layouts.
    return RoundedCornerShape(
        topStart = if (index == 0) outer.topStart else inner.topStart,
        topEnd = if (index == 0) outer.topEnd else inner.topEnd,
        bottomEnd = if (index == count - 1) outer.bottomEnd else inner.bottomEnd,
        bottomStart = if (index == count - 1) outer.bottomStart else inner.bottomStart
    )
}
