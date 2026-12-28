package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.render.LauncherWallpaperSurfaceView
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.TakeoverSessionHolder
import com.wide.takeover.config.getConfigString
import com.wide.takeover.hook.RecentTasksController
import com.wide.takeover.hook.UnifiedGestureTransitionController
import com.wide.takeover.recents.RecentTaskItem
import com.wide.takeover.recents.RecentsMotion
import com.wide.takeover.ui.LaunchableAppEntry
import com.wide.takeover.ui.TakeoverHomeUiState
import kotlinx.coroutines.launch

data class HomeSceneSignal(
    val mode: Int,
    val route: Int,
    val targetTaskId: Int,
    val seq: Long,
)

/**
 * Unified Home + Recents scene. Scene progress [0,1] is rendered by pure frame(p) curves so
 * forward (Launcher -> Recents) and reverse (Recents -> Launcher) share the same geometry.
 * App <-> Recents card morphs animate their live window in SurfaceControl over the full-size,
 * untransformed card layout rendered here (no outer Recents scale/alpha wrapper).
 */
@Composable
fun TakeoverHomeScreen(
    state: TakeoverHomeUiState,
    modeSignal: HomeSceneSignal,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onSwitchTask: (RecentTaskItem, Rect?, (Boolean) -> Unit) -> Unit,
    onDismissTask: (RecentTaskItem) -> Unit,
    onClearAll: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSetHomePage: (Int) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onRefreshTasks: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLayoutBackup: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onClearIconBounds: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onReportFirstRecentsCardBounds: (Rect?) -> Unit,
    onReportCardPreviewBounds: (Int, Rect) -> Unit = { _, _ -> },
    onReportHomeMode: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transitionDurationMs = remember {
        context.getConfigString(
            AppConfig.APP_TRANSITION_DURATION_MS,
            AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString(),
        ).toLongOrNull()?.coerceIn(120L, 8000L) ?: AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS
    }
    val routeTween = remember(transitionDurationMs) {
        tween<Float>(durationMillis = transitionDurationMs.toInt(), easing = LinearEasing)
    }

    val sceneProgress = remember {
        Animatable(
            if (modeSignal.mode == RecentTasksController.MODE_RECENTS &&
                modeSignal.route == RecentsMotion.ROUTE_NONE
            ) 1f else 0f,
        )
    }
    var activeMode by remember { mutableIntStateOf(modeSignal.mode) }
    var activeRoute by remember { mutableIntStateOf(modeSignal.route) }
    var targetTaskId by remember { mutableIntStateOf(modeSignal.targetTaskId) }
    var cardExitTaskId by remember { mutableStateOf<Int?>(null) }
    var activeScrubMode by remember { mutableIntStateOf(RecentTasksController.MODE_RECENTS) }

    var wallpaperSurface by remember { mutableStateOf<LauncherWallpaperSurfaceView?>(null) }
    var wallpaperEdgeFraction by remember { mutableFloatStateOf(0f) }

    val pageCount = state.workspacePages.size.coerceAtLeast(1)
    val pagerState = rememberPagerState(
        initialPage = state.homePageIndex.coerceIn(0, pageCount - 1),
        pageCount = { pageCount },
    )
    val settleSpring = remember {
        spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
    }

    LaunchedEffect(pagerState, wallpaperSurface) {
        snapshotFlow {
            pagerState.currentPage + pagerState.currentPageOffsetFraction to wallpaperEdgeFraction
        }.collect { (position, edgeFraction) ->
            wallpaperSurface?.setLauncherPagePosition(position, edgeFraction)
        }
    }

    LaunchedEffect(state.homePageIndex, state.allApps.isNotEmpty(), pageCount) {
        if (state.allApps.isNotEmpty()) {
            val target = state.homePageIndex.coerceIn(0, pageCount - 1)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }
    }

    fun returnToLauncherLocal() {
        activeRoute = RecentsMotion.ROUTE_RECENTS_TO_LAUNCHER
        activeMode = RecentTasksController.MODE_LAUNCHER
        cardExitTaskId = null
        onReportHomeMode(RecentTasksController.MODE_LAUNCHER)
        scope.launch { sceneProgress.animateTo(0f, routeTween) }
    }

    LaunchedEffect(modeSignal) {
        cardExitTaskId = null
        activeRoute = modeSignal.route
        targetTaskId = modeSignal.targetTaskId
        activeMode = modeSignal.mode
        if (modeSignal.mode == RecentTasksController.MODE_RECENTS) {
            onReportHomeMode(RecentTasksController.MODE_RECENTS)
            onRefreshTasks()
            if (modeSignal.route == RecentsMotion.ROUTE_APP_TO_RECENTS) {
                sceneProgress.snapTo(0f)
            }
            sceneProgress.animateTo(1f, routeTween)
        } else {
            onReportHomeMode(RecentTasksController.MODE_LAUNCHER)
            sceneProgress.animateTo(0f, routeTween)
            val homeIdx = state.homePageIndex.coerceIn(0, (state.workspacePages.size - 1).coerceAtLeast(0))
            if (pagerState.currentPage != homeIdx) {
                pagerState.animateScrollToPage(homeIdx, animationSpec = tween(320))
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
                    } else if (sceneProgress.value > 0f) {
                        sceneProgress.snapTo(0f)
                    }
                }
                is TakeoverSessionHolder.ScrubEvent.Progress -> {
                    if (activeScrubMode == RecentTasksController.MODE_RECENTS) {
                        sceneProgress.snapTo((event.progress / 0.85f).coerceIn(0f, 1f))
                    }
                }
                is TakeoverSessionHolder.ScrubEvent.Settle -> {
                    when (event.outcome) {
                        UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_RECENTS -> {
                            activeMode = RecentTasksController.MODE_RECENTS
                            activeRoute = RecentsMotion.ROUTE_NONE
                            onRefreshTasks()
                            sceneProgress.animateTo(1f, settleSpring)
                        }
                        UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_LAUNCHER -> {
                            activeMode = RecentTasksController.MODE_LAUNCHER
                            sceneProgress.animateTo(0f, settleSpring)
                        }
                        else -> sceneProgress.snapTo(0f)
                    }
                }
            }
        }
    }

    BackHandler {
        when {
            sceneProgress.value > 0.01f || activeMode == RecentTasksController.MODE_RECENTS -> returnToLauncherLocal()
            state.searchQuery.isNotEmpty() -> onUpdateSearchQuery("")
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

    val p = sceneProgress.value.coerceIn(0f, 1f)
    val isAppToRecentsEntry = activeMode == RecentTasksController.MODE_RECENTS &&
        activeRoute == RecentsMotion.ROUTE_APP_TO_RECENTS
    val exitCardId = cardExitTaskId
    val cardExitQ = 1f - p

    val scrimAlpha = if (exitCardId != null) {
        RecentsMotion.MAX_SCRIM_ALPHA * (1f - RecentsMotion.smoothRamp(cardExitQ))
    } else {
        RecentsMotion.scrimAlpha(p)
    }
    val chromeAlpha = if (exitCardId != null) {
        1f - RecentsMotion.smoothRamp((cardExitQ * 1.4f).coerceAtMost(1f))
    } else {
        RecentsMotion.smoothRamp(p)
    }
    val workspaceProgress = if (isAppToRecentsEntry || exitCardId != null) 1f else p

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF090C12))) {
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
                activeMode = RecentTasksController.MODE_RECENTS
                activeRoute = RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
                targetTaskId = -1
                onReportHomeMode(RecentTasksController.MODE_RECENTS)
                scope.launch { sceneProgress.animateTo(1f, routeTween) }
            },
            onOpenSettings = onOpenSettings,
            onOpenLayoutBackup = onOpenLayoutBackup,
            onOpenWallpaperSettings = onOpenWallpaperSettings,
            onPinApp = onPinApp,
            onClearIconBounds = onClearIconBounds,
            onReportIconBounds = onReportIconBounds,
            onEdgePullChanged = { wallpaperEdgeFraction = it },
            onScrubRecentsDelta = { dragAmount ->
                scope.launch {
                    if (sceneProgress.value <= 0.02f) onRefreshTasks()
                    activeMode = RecentTasksController.MODE_RECENTS
                    activeRoute = RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
                    sceneProgress.snapTo((sceneProgress.value - dragAmount / 680f).coerceIn(0f, 1f))
                }
            },
            onScrubRecentsRelease = {
                scope.launch {
                    if (sceneProgress.value >= 0.22f) {
                        onRefreshTasks()
                        sceneProgress.animateTo(1f, routeTween)
                    } else {
                        activeMode = RecentTasksController.MODE_LAUNCHER
                        sceneProgress.animateTo(0f, routeTween)
                    }
                }
            },
            sceneProgress = workspaceProgress,
        )

        if (activeMode == RecentTasksController.MODE_RECENTS || p > 0.001f) {
            UnifiedRecentsOverlay(
                state = state,
                onSwitchTask = { task, rect ->
                    if (exitCardId != null) return@UnifiedRecentsOverlay
                    cardExitTaskId = task.taskId
                    activeRoute = RecentsMotion.ROUTE_RECENTS_TO_APP
                    scope.launch {
                        sceneProgress.animateTo(0f, routeTween)
                        if (cardExitTaskId == task.taskId && sceneProgress.value < 0.01f) {
                            cardExitTaskId = null
                            activeRoute = RecentsMotion.ROUTE_NONE
                        }
                    }
                    onSwitchTask(task, rect) { switched ->
                        if (!switched && cardExitTaskId == task.taskId) {
                            cardExitTaskId = null
                            activeRoute = RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
                            scope.launch { sceneProgress.animateTo(1f, routeTween) }
                        }
                    }
                },
                onDismissTask = onDismissTask,
                onClearAll = onClearAll,
                onToggleViewMode = onToggleViewMode,
                onExportDiagnostics = onExportDiagnostics,
                onReturnToLauncher = { returnToLauncherLocal() },
                onReportFirstCardBounds = onReportFirstRecentsCardBounds,
                onScrubDownDelta = { dragAmount ->
                    scope.launch {
                        sceneProgress.snapTo((sceneProgress.value - dragAmount / 680f).coerceIn(0f, 1f))
                    }
                },
                onScrubDownRelease = {
                    scope.launch {
                        if (sceneProgress.value < 0.78f) {
                            returnToLauncherLocal()
                        } else {
                            sceneProgress.animateTo(1f, routeTween)
                        }
                    }
                },
                onReportCardPreviewBounds = onReportCardPreviewBounds,
                cardVisualProvider = { index, taskId ->
                    when {
                        exitCardId != null -> RecentsMotion.cardToAppExitVisual(cardExitQ, taskId == exitCardId)
                        activeMode == RecentTasksController.MODE_RECENTS ->
                            RecentsMotion.enterCardVisual(
                                sceneProgress = p,
                                route = activeRoute,
                                index = index,
                                isTargetCard = isAppToRecentsEntry && taskId == targetTaskId,
                            )
                        else -> RecentsMotion.exitToLauncherCardVisual(p)
                    }
                },
                chromeAlpha = chromeAlpha,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0F18).copy(alpha = scrimAlpha)),
            )
        }
    }
}
