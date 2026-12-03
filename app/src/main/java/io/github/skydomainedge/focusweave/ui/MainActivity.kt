// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Skydomainedge

package io.github.skydomainedge.focusweave.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import io.github.skydomainedge.focusweave.R
import io.github.skydomainedge.focusweave.data.FocusRepository
import io.github.skydomainedge.focusweave.ui.components.*
import io.github.skydomainedge.focusweave.ui.screens.*

class MainActivity : ComponentActivity() {
    private val repository by lazy { FocusRepository.get(applicationContext) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialExpressiveTheme(colorScheme = colors) { WeaveMotion { FocusWeave(repository) } }
        }
    }
    override fun onResume() { super.onResume(); repository.refresh() }
}

/** Immutable navigation identity: outgoing content must never consult the new selected package. */
private data class RootRoute(val page: Int, val selected: String?, val sources: Boolean) {
    val depth: Int get() = if (selected == null) 0 else if (sources) 2 else 1
    val key: String get() = "$page:$depth:${selected.orEmpty()}"
}

internal const val MAX_APP_MEMORIES = 48

internal fun <K, V> createBoundedLruMap(maxEntries: Int = MAX_APP_MEMORIES): MutableMap<K, V> {
    require(maxEntries > 0) { "maxEntries must be positive" }
    return object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }
}

internal fun <K, V> capLruEntries(entries: Map<K, V>, maxEntries: Int = MAX_APP_MEMORIES): List<Map.Entry<K, V>> =
    entries.entries.toList().takeLast(maxEntries)

/** Root-owned per-application UI memory survives detail/source disposal and rapid route changes. */
private class AppUiMemory(
    query: String = "", system: Boolean = false,
    val detailScroll: LazyListState = LazyListState(),
    val sourceScroll: LazyListState = LazyListState()
) {
    var query by mutableStateOf(query)
    var system by mutableStateOf(system)
}
private val AppMemoriesSaver = listSaver<MutableMap<String, AppUiMemory>, Any>(
    save = { memories ->
        capLruEntries(memories, MAX_APP_MEMORIES).flatMap { (pkg, ui) ->
            listOf(
                pkg, ui.query, ui.system,
                ui.detailScroll.firstVisibleItemIndex, ui.detailScroll.firstVisibleItemScrollOffset,
                ui.sourceScroll.firstVisibleItemIndex, ui.sourceScroll.firstVisibleItemScrollOffset
            )
        }
    },
    restore = { saved ->
        createBoundedLruMap<String, AppUiMemory>(MAX_APP_MEMORIES).apply {
            saved.chunked(7).forEach { entry ->
                if (entry.size == 7) {
                    put(
                        entry[0] as String,
                        AppUiMemory(
                            entry[1] as String,
                            entry[2] as Boolean,
                            LazyListState(entry[3] as Int, entry[4] as Int),
                            LazyListState(entry[5] as Int, entry[6] as Int)
                        )
                    )
                }
            }
        }
    }
)

/** Exit visuals are inert: no accessibility descendants and an Initial-pass pointer shield.
 * The shield is strictly bounded to this outgoing content, never the current page or scaffold. */
@Composable
private fun RouteInteraction(
    active: Boolean,
    modifier: Modifier = Modifier,
    canInteract: () -> Boolean = { active },
    content: @Composable () -> Unit
) {
    val allowed = { active && canInteract() }
    CompositionLocalProvider(LocalWeaveInteractionAllowed provides allowed) {
        Box((if (active) modifier else modifier.clearAndSetSemantics {})
            .onPreviewKeyEvent { !allowed() }
            .focusProperties { onEnter = { if (!allowed()) cancelFocusChange() } }
            .focusGroup()) {
            content()
            if (!active) Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            })
        }
    }
}

