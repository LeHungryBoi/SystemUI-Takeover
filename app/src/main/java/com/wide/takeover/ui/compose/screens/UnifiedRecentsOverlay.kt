package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.wide.takeover.R
import com.wide.takeover.recents.RecentTaskItem
import com.wide.takeover.recents.RecentsGridSpec
import com.wide.takeover.recents.RecentsMotion
import com.wide.takeover.ui.RecentsViewMode
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.components.EdgeXIcons
import com.wide.takeover.ui.compose.theme.LocalEdgeXColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val UnifiedCardBg = Color(0xFF151B26)
private val UnifiedCardTopBg = Color(0xFF1C2433)
private val UnifiedPillBg = Color(0xCC1B2230)
private val UnifiedBorder = Color(0x29FFFFFF)
private val DefaultCardVisual = RecentsMotion.CardVisual(1f, 1f, 0f, 1f)

@Composable
fun UnifiedRecentsOverlay(
    state: TakeoverHomeUiState,
    onSwitchTask: (RecentTaskItem, Rect?) -> Unit,
    onDismissTask: (RecentTaskItem) -> Unit,
    onClearAll: () -> Unit,
    onToggleViewMode: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onReturnToLauncher: () -> Unit,
    onReportFirstCardBounds: (Rect?) -> Unit,
    onScrubDownDelta: (Float) -> Unit,
    onScrubDownRelease: () -> Unit,
    modifier: Modifier = Modifier,
    onReportCardPreviewBounds: (Int, Rect) -> Unit = { _, _ -> },
    cardVisualProvider: (Int, Int) -> RecentsMotion.CardVisual = { _, _ -> DefaultCardVisual },
    chromeAlpha: Float = 1f,
) {
    val colors = LocalEdgeXColors.current
    val scope = rememberCoroutineScope()
    var triggeringClearAll by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { state.tasks.size.coerceAtLeast(1) },
    )
    val dockListState = rememberLazyListState()

    LaunchedEffect(state.tasks.size) {
        if (state.tasks.isEmpty()) {
            triggeringClearAll = false
        }
    }

    LaunchedEffect(pagerState.currentPage, state.tasks.size) {
        if (state.tasks.isNotEmpty()) {
            dockListState.animateScrollToItem(pagerState.currentPage.coerceIn(0, state.tasks.lastIndex))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onReturnToLauncher() })
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount > 0f) {
                            change.consume()
                            onScrubDownDelta(dragAmount)
                        }
                    },
                    onDragEnd = { onScrubDownRelease() },
                    onDragCancel = { onScrubDownRelease() },
                )
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Box(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha }) {
                UnifiedRecentsHud(
                    taskCount = state.tasks.size,
                    viewMode = state.viewMode,
                    isClearing = triggeringClearAll || state.isClearingAll,
                    onToggleViewMode = onToggleViewMode,
                    onClearAll = {
                        if (state.tasks.isEmpty() || triggeringClearAll) return@UnifiedRecentsHud
                        triggeringClearAll = true
                        scope.launch {
                            delay(200L)
                            onClearAll()
                        }
                    },
                    onExportDiagnostics = onExportDiagnostics,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (state.tasks.isEmpty()) {
                    UnifiedEmptyRecents(onReturnToLauncher = onReturnToLauncher)
                } else {
                    AnimatedContent(
                        targetState = state.viewMode,
                        transitionSpec = {
                            (
                                slideInVertically(
                                    initialOffsetY = { fullHeight -> fullHeight / 7 },
                                    animationSpec = tween(240),
                                ) + scaleIn(initialScale = 0.94f, animationSpec = tween(240))
                            ).togetherWith(
                                slideOutVertically(
                                    targetOffsetY = { fullHeight -> -fullHeight / 7 },
                                    animationSpec = tween(190),
                                ) + scaleOut(targetScale = 0.96f, animationSpec = tween(190)),
                            )
                        },
                        label = "unified_recents_mode",
                    ) { mode ->
                        when (mode) {
                            RecentsViewMode.GRID -> {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .widthIn(max = 720.dp),
                                ) {
                                    val density = LocalDensity.current
                                    val cellHeight = with(density) {
                                        RecentsGridSpec.cellHeightPx(maxHeight.toPx(), density.density).toDp()
                                    }
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(RecentsGridSpec.COLUMNS),
                                        contentPadding = PaddingValues(
                                            horizontal = RecentsGridSpec.HORIZONTAL_PADDING_DP.dp,
                                            vertical = RecentsGridSpec.VERTICAL_PADDING_DP.dp,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(RecentsGridSpec.HORIZONTAL_GAP_DP.dp),
                                        verticalArrangement = Arrangement.spacedBy(RecentsGridSpec.VERTICAL_GAP_DP.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        itemsIndexed(
                                            items = state.tasks,
                                            key = { _, item -> item.taskId },
                                        ) { index, task ->
                                            UnifiedGridTaskCard(
                                                task = task,
                                                visual = cardVisualProvider(index, task.taskId),
                                                thumbnail = state.thumbnails[task.taskId],
                                                appIcon = state.appIcons[task.packageName],
                                                isFirstCard = index == 0,
                                                isClearing = triggeringClearAll || state.isClearingAll,
                                                clearOrder = index,
                                                onReportFirstCardBounds = onReportFirstCardBounds,
                                                onReportCardPreviewBounds = onReportCardPreviewBounds,
                                                onSelect = { rect -> onSwitchTask(task, rect) },
                                                onDismissTask = { onDismissTask(task) },
                                                modifier = Modifier.height(cellHeight),
                                            )
                                        }
                                    }
                                }
                            }

                            RecentsViewMode.DECK -> {
                                BoxWithConstraints(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val horizontalPadding = ((maxWidth - 270.dp) / 2f).coerceAtLeast(36.dp)
                                    val cardMaxHeight = (maxHeight - 24.dp).coerceIn(280.dp, 540.dp)
                                    HorizontalPager(
                                        state = pagerState,
                                        contentPadding = PaddingValues(horizontal = horizontalPadding),
                                        pageSpacing = 12.dp,
                                        beyondViewportPageCount = 2,
                                        modifier = Modifier.fillMaxSize(),
                                    ) { page ->
                                        val task = state.tasks.getOrNull(page) ?: return@HorizontalPager
                                        val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                        val absOffset = abs(pageOffset).coerceIn(0f, 1.4f)
                                        val depthScale = lerp(1f, 0.86f, absOffset.coerceAtMost(1f))
                                        val depthAlpha = lerp(1f, 0.56f, absOffset.coerceAtMost(1f))
                                        val tiltY = (-pageOffset * 10f).coerceIn(-14f, 14f)

                                        UnifiedDeckTaskCard(
                                            task = task,
                                            thumbnail = state.thumbnails[task.taskId],
                                            appIcon = state.appIcons[task.packageName],
                                            isFocused = absOffset < 0.35f,
                                            isFirstCard = page == 0,
                                            isClearing = triggeringClearAll || state.isClearingAll,
                                            clearOrder = abs(page - pagerState.currentPage),
                                            onReportFirstCardBounds = onReportFirstCardBounds,
                                            onSelect = { rect -> onSwitchTask(task, rect) },
                                            onDismissTask = { onDismissTask(task) },
                                            modifier = Modifier
                                                .zIndex(1f - absOffset)
                                                .fillMaxWidth()
                                                .heightIn(max = cardMaxHeight)
                                                .graphicsLayer {
                                                    scaleX = depthScale
                                                    scaleY = depthScale
                                                    alpha = depthAlpha
                                                    rotationY = tiltY
                                                    cameraDistance = 14f * density
                                                },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha }) {
                UnifiedRecentsBottomDock(
                    tasks = state.tasks,
                    icons = state.appIcons,
                    activeIndex = pagerState.currentPage.coerceIn(0, (state.tasks.size - 1).coerceAtLeast(0)),
                    dockListState = dockListState,
                    onSelectDockItem = { index, task ->
                        if (state.viewMode == RecentsViewMode.DECK) {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    page = index,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                        } else {
                            onSwitchTask(task, null)
                        }
                    },
                    onReturnToLauncher = onReturnToLauncher,
                )
            }
        }
    }
}

@Composable
private fun UnifiedRecentsHud(
    taskCount: Int,
    viewMode: RecentsViewMode,
    isClearing: Boolean,
    onToggleViewMode: () -> Unit,
    onClearAll: () -> Unit,
    onExportDiagnostics: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            shape = CircleShape,
            color = UnifiedPillBg,
            border = BorderStroke(1.dp, UnifiedBorder),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (taskCount > 0) colors.accent else Color.White.copy(alpha = 0.35f)),
                )
                Text(
                    text = stringResource(R.string.recents_active_count, taskCount),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (taskCount > 0) {
                Surface(
                    onClick = onToggleViewMode,
                    shape = CircleShape,
                    color = UnifiedPillBg,
                    border = BorderStroke(1.dp, UnifiedBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("unified_recents_view_mode_toggle"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (viewMode == RecentsViewMode.DECK) EdgeXIcons.Apps else EdgeXIcons.CustomRecents,
                            ),
                            contentDescription = stringResource(
                                if (viewMode == RecentsViewMode.DECK) R.string.recents_mode_grid else R.string.recents_mode_deck,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                if (viewMode == RecentsViewMode.DECK) R.string.recents_mode_grid else R.string.recents_mode_deck,
                            ),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Surface(
                    onClick = onClearAll,
                    enabled = !isClearing,
                    shape = CircleShape,
                    color = colors.accent.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("unified_recents_clear_all"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            painter = painterResource(EdgeXIcons.ClearBackground),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.recents_clear_all),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Surface(
                onClick = onExportDiagnostics,
                shape = CircleShape,
                color = UnifiedPillBg,
                border = BorderStroke(1.dp, UnifiedBorder),
                modifier = Modifier
                    .size(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("unified_recents_diagnostics"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(EdgeXIcons.Info),
                        contentDescription = stringResource(R.string.recents_export_diagnostics),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedGridTaskCard(
    task: RecentTaskItem,
    visual: RecentsMotion.CardVisual,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
    isFirstCard: Boolean,
    isClearing: Boolean,
    clearOrder: Int,
    onReportFirstCardBounds: (Rect?) -> Unit,
    onReportCardPreviewBounds: (Int, Rect) -> Unit,
    onSelect: (Rect?) -> Unit,
    onDismissTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalEdgeXColors.current
    val haptic = LocalHapticFeedback.current
    val densityPx = LocalDensity.current.density
    val offsetY = remember(task.taskId) { Animatable(0f) }
    var cardBounds by remember(task.taskId) { mutableStateOf<Rect?>(null) }

    LaunchedEffect(isClearing) {
        if (isClearing) {
            delay(clearOrder.coerceAtMost(6) * 26L)
            offsetY.animateTo(-500f, animationSpec = tween(180))
        }
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                translationY = offsetY.value + visual.translationYDp * densityPx
                scaleX = visual.scale
                scaleY = visual.scale
                alpha = if (isClearing) (1f + offsetY.value / 500f).coerceIn(0f, 1f) else 1f
            }
            .fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(RecentsGridSpec.CARD_HEADER_HEIGHT_DP.dp)
                .graphicsLayer { alpha = (visual.alpha * visual.headerAlpha).coerceIn(0f, 1f) }
                .padding(horizontal = 6.dp),
        ) {
            UnifiedAppIconAvatar(icon = appIcon, size = 18.dp)
            Text(
                text = task.label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDismissTask()
                    }
                    .testTag("unified_grid_close_${task.taskId}"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(EdgeXIcons.Abort),
                    contentDescription = stringResource(R.string.recents_close_task_desc, task.label),
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = UnifiedCardBg,
            border = BorderStroke(
                width = if (task.isCurrentTask) 1.5.dp else 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (task.isCurrentTask) 0.62f else 0.30f),
                        colors.accent.copy(alpha = if (task.isCurrentTask) 0.64f else 0.20f),
                        Color.White.copy(alpha = 0.08f),
                    ),
                ),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .graphicsLayer { alpha = visual.alpha.coerceIn(0f, 1f) }
                .shadow(
                    elevation = if (task.isCurrentTask) 14.dp else 8.dp,
                    shape = RoundedCornerShape(14.dp),
                    ambientColor = colors.accent.copy(alpha = 0.14f),
                    spotColor = Color.Black.copy(alpha = 0.45f),
                )
                .onGloballyPositioned { coords ->
                    val rect = coords.toWindowRectOrNull() ?: return@onGloballyPositioned
                    cardBounds = rect
                    if (isFirstCard) {
                        onReportFirstCardBounds(rect)
                    }
                    onReportCardPreviewBounds(task.taskId, rect)
                }
                .clip(RoundedCornerShape(14.dp))
                .clickable { onSelect(cardBounds) }
                .testTag("unified_grid_card_${task.taskId}"),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                UnifiedTaskSnapshotBody(task = task, thumbnail = thumbnail, appIcon = appIcon)
            }
        }
    }
}

@Composable
private fun UnifiedDeckTaskCard(
    task: RecentTaskItem,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
    isFocused: Boolean,
    isFirstCard: Boolean,
    isClearing: Boolean,
    clearOrder: Int,
    onReportFirstCardBounds: (Rect?) -> Unit,
    onSelect: (Rect?) -> Unit,
    onDismissTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalEdgeXColors.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val flyOutOffsetPx = with(density) { -760.dp.toPx() }
    val offsetY = remember(task.taskId) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var cardBounds by remember(task.taskId) { mutableStateOf<Rect?>(null) }

    LaunchedEffect(isClearing) {
        if (isClearing) {
            delay(clearOrder.coerceAtMost(4) * 35L)
            offsetY.animateTo(flyOutOffsetPx, animationSpec = tween(190))
        }
    }

    val dragProgress = ((-offsetY.value) / dismissThresholdPx).coerceIn(0f, 1.3f)
    val dragScale = lerp(1f, 0.88f, dragProgress.coerceAtMost(1f))
    val dragAlpha = lerp(1f, 0.2f, ((dragProgress - 0.35f) / 0.95f).coerceIn(0f, 1f))
    val dragRotationX = (offsetY.value / 45f).coerceIn(-12f, 4f)

    Column(
        modifier = modifier
            .graphicsLayer {
                translationY = offsetY.value
                scaleX = dragScale
                scaleY = dragScale
                alpha = dragAlpha
                rotationX = dragRotationX
            }
            .pointerInput(task.taskId) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            val current = offsetY.value
                            val factor = if (dragAmount > 0 && current >= 0f) 0.25f else 1f
                            val next = (current + dragAmount * factor).coerceAtMost(with(density) { 48.dp.toPx() })
                            offsetY.snapTo(next)
                        }
                    },
                    onDragEnd = {
                        scope.launch {
                            if (offsetY.value < -dismissThresholdPx) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                offsetY.animateTo(flyOutOffsetPx, animationSpec = tween(170))
                                onDismissTask()
                            } else {
                                offsetY.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch { offsetY.animateTo(0f) }
                    },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnifiedAppIconAvatar(icon = appIcon, size = 34.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.label,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (task.isCurrentTask) {
                    Text(
                        text = stringResource(R.string.recents_current_badge),
                        color = colors.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch {
                            offsetY.animateTo(flyOutOffsetPx, animationSpec = tween(170))
                            onDismissTask()
                        }
                    }
                    .testTag("unified_deck_close_${task.taskId}"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Abort),
                            contentDescription = stringResource(R.string.recents_close_task_desc, task.label),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = UnifiedCardBg,
            border = if (isFocused) {
                BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.78f))
            } else {
                BorderStroke(1.dp, UnifiedBorder)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .shadow(
                    elevation = if (isFocused) 24.dp else 8.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = colors.accent.copy(alpha = 0.35f),
                    spotColor = colors.accent.copy(alpha = 0.35f),
                )
                .onGloballyPositioned { coords ->
                    val rect = coords.toWindowRectOrNull() ?: return@onGloballyPositioned
                    cardBounds = rect
                    if (isFirstCard) {
                        onReportFirstCardBounds(rect)
                    }
                }
                .clip(RoundedCornerShape(24.dp))
                .clickable { onSelect(cardBounds) }
                .testTag("unified_deck_card_${task.taskId}"),
        ) {
            UnifiedTaskSnapshotBody(task = task, thumbnail = thumbnail, appIcon = appIcon)
        }
    }
}

@Composable
private fun UnifiedTaskSnapshotBody(
    task: RecentTaskItem,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
) {
    val colors = LocalEdgeXColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(UnifiedCardTopBg, UnifiedCardBg))),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = task.label,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(colors.accent.copy(alpha = 0.22f), UnifiedCardBg),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    UnifiedAppIconAvatar(icon = appIcon, size = 60.dp)
                    Text(
                        text = task.label,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedRecentsBottomDock(
    tasks: List<RecentTaskItem>,
    icons: Map<String, ImageBitmap?>,
    activeIndex: Int,
    dockListState: androidx.compose.foundation.lazy.LazyListState,
    onSelectDockItem: (Int, RecentTaskItem) -> Unit,
    onReturnToLauncher: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = UnifiedPillBg,
            border = BorderStroke(1.dp, UnifiedBorder),
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                if (tasks.isNotEmpty()) {
                    LazyRow(
                        state = dockListState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        itemsIndexed(tasks, key = { _, item -> item.taskId }) { index, task ->
                            val isActive = index == activeIndex
                            val iconSize by animateDpAsState(
                                targetValue = if (isActive) 36.dp else 30.dp,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "unified_dock_icon_size",
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (isActive) colors.accent.copy(alpha = 0.24f) else Color.Transparent)
                                    .border(
                                        width = if (isActive) 1.5.dp else 0.dp,
                                        color = if (isActive) colors.accent else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable { onSelectDockItem(index, task) }
                                    .testTag("unified_recents_dock_${task.taskId}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                UnifiedAppIconAvatar(icon = icons[task.packageName], size = iconSize)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(26.dp)
                            .background(UnifiedBorder),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onReturnToLauncher)
                        .testTag("unified_recents_home_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(EdgeXIcons.Home),
                        contentDescription = stringResource(R.string.launcher_return_home),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedAppIconAvatar(
    icon: ImageBitmap?,
    size: Dp,
) {
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f)),
        )
    } else {
        Surface(
            shape = RoundedCornerShape(size * 0.28f),
            color = Color.White.copy(alpha = 0.14f),
            modifier = Modifier.size(size),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(EdgeXIcons.Apps),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(size * 0.55f),
                )
            }
        }
    }
}

@Composable
private fun UnifiedEmptyRecents(onReturnToLauncher: () -> Unit) {
    val colors = LocalEdgeXColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .padding(32.dp)
            .widthIn(max = 360.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Surface(
            shape = CircleShape,
            color = UnifiedPillBg,
            border = BorderStroke(1.dp, UnifiedBorder),
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(EdgeXIcons.CustomRecents),
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.recents_empty_title),
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.recents_empty_subtitle),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = onReturnToLauncher,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("unified_empty_home_button"),
        ) {
            Text(
                text = stringResource(R.string.launcher_return_home),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}
