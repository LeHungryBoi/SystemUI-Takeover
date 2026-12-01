package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wide.takeover.R
import com.wide.takeover.ui.LaunchableAppEntry
import com.wide.takeover.ui.TakeoverHomeUiState
import com.wide.takeover.ui.compose.components.EdgeXIcons
import kotlin.math.abs

@Composable
internal fun LauncherAppDrawer(
    state: TakeoverHomeUiState,
    currentPage: Int,
    onLaunchApp: (LaunchableAppEntry, Rect?) -> Unit,
    onPinApp: (LaunchableAppEntry, Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onReportIconBounds: (String, Rect) -> Unit,
    onOpenBackup: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f)),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(min = 360.dp, max = 680.dp),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shadowElevation = 20.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.launcher_drawer_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.launcher_drawer_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.TextButton(onClick = onOpenBackup) {
                        Text(stringResource(R.string.launcher_backup_button), fontSize = 12.sp)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Settings),
                            contentDescription = stringResource(R.string.launcher_open_settings),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(EdgeXIcons.Abort),
                            contentDescription = stringResource(R.string.compose_back),
                        )
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.hint_search_apps)) },
                )
                val visibleApps = remember(state.allApps, state.searchQuery) {
                    val query = state.searchQuery.trim().lowercase()
                    if (query.isEmpty()) state.allApps else state.allApps.filter { entry ->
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
                        Text(
                            text = stringResource(R.string.compose_no_matching_apps),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 76.dp),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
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
    var measuredRect by remember(entry.packageName) { androidx.compose.runtime.mutableStateOf<Rect?>(null) }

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
                .size(54.dp)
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
                        .clip(RoundedCornerShape(16.dp)),
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(entry.label.take(1).uppercase(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text(
            text = entry.label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

