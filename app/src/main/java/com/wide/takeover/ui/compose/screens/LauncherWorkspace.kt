package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.wide.takeover.ui.LaunchableAppEntry
import com.wide.takeover.ui.LauncherFolderEntry
import com.wide.takeover.ui.LauncherWorkspaceItem
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.components.EdgeXIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val LauncherPillBg = Color(0xA6131822)
private val LauncherPillBorder = Color(0x2EFFFFFF)

@Composable
fun LauncherWorkspace(
    state: TakeoverHomeUiState,
    pagerState: PagerState,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onClearIconBounds: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    sceneProgress: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val openDrawerThresholdPx = with(density) { 44.dp.toPx() }
    val pageCount = state.workspacePages.size.coerceAtLeast(1)
    var appDrawerOpen by remember { mutableStateOf(false) }
    var openedFolder by remember { mutableStateOf<LauncherFolderEntry?>(null) }
    val recentsVisible = sceneProgress > 0.02f

    BackHandler(enabled = appDrawerOpen || state.searchQuery.isNotBlank()) {
        when {
            appDrawerOpen && state.searchQuery.isNotBlank() -> onUpdateSearchQuery("")
            appDrawerOpen -> appDrawerOpen = false
            else -> onUpdateSearchQuery("")
        }
    }

    LaunchedEffect(recentsVisible) {
        if (recentsVisible) {
            appDrawerOpen = false
            openedFolder = null
            onUpdateSearchQuery("")
        }
    }

    LaunchedEffect(pagerState.currentPage, appDrawerOpen, state.searchQuery.isNotBlank(), recentsVisible) {
        onClearIconBounds()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .pointerInput(appDrawerOpen, recentsVisible) {
                    var totalDragY = 0f
                    detectVerticalDragGestures(
                        onDragStart = { totalDragY = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            if (!appDrawerOpen && !recentsVisible) {
                                totalDragY += dragAmount
                                if (totalDragY < -openDrawerThresholdPx || totalDragY < 0f) {
                                    change.consume()
                                }
                                if (totalDragY < -openDrawerThresholdPx) {
                                    appDrawerOpen = true
                                    onUpdateSearchQuery("")
                                }
                            }
                        },
                        onDragEnd = { totalDragY = 0f },
                        onDragCancel = { totalDragY = 0f },
                    )
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val progress = sceneProgress.coerceIn(0f, 1f)
                        val contentScale = 1f - (progress * 0.06f)
                        scaleX = contentScale
                        scaleY = contentScale
                        alpha = 1f
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LauncherClockWidget()

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        overscrollEffect = null,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIndex ->
                        val pageItems = state.workspacePages.getOrElse(pageIndex) { emptyList() }
                        val isVisiblePage = pageIndex == pagerState.currentPage
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            userScrollEnabled = false,
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            modifier = Modifier.fillMaxSize(),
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
                                        iconSize = 52.dp,
                                    )
                                    folder != null -> LauncherFolderTile(
                                        folder = folder,
                                        icons = state.appIcons,
                                        iconSize = 52.dp,
                                        onClick = { openedFolder = folder },
                                    )
                                    item.isSpacer -> Spacer(
                                        modifier = Modifier.fillMaxWidth().height(80.dp),
                                    )
                                    else -> Unit
                                }
                            }
                        }
                    }
                }

                if (pageCount > 1) {
                    PageIndicatorRow(
                        currentPage = pagerState.currentPage,
                        pageCount = pageCount,
                        onSelectPage = { index ->
                            scope.launch { pagerState.animateScrollToPage(index) }
                        },
                    )
                }

                LauncherBottomDock(
                    dockItems = state.dockItems,
                    appIcons = state.appIcons,
                    onLaunchDockApp = onLaunchApp,
                    onReportIconBounds = onReportIconBounds,
                    onOpenFolder = { openedFolder = it },
                )
            }
        }

        openedFolder?.let { folder ->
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

        AnimatedVisibility(
            visible = appDrawerOpen,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            LauncherAppDrawer(
                state = state,
                currentPage = pagerState.currentPage,
                onLaunchApp = { entry, rect ->
                    appDrawerOpen = false
                    onUpdateSearchQuery("")
                    onLaunchApp(entry, rect)
                },
                onPinApp = { entry, targetPage ->
                    onPinApp(entry, targetPage)
                    appDrawerOpen = false
                    onUpdateSearchQuery("")
                },
                onSearchChange = onUpdateSearchQuery,
                onOpenSettings = {
                    appDrawerOpen = false
                    onUpdateSearchQuery("")
                    onOpenSettings()
                },
                onOpenWallpaperSettings = {
                    appDrawerOpen = false
                    onUpdateSearchQuery("")
                    onOpenWallpaperSettings()
                },
                onReportIconBounds = onReportIconBounds,
                onDismiss = {
                    appDrawerOpen = false
                    onUpdateSearchQuery("")
                },
            )
        }
    }
}