/** The original page/selected/sources owner and repository boundary remain here. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FocusWeave(repository: FocusRepository) {
    val state by repository.state.collectAsState()
    var page by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var sources by rememberSaveable { mutableStateOf(false) }
    var appQuery by rememberSaveable { mutableStateOf("") }
    var appSystem by rememberSaveable { mutableStateOf(false) }
    val appMemories = rememberSaveable(saver = AppMemoriesSaver) { createBoundedLruMap<String, AppUiMemory>(MAX_APP_MEMORIES) }
    val screenMemory = rememberSaveableStateHolder()
    val overviewScroll = rememberLazyListState()
    val appScroll = rememberLazyListState()
    val guideScroll = rememberLazyListState()
    val route = RootRoute(page, selected, sources)
    // Read the state objects again at event time: a second queued click cannot use an old route.
    fun isCurrent(target: RootRoute) = target == RootRoute(page, selected, sources)
    val reduce = LocalWeaveReduceMotion.current
    val motion = MaterialTheme.motionScheme
    val endSign = RouteMotion.endSign(LocalLayoutDirection.current == LayoutDirection.Rtl)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    fun dismissInput() { keyboard?.hide(); focus.clearFocus() }
    fun back() {
        if (imeVisible) dismissInput()
        else if (sources) sources = false
        else selected = null
    }
    BackHandler(enabled = selected != null || imeVisible) { back() }
    val labels = listOf(stringResource(R.string.fw_destination_overview),
        stringResource(R.string.fw_destination_apps), stringResource(R.string.fw_destination_guide))
    val icons = listOf(R.drawable.ic_nav_dashboard, R.drawable.ic_nav_apps, R.drawable.ic_nav_info)
    fun destination(index: Int) { dismissInput(); if (page != index) page = index }
    val alphaSpec = if (reduce) snap<Float>() else motion.defaultEffectsSpec<Float>()
    val fastAlphaSpec = if (reduce) snap<Float>() else motion.fastEffectsSpec<Float>()
    val spatialSpec: androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> =
        if (reduce) snap() else motion.defaultSpatialSpec()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WeaveLayout.railThreshold
        Scaffold(containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(title = {
                    Crossfade(targetState = route.depth, animationSpec = alphaSpec, label = "route title") { targetDepth ->
                        val title = when (targetDepth) {
                            2 -> stringResource(R.string.fw_sources_title)
                            1 -> stringResource(R.string.fw_rule_title)
                            else -> stringResource(R.string.fw_brand)
                        }
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }, navigationIcon = {
                    // Current-state visibility avoids a dead back-button slot after navigation completes.
                    if (route.depth > 0) Crossfade(targetState = route, animationSpec = alphaSpec, label = "route back") { targetRoute ->
                        IconButton(onClick = { if (isCurrent(targetRoute)) back() }, enabled = targetRoute == route) {
                            Icon(painterResource(R.drawable.ic_ui_back), contentDescription = stringResource(R.string.fw_back))
                        }
                    }
                }, actions = {
                    IconButton(onClick = { dismissInput(); repository.refresh() }, enabled = !state.loading) {
                        Icon(painterResource(R.drawable.ic_ui_refresh), contentDescription = stringResource(R.string.fw_refresh))
                    }
                }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface))
            }, bottomBar = {
                // Only one adaptive navigation component owns its system insets at any width.
                if (!wide) WeaveDisclosure(visible = route.depth == 0) {
                    RouteInteraction(active = !wide && route.depth == 0, canInteract = { isCurrent(route) && route.depth == 0 }) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            labels.forEachIndexed { index, label ->
                                NavigationBarItem(selected = page == index, onClick = { if (isCurrent(route) && route.depth == 0) destination(index) },
                                    icon = { Icon(painterResource(icons[index]), contentDescription = null) }, label = { Text(label) })
                            }
                        }
                    }
                }
            }) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (wide) {
                    if (reduce) {
                        if (route.depth == 0) RouteInteraction(active = true, canInteract = { isCurrent(route) && route.depth == 0 }) {
                            RootRail(page, labels, icons) { if (isCurrent(route) && route.depth == 0) destination(it) }
                        }
                    } else AnimatedVisibility(visible = route.depth == 0,
                    enter = expandHorizontally(animationSpec = motion.defaultSpatialSpec()) + fadeIn(animationSpec = alphaSpec),
                    exit = shrinkHorizontally(animationSpec = motion.defaultSpatialSpec()) + fadeOut(animationSpec = fastAlphaSpec)) {
                    RouteInteraction(active = route.depth == 0, canInteract = { isCurrent(route) && route.depth == 0 }) {
                        RootRail(page, labels, icons) { if (isCurrent(route) && route.depth == 0) destination(it) }
                    }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = WeaveLayout.readingWidth).fillMaxSize()) {
                        AnimatedContent(targetState = route, modifier = Modifier.fillMaxSize().clipToBounds(),
                            contentKey = { it.key }, label = "root route", transitionSpec = {
                                val topology = RouteMotion.classify(initialState.depth, initialState.page, initialState.selected,
                                    targetState.depth, targetState.page, targetState.selected)
                                if (reduce) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                else when (topology) {
                                    RouteMotion.FORWARD -> ((slideInHorizontally(spatialSpec) { endSign * it } + fadeIn(alphaSpec)) togetherWith
                                        (slideOutHorizontally(spatialSpec) { -endSign * (it / 5) } + fadeOut(fastAlphaSpec))).using(null)
                                    RouteMotion.BACK -> ((slideInHorizontally(spatialSpec) { -endSign * (it / 5) } + fadeIn(alphaSpec)) togetherWith
                                        (slideOutHorizontally(spatialSpec) { endSign * it } + fadeOut(fastAlphaSpec))).using(null)
                                    RouteMotion.TAB -> {
                                        val tabSign = RouteMotion.tabSign(initialState.page, targetState.page, endSign < 0)
                                        // Siblings move together one viewport, without fading the page away.
                                        // This is ordered horizontal navigation, not a detail push/pop.
                                        (slideInHorizontally(spatialSpec) { tabSign * it } togetherWith
                                            slideOutHorizontally(spatialSpec) { -tabSign * it }).using(null)
                                    }
                                    RouteMotion.NONE -> (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                    // Unrelated application replacements retain their distinct non-hierarchical transition.
                                    else -> (fadeIn(alphaSpec) togetherWith fadeOut(fastAlphaSpec)).using(null)
                                }
                            }) { targetRoute ->
                            val active = targetRoute == route
                            val app = state.apps.find { it.packageName == targetRoute.selected }
                            val ui = targetRoute.selected?.let { appMemories.getOrPut(it) { AppUiMemory() } }
                            screenMemory.SaveableStateProvider(targetRoute.key) {
                                RouteInteraction(active, Modifier.fillMaxSize(), canInteract = { isCurrent(targetRoute) }) {
                                    when {
                                        targetRoute.selected != null && app == null -> LazyColumn(
                                            Modifier.fillMaxSize(), contentPadding = PaddingValues(WeaveLayout.gutter),
                                            verticalArrangement = Arrangement.spacedBy(WeaveLayout.itemGap)) {
                                            item { Notice(stringResource(R.string.fw_app_missing), stringResource(R.string.fw_app_missing_body),
                                                onRetry = { if (isCurrent(targetRoute)) repository.refresh() }) }
                                            item { TextButton(onClick = { if (isCurrent(targetRoute)) { selected = null; sources = false } }) { Text(stringResource(R.string.fw_back_to_apps)) } }
                                        }
                                        app != null && targetRoute.sources -> SourcesScreen(state, app, repository, ui!!.sourceScroll,
                                            ui.query, { if (isCurrent(targetRoute)) ui.query = it }, ui.system, { if (isCurrent(targetRoute)) ui.system = it })
                                        app != null -> RuleDetailScreen(state, app, repository, ui!!.detailScroll) {
                                            if (isCurrent(targetRoute)) { dismissInput(); sources = true }
                                        }
                                        targetRoute.page == 0 -> OverviewScreen(state, repository, overviewScroll) { if (isCurrent(targetRoute)) destination(1) }
                                        targetRoute.page == 1 -> AppsScreen(state, repository, appScroll, appQuery, { if (isCurrent(targetRoute)) appQuery = it }, appSystem,
                                            { if (isCurrent(targetRoute)) appSystem = it }, onOpen = { pkg ->
                                                if (isCurrent(targetRoute)) { dismissInput(); selected = pkg; sources = false }
                                            })
                                        else -> GuideScreen(guideScroll)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RootRail(page: Int, labels: List<String>, icons: List<Int>, destination: (Int) -> Unit) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Spacer(Modifier.height(WeaveLayout.sectionGap))
        labels.forEachIndexed { index, label ->
            NavigationRailItem(selected = page == index, onClick = { destination(index) },
                icon = { Icon(painterResource(icons[index]), contentDescription = null) }, label = { Text(label) })
        }
    }
}
