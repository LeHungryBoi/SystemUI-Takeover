package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.wide.takeover.config.TakeoverSessionHolder
import com.wide.takeover.hook.RecentTasksController
import com.wide.takeover.hook.UnifiedGestureTransitionController
import com.wide.takeover.recents.RecentTaskItem
import com.wide.takeover.ui.LaunchableAppEntry
import com.example.render.LauncherWallpaperSurfaceView
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.theme.LocalEdgeXColors
import kotlinx.coroutines.launch

@Composable
fun TakeoverHomeScreen(
    state: TakeoverHomeUiState,
    modeSignal: Pair<Int, Long>,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onSwitchTask: (RecentTaskItem, Rect?) -> Unit,
    onDismissTask: (RecentTaskItem) -> Unit,
    onClearAll: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSetHomePage: (Int) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onRefreshTasks: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onClearIconBounds: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onReportFirstRecentsCardBounds: (Rect?) -> Unit,
) {
    val colors = LocalEdgeXColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dragRangePx = with(density) { 260.dp.toPx() }.coerceAtLeast(240f)

    val recentsProgress = remember {
        Animatable(if (modeSignal.first == RecentTasksController.MODE_RECENTS) 1f else 0f)
    }
    var activeScrubMode by remember { mutableIntStateOf(RecentTasksController.MODE_RECENTS) }
    var didInitialHomeSync by remember { mutableStateOf(false) }

    var wallpaperSurface by remember { mutableStateOf<LauncherWallpaperSurfaceView?>(null) }
    var wallpaperEdgeFraction by remember { mutableFloatStateOf(0f) }

    val pageCount = state.workspacePages.size.coerceAtLeast(1)
    val pagerState = rememberPagerState(
        initialPage = state.homePageIndex.coerceIn(0, pageCount - 1),
        pageCount = { pageCount },
    )

    val settleSpring = remember {
        spring<Float>(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMediumLow,
        )
    }

    LaunchedEffect(pagerState, wallpaperSurface) {
        snapshotFlow {
            pagerState.currentPage + pagerState.currentPageOffsetFraction to wallpaperEdgeFraction
        }.collect { (position, edgeFraction) ->
            wallpaperSurface?.setLauncherPagePosition(position, edgeFraction)
        }
    }

    LaunchedEffect(state.homePageIndex, state.allApps.isNotEmpty(), pageCount) {
        if (!didInitialHomeSync && state.allApps.isNotEmpty()) {
            didInitialHomeSync = true
            val target = state.homePageIndex.coerceIn(0, pageCount - 1)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    LaunchedEffect(modeSignal) {
        val (requestedMode, _) = modeSignal
        if (requestedMode == RecentTasksController.MODE_RECENTS) {
            onRefreshTasks()
            recentsProgress.animateTo(1f, settleSpring)
        } else {
            val wasInLauncher = recentsProgress.value < 0.08f
            recentsProgress.animateTo(0f, settleSpring)
            val homeIdx = state.homePageIndex.coerceIn(0, (state.workspacePages.size - 1).coerceAtLeast(0))
            if (wasInLauncher && pagerState.currentPage != homeIdx) {
                pagerState.animateScrollToPage(
                    page = homeIdx,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        TakeoverSessionHolder.scrubEvents.collect { event ->
            when (event) {
                is TakeoverSessionHolder.ScrubEvent.Start -> {
                    activeScrubMode = event.targetMode
                    if (event.targetMode == RecentTasksController.MODE_RECENTS) {
                        onRefreshTasks()
                    } else if (recentsProgress.value > 0f) {
                        recentsProgress.snapTo(0f)
                    }
                }
                is TakeoverSessionHolder.ScrubEvent.Progress -> {
                    if (activeScrubMode == RecentTasksController.MODE_RECENTS) {
                        val mapped = (event.progress / 0.85f).coerceIn(0f, 1f)
                        recentsProgress.snapTo(mapped)
                    } else if (recentsProgress.value > 0f) {
                        recentsProgress.snapTo(0f)
                    }
                }
                is TakeoverSessionHolder.ScrubEvent.Settle -> {
                    when (event.outcome) {
                        UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_RECENTS -> {
                            onRefreshTasks()
                            recentsProgress.animateTo(1f, settleSpring)
                        }
                        UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_LAUNCHER -> {
                            recentsProgress.animateTo(0f, settleSpring)
                            val homeIdx = state.homePageIndex.coerceIn(
                                0,
                                (state.workspacePages.size - 1).coerceAtLeast(0),
                            )
                            if (pagerState.currentPage != homeIdx) {
                                pagerState.animateScrollToPage(homeIdx)
                            }
                        }
                        else -> {
                            recentsProgress.snapTo(0f)
                        }
                    }
                }
            }
        }
    }

    BackHandler {
        when {
            recentsProgress.value > 0.15f -> {
                scope.launch { recentsProgress.animateTo(0f, settleSpring) }
            }
            state.searchQuery.isNotEmpty() -> {
                onUpdateSearchQuery("")
            }
            pagerState.currentPage != state.homePageIndex -> {
                scope.launch {
                    pagerState.animateScrollToPage(
                        page = state.homePageIndex.coerceIn(0, (state.workspacePages.size - 1).coerceAtLeast(0)),
                        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                    )
                }
            }
        }
    }

    val p = recentsProgress.value.coerceIn(0f, 1f)
    val topScrimAlpha = lerp(0.14f, 0.86f, p)
    val bottomScrimAlpha = lerp(0.24f, 0.94f, p)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF090C12).copy(alpha = topScrimAlpha),
                        Color(0xFF0D121B).copy(alpha = lerp(0.12f, 0.90f, p)),
                        Color(0xFF090B10).copy(alpha = bottomScrimAlpha),
                    ),
                ),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        colors.accent.copy(alpha = lerp(0.05f, 0.16f, p)),
                        Color.Transparent,
                    ),
                    radius = 960f,
                ),
            ),
    ) {
        AndroidView(
            factory = { viewContext ->
                LauncherWallpaperSurfaceView(viewContext).also { wallpaperSurface = it }
            },
            modifier = Modifier.fillMaxSize(),
        )

        LauncherWorkspace(
            state = state,
            pagerState = pagerState,
            onLaunchApp = onLaunchApp,
            onSetHomePage = onSetHomePage,
            onUpdateSearchQuery = onUpdateSearchQuery,
            onOpenRecents = {
                onRefreshTasks()
                scope.launch { recentsProgress.animateTo(1f, settleSpring) }
            },
            onOpenSettings = onOpenSettings,
            onOpenWallpaperSettings = onOpenWallpaperSettings,
            onPinApp = onPinApp,
            onClearIconBounds = onClearIconBounds,
            onReportIconBounds = onReportIconBounds,
            onEdgePullChanged = { wallpaperEdgeFraction = it },
            onScrubRecentsDelta = { dragAmount ->
                scope.launch {
                    val delta = (-dragAmount / dragRangePx)
                    val next = (recentsProgress.value + delta).coerceIn(0f, 1f)
                    if (recentsProgress.value <= 0.02f && next > 0.02f) {
                        onRefreshTasks()
                    }
                    recentsProgress.snapTo(next)
                }
            },
            onScrubRecentsRelease = {
                scope.launch {
                    if (recentsProgress.value >= 0.22f) {
                        onRefreshTasks()
                        recentsProgress.animateTo(1f, settleSpring)
                    } else {
                        recentsProgress.animateTo(0f, settleSpring)
                    }
                }
            },
            modifier = Modifier.graphicsLayer {
                val launcherScale = lerp(1f, 0.88f, p)
                scaleX = launcherScale
                scaleY = launcherScale
                rotationZ = lerp(0f, -4f, p)
                alpha = (1f - p * 1.35f).coerceIn(0f, 1f)
            },
        )

        if (p > 0.01f) {
            UnifiedRecentsOverlay(
                state = state,
                onSwitchTask = onSwitchTask,
                onDismissTask = onDismissTask,
                onClearAll = onClearAll,
                onToggleViewMode = onToggleViewMode,
                onExportDiagnostics = onExportDiagnostics,
                onReturnToLauncher = {
                    scope.launch { recentsProgress.animateTo(0f, settleSpring) }
                },
                onReportFirstCardBounds = onReportFirstRecentsCardBounds,
                onScrubDownDelta = { dragAmount ->
                    scope.launch {
                        val delta = dragAmount / dragRangePx
                        recentsProgress.snapTo((recentsProgress.value - delta).coerceIn(0f, 1f))
                    }
                },
                onScrubDownRelease = {
                    scope.launch {
                        if (recentsProgress.value < 0.78f) {
                            recentsProgress.animateTo(0f, settleSpring)
                        } else {
                            recentsProgress.animateTo(1f, settleSpring)
                        }
                    }
                },
                modifier = Modifier.graphicsLayer {
                    val recentsScale = lerp(0.86f, 1f, p)
                    scaleX = recentsScale
                    scaleY = recentsScale
                    translationY = lerp(110f, 0f, p)
                    alpha = p
                },
            )
        }
    }
}