@Composable
private fun LauncherClockWidget() {
    var timeText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFormat = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
        while (true) {
            val now = Date()
            timeText = timeFormat.format(now)
            dateText = dateFormat.format(now)
            delay(1000)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0x14FFFFFF))
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = timeText,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp,
            )
            Text(
                text = dateText,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(0xFF5CC8FF)),
        )
    }
}

@Composable
private fun PageIndicatorRow(
    currentPage: Int,
    pageCount: Int,
    onSelectPage: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = 10.dp),
    ) {
        for (idx in 0 until pageCount) {
            val active = idx == currentPage
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onSelectPage(idx) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .height(5.dp)
                        .width(if (active) 16.dp else 5.dp)
                        .clip(CircleShape)
                        .background(if (active) Color.White else Color.White.copy(alpha = 0.35f)),
                )
            }
        }
    }
}

@Composable
private fun LauncherBottomDock(
    dockItems: List<LauncherWorkspaceItem>,
    appIcons: Map<String, ImageBitmap?>,
    onLaunchDockApp: (LaunchableAppEntry, Rect?) -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onOpenFolder: (LauncherFolderEntry) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0x1AFFFFFF))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            dockItems.take(5).forEach { item ->
                when {
                    item.app != null -> LauncherDockAppTile(
                        entry = item.app,
                        icon = appIcons[item.app.packageName],
                        onReportBounds = onReportIconBounds,
                        onClick = { rect -> onLaunchDockApp(item.app, rect) },
                    )
                    item.folder != null -> LauncherFolderTile(
                        folder = item.folder,
                        icons = appIcons,
                        iconSize = 50.dp,
                        onClick = { onOpenFolder(item.folder) },
                    )
                    else -> Unit
                }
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
    Box(
        modifier = Modifier
            .size(50.dp)
            .onGloballyPositioned { coordinates ->
                coordinates.toWindowRectOrNull()?.let { rect ->
                    measuredRect = rect
                    onReportBounds(entry.packageName, rect)
                }
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick(measuredRect) }
            .testTag("launcher_dock_${entry.packageName}"),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = entry.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),
            )
        } else {
            Icon(
                painter = painterResource(EdgeXIcons.Apps),
                contentDescription = entry.label,
                tint = Color.White,
                modifier = Modifier.size(26.dp),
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
            color = LauncherPillBg,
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
            fontSize = 12.sp,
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
    iconSize: Dp = 52.dp,
) {
    var measuredRect by remember(entry.packageName) { mutableStateOf<Rect?>(null) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onClick(measuredRect) },
            )
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .testTag("launcher_app_${entry.packageName}"),
    ) {
        Box(
            modifier = Modifier
                .size(iconSize)
                .onGloballyPositioned { coords ->
                    val rect = coords.toWindowRectOrNull() ?: return@onGloballyPositioned
                    measuredRect = rect
                    if (reportBounds) onReportBounds(entry.packageName, rect)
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
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 12.sp,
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
