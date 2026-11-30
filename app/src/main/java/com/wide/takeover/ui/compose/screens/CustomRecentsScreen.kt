package com.wide.takeover.ui.compose.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.wide.takeover.R
import com.wide.takeover.recents.RecentTaskItem
import com.wide.takeover.ui.CustomRecentsUiState
import com.wide.takeover.ui.RecentsViewMode
import com.wide.takeover.ui.compose.components.EdgeXIcons
import com.wide.takeover.ui.compose.theme.LocalEdgeXColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ObsidianBackdrop = Color(0xDB090C12)
private val ObsidianCard = Color(0xFF151B26)
private val ObsidianCardTop = Color(0xFF1C2433)
private val ObsidianSurfacePill = Color(0xCC1B2230)
private val ObsidianBorder = Color(0x29FFFFFF)

@Composable
fun CustomRecentsScreen(
    state: CustomRecentsUiState,
    onSwitchTask: (RecentTaskItem) -> Unit,
    onDismissTask: (RecentTaskItem) -> Unit,
    onClearAll: () -> Unit,
    onToggleViewMode: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    val colors = LocalEdgeXColors.current
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var triggeringClearAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

    val backdropAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(200),
        label = "recents_backdrop_alpha",
    )

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { state.tasks.size.coerceAtLeast(1) },
    )
    val dockListState = rememberLazyListState()

    LaunchedEffect(pagerState.currentPage, state.tasks.size) {
        if (state.tasks.isNotEmpty()) {
            val target = pagerState.currentPage.coerceIn(0, state.tasks.lastIndex)
            dockListState.animateScrollToItem(target)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = backdropAlpha }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        ObsidianBackdrop,
                        Color(0xE80D121B),
                        Color(0xF0090B10),
                    ),
                ),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        colors.accent.copy(alpha = 0.16f),
                        Color.Transparent,
                    ),
                    radius = 900f,
                ),
            )
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onDismiss() })
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            RecentsTopHud(
                taskCount = state.tasks.size,
                viewMode = state.viewMode,
                isClearing = triggeringClearAll || state.isClearingAll,
                onToggleViewMode = onToggleViewMode,
                onClearAll = {
                    if (state.tasks.isEmpty() || triggeringClearAll) return@RecentsTopHud
                    triggeringClearAll = true
                    scope.launch {
                        delay(220L)
                        onClearAll()
                    }
                },
                onExportDiagnostics = onExportDiagnostics,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (state.tasks.isEmpty()) {
                    EmptyRecentsView(onDone = onDismiss)
                } else {
                    AnimatedContent(
                        targetState = state.viewMode,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180)))
                                .togetherWith(fadeOut(tween(140)))
                        },
                        label = "recents_mode_transition",
                    ) { mode ->
                        when (mode) {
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

                                        DeckTaskCard(
                                            task = task,
                                            thumbnail = state.thumbnails[task.taskId],
                                            appIcon = state.icons[task.packageName],
                                            isFocused = absOffset < 0.35f,
                                            isClearing = triggeringClearAll || state.isClearingAll,
                                            clearOrder = abs(page - pagerState.currentPage),
                                            onSelect = { onSwitchTask(task) },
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

                            RecentsViewMode.GRID -> {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .widthIn(max = 720.dp),
                                ) {
                                    itemsIndexed(
                                        items = state.tasks,
                                        key = { _, item -> item.taskId },
                                    ) { index, task ->
                                        GridTaskCard(
                                            task = task,
                                            thumbnail = state.thumbnails[task.taskId],
                                            appIcon = state.icons[task.packageName],
                                            isClearing = triggeringClearAll || state.isClearingAll,
                                            clearOrder = index,
                                            onSelect = { onSwitchTask(task) },
                                            onDismissTask = { onDismissTask(task) },
                                            modifier = Modifier.animateItem(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.tasks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.recents_swipe_hint),
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }

            RecentsBottomDock(
                tasks = state.tasks,
                icons = state.icons,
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
                        onSwitchTask(task)
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun RecentsTopHud(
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
            .padding(horizontal = 20.dp, vertical = 12.dp)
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
            color = ObsidianSurfacePill,
            border = BorderStroke(1.dp, ObsidianBorder),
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
                    color = ObsidianSurfacePill,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("recents_view_mode_toggle"),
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
                        .testTag("recents_clear_all_button"),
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
                color = ObsidianSurfacePill,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("recents_export_diagnostics"),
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
private fun DeckTaskCard(
    task: RecentTaskItem,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
    isFocused: Boolean,
    isClearing: Boolean,
    clearOrder: Int,
    onSelect: () -> Unit,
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
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            offsetY.animateTo(
                                0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            )
                        }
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
            AppIconAvatar(icon = appIcon, size = 34.dp)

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
                    .testTag("recents_close_task_${task.taskId}"),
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

        val frameBorder = if (isFocused) {
            BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.78f))
        } else {
            BorderStroke(1.dp, ObsidianBorder)
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianCard,
            border = frameBorder,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .shadow(
                    elevation = if (isFocused) 24.dp else 8.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = colors.accent.copy(alpha = 0.35f),
                    spotColor = colors.accent.copy(alpha = 0.35f),
                )
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onSelect)
                .testTag("recents_task_card_${task.taskId}"),
        ) {
            TaskSnapshotBody(
                task = task,
                thumbnail = thumbnail,
                appIcon = appIcon,
            )
        }
    }
}

@Composable
private fun GridTaskCard(
    task: RecentTaskItem,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
    isClearing: Boolean,
    clearOrder: Int,
    onSelect: () -> Unit,
    onDismissTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalEdgeXColors.current
    val haptic = LocalHapticFeedback.current
    val offsetY = remember(task.taskId) { Animatable(0f) }

    LaunchedEffect(isClearing) {
        if (isClearing) {
            delay(clearOrder.coerceAtMost(6) * 28L)
            offsetY.animateTo(-500f, animationSpec = tween(180))
        }
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                translationY = offsetY.value
                alpha = if (isClearing) (1f + offsetY.value / 500f).coerceIn(0f, 1f) else 1f
            }
            .fillMaxWidth(),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ObsidianCard,
            border = BorderStroke(
                width = if (task.isCurrentTask) 1.5.dp else 1.dp,
                color = if (task.isCurrentTask) colors.accent.copy(alpha = 0.75f) else ObsidianBorder,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onSelect)
                .testTag("recents_grid_card_${task.taskId}"),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                TaskSnapshotBody(
                    task = task,
                    thumbnail = thumbnail,
                    appIcon = appIcon,
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDismissTask()
                        }
                        .testTag("recents_grid_close_${task.taskId}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xB8090C12),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(EdgeXIcons.Abort),
                                contentDescription = stringResource(R.string.recents_close_task_desc, task.label),
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            AppIconAvatar(icon = appIcon, size = 22.dp)
            Text(
                text = task.label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TaskSnapshotBody(
    task: RecentTaskItem,
    thumbnail: ImageBitmap?,
    appIcon: ImageBitmap?,
) {
    val colors = LocalEdgeXColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianCardTop, ObsidianCard),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = task.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.22f),
                                ObsidianCard,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    AppIconAvatar(icon = appIcon, size = 64.dp)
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
private fun RecentsBottomDock(
    tasks: List<RecentTaskItem>,
    icons: Map<String, ImageBitmap?>,
    activeIndex: Int,
    dockListState: androidx.compose.foundation.lazy.LazyListState,
    onSelectDockItem: (Int, RecentTaskItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = ObsidianSurfacePill,
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                if (tasks.isNotEmpty()) {
                    LazyRow(
                        state = dockListState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        itemsIndexed(
                            items = tasks,
                            key = { _, item -> item.taskId },
                        ) { index, task ->
                            val isActive = index == activeIndex
                            val iconSize by animateDpAsState(
                                targetValue = if (isActive) 40.dp else 32.dp,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "dock_icon_size",
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isActive) colors.accent.copy(alpha = 0.24f) else Color.Transparent,
                                    )
                                    .border(
                                        width = if (isActive) 1.5.dp else 0.dp,
                                        color = if (isActive) colors.accent else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable { onSelectDockItem(index, task) }
                                    .testTag("recents_dock_item_${task.taskId}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIconAvatar(icon = icons[task.packageName], size = iconSize)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(26.dp)
                            .background(ObsidianBorder),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss)
                        .testTag("recents_dismiss_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(EdgeXIcons.Back),
                        contentDescription = stringResource(R.string.recents_dismiss_desc),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppIconAvatar(
    icon: ImageBitmap?,
    size: androidx.compose.ui.unit.Dp,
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
private fun EmptyRecentsView(onDone: () -> Unit) {
    val colors = LocalEdgeXColors.current
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f),
    ) {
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
                color = ObsidianSurfacePill,
                border = BorderStroke(1.dp, ObsidianBorder),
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
                onClick = onDone,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("recents_empty_dismiss_button"),
            ) {
                Text(
                    text = stringResource(R.string.recents_done),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}
