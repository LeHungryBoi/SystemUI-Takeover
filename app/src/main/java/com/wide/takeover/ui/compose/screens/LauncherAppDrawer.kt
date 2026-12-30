package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wide.takeover.ui.LaunchableAppEntry
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.components.EdgeXIcons
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun LauncherAppDrawer(
    state: TakeoverHomeUiState,
    currentPage: Int,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var sheetOffsetPx by remember { mutableFloatStateOf(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }

    fun dismissThresholdPx(): Float =
        (sheetHeightPx * 0.22f).coerceAtLeast(with(density) { 96.dp.toPx() })

    fun settleSheet(velocityY: Float) {
        if (dismissing) return
        val shouldDismiss = sheetOffsetPx > dismissThresholdPx() ||
            velocityY > with(density) { 900.dp.toPx() }
        scope.launch {
            if (shouldDismiss) {
                dismissing = true
                animate(
                    initialValue = sheetOffsetPx,
                    targetValue = sheetHeightPx.coerceAtLeast(1f),
                    animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing),
                ) { value, _ -> sheetOffsetPx = value }
                onDismiss()
            } else {
                animate(
                    initialValue = sheetOffsetPx,
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ) { value, _ -> sheetOffsetPx = value }
            }
        }
    }

    // Launcher3/Lawnchair-style drawer dismissal: once the app grid is scrolled to the top,
    // a downward drag anywhere on the sheet pulls the sheet down with the finger.
    val drawerScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.Drag || dismissing) return Offset.Zero
                if (available.y < 0f && sheetOffsetPx > 0f) {
                    val previous = sheetOffsetPx
                    sheetOffsetPx = (previous + available.y).coerceAtLeast(0f)
                    return Offset(0f, sheetOffsetPx - previous)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.Drag || dismissing) return Offset.Zero
                if (available.y <= 0f) return Offset.Zero
                if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
                    return Offset.Zero
                }
                val previous = sheetOffsetPx
                val max = sheetHeightPx.coerceAtLeast(1f)
                sheetOffsetPx = (previous + available.y).coerceIn(0f, max)
                return Offset(0f, sheetOffsetPx - previous)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!dismissing && (sheetOffsetPx > 0f || available.y > 0f)) {
                    settleSheet(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    val dragProgress = (sheetOffsetPx / sheetHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f * (1f - dragProgress)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .onGloballyPositioned { coordinates ->
                    sheetHeightPx = coordinates.size.height.toFloat()
                }
                .graphicsLayer { translationY = sheetOffsetPx },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = Color(0xFF141B29),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.28f)),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .draggable(
                            state = rememberDraggableState { delta ->
                                if (!dismissing) {
                                    sheetOffsetPx = (sheetOffsetPx + delta)
                                        .coerceIn(0f, sheetHeightPx.coerceAtLeast(1f))
                                }
                            },
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity -> settleSheet(velocity) },
                        ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0x14FFFFFF))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            cursorBrush = SolidColor(Color(0xFF5CC8FF)),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (state.searchQuery.isEmpty()) {
                                        Text(
                                            text = "搜索应用",
                                            color = Color.White.copy(alpha = 0.5f),
                                            fontSize = 14.sp,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }
                    IconButton(onClick = onOpenWallpaperSettings) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Wallpaper),
                            contentDescription = "壁纸",
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Settings),
                            contentDescription = "设置",
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Abort),
                            contentDescription = "关闭",
                            tint = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }

                val visibleApps = remember(state.allApps, state.searchQuery) {
                    val query = state.searchQuery.trim().lowercase()
                    val base = state.allApps.sortedBy { it.label.lowercase() }
                    if (query.isEmpty()) base else base.filter { entry ->
                        entry.label.lowercase().contains(query) ||
                            entry.packageName.lowercase().contains(query)
                    }
                }
                if (visibleApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "无匹配应用", color = Color.White.copy(alpha = 0.6f))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        state = gridState,
                        userScrollEnabled = true,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .nestedScroll(drawerScrollConnection),
                    ) {
                        items(visibleApps, key = { it.packageName }) { entry ->
                            DrawerAppTile(
                                entry = entry,
                                icon = state.appIcons[entry.packageName],
                                currentPage = currentPage,
                                onLaunch = { onLaunchApp(entry, it) },
                                onPin = { onPinApp(entry, currentPage) },
                                onReportBounds = { onReportIconBounds(entry.packageName, it) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerAppTile(
    entry: LaunchableAppEntry,
    icon: ImageBitmap?,
    currentPage: Int,
    onLaunch: (Rect?) -> Unit,
    onPin: () -> Unit,
    onReportBounds: (Rect) -> Unit,
) {
    val density = LocalDensity.current
    var dragDistanceY by remember(entry.packageName) { mutableFloatStateOf(0f) }
    var measuredRect by remember(entry.packageName) { mutableStateOf<Rect?>(null) }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onLaunch(measuredRect) }
            .pointerInput(entry.packageName, currentPage) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dragDistanceY = 0f },
                    onDrag = { change, amount ->
                        change.consume()
                        dragDistanceY += amount.y
                    },
                    onDragEnd = {
                        if (dragDistanceY < -with(density) { 68.dp.toPx() }) onPin()
                        dragDistanceY = 0f
                    },
                    onDragCancel = { dragDistanceY = 0f },
                )
            }
            .graphicsLayer {
                translationY = dragDistanceY.coerceAtMost(0f) * 0.45f
                val lifted = (abs(dragDistanceY) / with(density) { 120.dp.toPx() }).coerceIn(0f, 1f)
                scaleX = 1f + lifted * 0.08f
                scaleY = 1f + lifted * 0.08f
            }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .onGloballyPositioned { coordinates ->
                    coordinates.toWindowRectOrNull()?.let {
                        measuredRect = it
                        onReportBounds(it)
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
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp)),
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.12f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            entry.label.take(1).uppercase(),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Text(
            text = entry.label,
            fontSize = 12.sp,
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
