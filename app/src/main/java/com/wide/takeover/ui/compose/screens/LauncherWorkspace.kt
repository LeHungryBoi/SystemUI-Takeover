package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.wide.takeover.R
import com.wide.takeover.ui.LaunchableAppEntry
import com.wide.takeover.ui.LauncherFolderEntry
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.components.EdgeXIcons
import com.wide.takeover.ui.compose.theme.LocalEdgeXColors
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlinx.coroutines.launch

private val LauncherPillBg = Color(0xA6131822)
private val LauncherPillBorder = Color(0x2EFFFFFF)

@Composable
fun LauncherWorkspace(
    state: TakeoverHomeUiState,
    pagerState: PagerState,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onSetHomePage: (Int) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLayoutBackup: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onClearIconBounds: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onEdgePullChanged: (Float) -> Unit,
    onScrubRecentsDelta: (Float) -> Unit,
    onScrubRecentsRelease: () -> Unit,
    sceneProgress: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val colors = LocalEdgeXColors.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val edgeMaxPullPx = with(density) { configuration.screenWidthDp.dp.toPx() * 0.55f }
    val workspaceColumns = state.workspaceColumns.coerceIn(3, 6)
    val workspaceIconSize = (
        (configuration.screenWidthDp.dp - 40.dp - 8.dp * (workspaceColumns - 1).toFloat()) / workspaceColumns.toFloat()
    ).coerceIn(38.dp, 54.dp)

    val pageCount = state.workspacePages.size.coerceAtLeast(1)
    val isOnHomePage = pagerState.currentPage == state.homePageIndex
    val scope = rememberCoroutineScope()
    val edgeController = remember(pageCount, edgeMaxPullPx) {
        com.wide.takeover.ui.LauncherEdgeRevealController(edgeMaxPullPx)
    }
    val edgeAnim = remember { Animatable(0f) }
    var edgeFraction by remember { mutableFloatStateOf(0f) }
    var appDrawerOpen by remember { mutableStateOf(false) }
    var openedFolder by remember { mutableStateOf<LauncherFolderEntry?>(null) }
    BackHandler(enabled = appDrawerOpen) { appDrawerOpen = false }

    val recentsVisible = sceneProgress > 0.02f
    LaunchedEffect(recentsVisible) {
        if (recentsVisible) appDrawerOpen = false
    }

    LaunchedEffect(pagerState.currentPage, appDrawerOpen, state.searchQuery.isNotBlank()) {
        onClearIconBounds()
    }

    val edgeNestedScroll = remember(pagerState, pageCount) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val returned = edgeController.consumeReturnDelta(available.x)
                if (returned != 0f) {
                    edgeFraction = edgeController.fraction
                    onEdgePullChanged(edgeFraction)
                    if (edgeController.consumeFastSnapBackRequest()) {
                        val releaseStart = edgeFraction
                        scope.launch {
                            edgeAnim.snapTo(releaseStart)
                            edgeAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 150),
                            ) {
                                edgeFraction = value
                                onEdgePullChanged(value)
                            }
                            edgeController.reset()
                        }
                    } else {
                        scope.launch { edgeAnim.snapTo(edgeFraction) }
                    }
                    return Offset(returned, 0f)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val next = edgeController.onPostScroll(
                    unconsumedX = available.x,
                    atFirstPage = pagerState.currentPage == 0,
                    atLastPage = pagerState.currentPage == pageCount - 1,
                ) ?: return Offset.Zero
                edgeFraction = next
                onEdgePullChanged(next)
                scope.launch { edgeAnim.snapTo(next) }
                return Offset(available.x, 0f)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (abs(edgeFraction) > 0.0005f) {
                    edgeAnim.snapTo(edgeFraction)
                    val fastReturn = edgeController.shouldSnapBackFast()
                    edgeAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = if (fastReturn) 150 else 350,
                        ),
                    ) {
                        edgeFraction = value
                        onEdgePullChanged(value)
                    }
                    edgeController.reset()
                }
                return Velocity.Zero
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount < 0f) {
                            change.consume()
                            onScrubRecentsDelta(dragAmount)
                        }
                    },
                    onDragEnd = { onScrubRecentsRelease() },
                    onDragCancel = { onScrubRecentsRelease() },
                )
            },
    ) {
        // The workspace viewport stays full-screen. Only its interactive contents
        // transform; the launcher wallpaper surface is a separate, stationary layer.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = sceneProgress.coerceIn(0f, 1f)
                    val contentScale = 1f - (progress * 0.10f)
                    scaleX = contentScale
                    scaleY = contentScale
                    alpha = 1f - (progress * 0.48f)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        LauncherTopBar(
            searchQuery = state.searchQuery,
            currentPage = pagerState.currentPage,
            pageCount = pageCount,
            isHomePage = isOnHomePage,
            onSearchChange = onUpdateSearchQuery,
            onPinHomePage = { onSetHomePage(pagerState.currentPage) },
            onOpenSettings = onOpenSettings,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (state.searchQuery.isNotBlank()) {
                val filtered = remember(state.allApps, state.searchQuery) {
                    val q = state.searchQuery.trim().lowercase()
                    state.allApps.filter {
                        it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.compose_no_matching_apps),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { entry ->
                            LauncherAppTile(
                                entry = entry,
                                icon = state.appIcons[entry.packageName],
                                showLabel = true,
                                reportBounds = true,
                                onReportBounds = onReportIconBounds,
                                onClick = { rect -> onLaunchApp(entry, rect) },
                            )
                        }
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    overscrollEffect = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(edgeNestedScroll),
                ) { pageIndex ->
                    val pageItems = state.workspacePages.getOrElse(pageIndex) { emptyList() }
                    val isVisiblePage = pageIndex == pagerState.currentPage
                    if (pageItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Text(
                                text = stringResource(R.string.launcher_empty_desktop_hint),
                                color = Color.White.copy(alpha = 0.38f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(bottom = 28.dp),
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(workspaceColumns),
                            userScrollEnabled = false,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 560.dp),
                        ) {
                            items(pageItems, key = { it.id }) { item ->
                                val entry = item.app
                                val folder = item.folder
                                when {
                                    entry != null -> LauncherAppTile(
                                        entry = entry,
                                        icon = state.appIcons[entry.packageName],
                                        showLabel = true,
                                        reportBounds = isVisiblePage,
                                        onReportBounds = onReportIconBounds,
                                        onClick = { rect -> onLaunchApp(entry, rect) },
                                        iconSize = workspaceIconSize,
                                    )
                                    folder != null -> LauncherFolderTile(
                                        folder = folder,
                                        icons = state.appIcons,
                                        iconSize = workspaceIconSize,
                                        onClick = { openedFolder = folder },
                                    )
                                    item.isSpacer -> Spacer(
                                        modifier = Modifier.fillMaxWidth().height(workspaceIconSize + 28.dp),
                                    )
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.searchQuery.isBlank() && pageCount > 1) {
            PageIndicatorRow(
                currentPage = pagerState.currentPage,
                homePageIndex = state.homePageIndex,
                pageCount = pageCount,
            )
        }

        LauncherBottomDock(
            dockApps = state.dockApps,
            appIcons = state.appIcons,
            onLaunchDockApp = { entry, rect -> onLaunchApp(entry, rect) },
            onReportIconBounds = onReportIconBounds,
            onOpenAppDrawer = { appDrawerOpen = !appDrawerOpen },
            onOpenWallpaperSettings = onOpenWallpaperSettings,
            onOpenRecents = onOpenRecents,
        )
        }
    }

    if (openedFolder != null) {
        val folder = openedFolder!!
        Dialog(onDismissRequest = { openedFolder = null }) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color(0xF21A1D24),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(folder.label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.heightIn(max = 420.dp),
                    ) {
                        items(folder.apps, key = { it.packageName }) { entry ->
                            LauncherAppTile(
                                entry = entry,
                                icon = state.appIcons[entry.packageName],
                                showLabel = true,
                                reportBounds = true,
                                onReportBounds = onReportIconBounds,
                                onClick = { rect ->
                                    openedFolder = null
                                    onLaunchApp(entry, rect)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (appDrawerOpen) {
        LauncherAppDrawer(
            state = state,
            currentPage = pagerState.currentPage,
            onLaunchApp = { entry, rect ->
                appDrawerOpen = false
                onLaunchApp(entry, rect)
            },
            onPinApp = { entry, targetPage ->
                onPinApp(entry, targetPage)
                appDrawerOpen = false
            },
            onReportIconBounds = onReportIconBounds,
            onOpenBackup = {
                appDrawerOpen = false
                onOpenLayoutBackup()
            },
            onDismiss = { appDrawerOpen = false },
        )
    }
    }
}

@Composable
private fun LauncherTopBar(
    searchQuery: String,
    currentPage: Int,
    pageCount: Int,
    isHomePage: Boolean,
    onSearchChange: (String) -> Unit,
    onPinHomePage: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = LauncherPillBg,
            border = BorderStroke(1.dp, LauncherPillBorder),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(
                    painter = painterResource(EdgeXIcons.Search),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.hint_search_apps),
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("launcher_search_input"),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { onSearchChange("") }
                            .testTag("launcher_search_clear"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Abort),
                            contentDescription = stringResource(R.string.compose_back),
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        Surface(
            onClick = onPinHomePage,
            shape = CircleShape,
            color = if (isHomePage) colors.accent.copy(alpha = 0.28f) else LauncherPillBg,
            border = BorderStroke(
                width = 1.dp,
                color = if (isHomePage) colors.accent else LauncherPillBorder,
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("launcher_pin_home_button"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(
                    painter = painterResource(EdgeXIcons.Home),
                    contentDescription = null,
                    tint = if (isHomePage) colors.accent else Color.White.copy(alpha = 0.86f),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isHomePage) {
                        "${currentPage + 1}/$pageCount · ${stringResource(R.string.launcher_home_badge)}"
                    } else {
                        "${currentPage + 1}/$pageCount · ${stringResource(R.string.launcher_set_home_page)}"
                    },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Surface(
            onClick = onOpenSettings,
            shape = CircleShape,
            color = LauncherPillBg,
            border = BorderStroke(1.dp, LauncherPillBorder),
            modifier = Modifier
                .size(48.dp)
                .minimumInteractiveComponentSize()
                .testTag("launcher_settings_button"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(EdgeXIcons.Settings),
                    contentDescription = stringResource(R.string.launcher_open_settings),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun PageIndicatorRow(
    currentPage: Int,
    homePageIndex: Int,
    pageCount: Int,
) {
    val colors = LocalEdgeXColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        for (idx in 0 until pageCount) {
            val active = idx == currentPage
            val isHome = idx == homePageIndex
            val width by animateDpAsState(
                targetValue = if (active) 22.dp else 8.dp,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                label = "page_dot_width",
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(
                        when {
                            active -> colors.accent
                            isHome -> colors.accent.copy(alpha = 0.55f)
                            else -> Color.White.copy(alpha = 0.36f)
                        },
                    ),
            )
        }
    }
}

@Composable
private fun LauncherBottomDock(
    dockApps: List<LaunchableAppEntry>,
    appIcons: Map<String, ImageBitmap?>,
    onLaunchDockApp: (LaunchableAppEntry, Rect?) -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onOpenAppDrawer: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onOpenRecents: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = LauncherPillBg,
            border = BorderStroke(1.dp, LauncherPillBorder),
            modifier = Modifier.widthIn(max = 520.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                dockApps.take(5).forEach { entry ->
                    LauncherDockAppTile(
                        entry = entry,
                        icon = appIcons[entry.packageName],
                        onReportBounds = onReportIconBounds,
                        onClick = { rect -> onLaunchDockApp(entry, rect) },
                    )
                }
                LauncherDockAction(
                    label = stringResource(R.string.launcher_drawer_title),
                    icon = EdgeXIcons.Apps,
                    onClick = onOpenAppDrawer,
                    testTag = "launcher_open_drawer_button",
                )
                LauncherDockAction(
                    label = stringResource(R.string.launcher_wallpaper_settings),
                    icon = EdgeXIcons.Wallpaper,
                    onClick = onOpenWallpaperSettings,
                    testTag = "launcher_wallpaper_settings_button",
                )
                LauncherDockAction(
                    label = stringResource(R.string.launcher_open_recents),
                    icon = EdgeXIcons.CustomRecents,
                    onClick = onOpenRecents,
                    testTag = "launcher_open_recents_button",
                )
            }
        }
    }
}

@Composable
private fun LauncherDockAppTile(
    entry: LaunchableAppEntry,
    icon: ImageBitmap?,
    onReportBounds: (String, Rect) -> Unit,
    onClick: (Rect?) -> Unit,
) {
    var measuredRect by remember(entry.packageName) { mutableStateOf<Rect?>(null) }
    Surface(
        onClick = { onClick(measuredRect) },
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        modifier = Modifier
            .size(36.dp)
            .onGloballyPositioned { coordinates ->
                coordinates.toWindowRectOrNull()?.let { rect ->
                    measuredRect = rect
                    onReportBounds(entry.packageName, rect)
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = entry.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Icon(
                    painter = painterResource(EdgeXIcons.Apps),
                    contentDescription = entry.label,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun LauncherDockAction(
    label: String,
    icon: Int,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier
            .size(36.dp)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun LauncherFolderTile(
    folder: LauncherFolderEntry,
    icons: Map<String, ImageBitmap?>,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            modifier = Modifier.size(iconSize),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xA6131822),
            border = BorderStroke(1.dp, LauncherPillBorder),
        ) {
            Column(
                modifier = Modifier.padding(iconSize * 0.11f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                folder.apps.take(4).chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { app ->
                            val icon = icons[app.packageName]
                            if (icon != null) {
                                Image(
                                    bitmap = icon,
                                    contentDescription = app.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(iconSize * 0.33f).clip(RoundedCornerShape(5.dp)),
                                )
                            } else {
                                Box(
                                    modifier = Modifier.size(iconSize * 0.33f).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(app.label.take(1).uppercase(), color = Color.White, fontSize = 9.sp)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.size(iconSize * 0.33f))
                    }
                }
            }
        }
        Text(
            text = folder.label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LauncherAppTile(
    entry: LaunchableAppEntry,
    icon: ImageBitmap?,
    showLabel: Boolean,
    reportBounds: Boolean,
    onReportBounds: (String, Rect) -> Unit,
    onClick: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 54.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "icon_press_scale",
    )
    var measuredRect by remember(entry.packageName) { mutableStateOf<Rect?>(null) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { onClick(measuredRect) },
            )
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .testTag("launcher_app_${entry.packageName}"),
    ) {
        Box(
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .onGloballyPositioned { coords ->
                    val rect = coords.toWindowRectOrNull() ?: return@onGloballyPositioned
                    measuredRect = rect
                    if (reportBounds) {
                        onReportBounds(entry.packageName, rect)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = entry.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(iconSize)
                        .clip(RoundedCornerShape(iconSize * 0.28f)),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(iconSize * 0.28f),
                    color = LauncherPillBg,
                    border = BorderStroke(1.dp, LauncherPillBorder),
                    modifier = Modifier.size(iconSize),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Apps),
                            contentDescription = entry.label,
                            tint = Color.White,
                            modifier = Modifier.size(iconSize * 0.52f),
                        )
                    }
                }
            }
        }

        if (showLabel) {
            Text(
                text = entry.label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

internal fun LayoutCoordinates.toWindowRectOrNull(): Rect? {
    if (!isAttached) return null
    val box = boundsInWindow()
    val r = Rect(
        box.left.roundToInt(),
        box.top.roundToInt(),
        box.right.roundToInt(),
        box.bottom.roundToInt(),
    )
    return if (r.width() > 2 && r.height() > 2) r else null
}
