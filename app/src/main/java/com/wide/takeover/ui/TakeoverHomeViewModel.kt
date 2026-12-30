package com.wide.takeover.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wide.takeover.IRecentsSession
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.HookConfigSnapshot
import com.wide.takeover.config.TakeoverSessionHolder
import com.wide.takeover.config.getConfigString
import com.wide.takeover.config.putConfig
import com.wide.takeover.diagnostics.RecentDiagnostics
import com.wide.takeover.hook.RecentTasksController
import com.wide.takeover.recents.RecentTaskItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class TakeoverHomeUiState(
    val dockItems: List<LauncherWorkspaceItem> = emptyList(),
    val workspacePages: List<List<LauncherWorkspaceItem>> = listOf(emptyList(), emptyList()),
    val workspaceColumns: Int = LauncherLayoutBackup.DEFAULT_COLUMNS,
    val allApps: List<LaunchableAppEntry> = emptyList(),
    val homePageIndex: Int = AppConfig.LAUNCHER_HOME_PAGE_DEFAULT,
    val searchQuery: String = "",
    val appIcons: Map<String, ImageBitmap?> = emptyMap(),
    val tasks: List<RecentTaskItem> = emptyList(),
    val thumbnails: Map<Int, ImageBitmap?> = emptyMap(),
    val viewMode: RecentsViewMode = RecentsViewMode.GRID,
    val isClearingAll: Boolean = false,
    val hasSession: Boolean = false,
)

class TakeoverHomeViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(TakeoverHomeUiState())
    val uiState: StateFlow<TakeoverHomeUiState> = _uiState.asStateFlow()

    private val iconBoundsMap = ConcurrentHashMap<String, Rect>()
    private val cardPreviewBoundsMap = ConcurrentHashMap<Int, Rect>()

    @Volatile
    private var firstRecentsCardBounds: Rect? = null

    private var cardBoundsPushJob: Job? = null

    private var appsLoaded = false
    @Volatile private var appsCatalogLoaded = false
    private var snapshotJob: Job? = null
    private var boundsPushJob: Job? = null
    private var sessionObserverJob: Job? = null
    private var appContext: Context? = null

    fun initialize(context: Context, intent: Intent?) {
        ensureSessionObserver()
        val applicationContext = context.applicationContext
        appContext = applicationContext
        val storedHome = context.getConfigString(
            AppConfig.LAUNCHER_HOME_PAGE_INDEX,
            AppConfig.LAUNCHER_HOME_PAGE_DEFAULT.toString(),
        ).toIntOrNull() ?: AppConfig.LAUNCHER_HOME_PAGE_DEFAULT
        _uiState.update { it.copy(homePageIndex = storedHome.coerceAtLeast(0)) }

        if (appsCatalogLoaded) {
            applyLauncherLayout(applicationContext)
        }

        if (!appsLoaded) {
            appsLoaded = true
            loadInstalledApps(applicationContext)
        }
        handleIntent(context, intent)
    }

    fun handleIntent(context: Context, intent: Intent?) {
        val binder = intent?.getBundleExtra(RecentTasksController.EXTRA_SESSION_BUNDLE)
            ?.getBinder(RecentTasksController.EXTRA_SESSION_BINDER)
        if (binder != null) {
            TakeoverSessionHolder.attachSessionBinder(binder)
        } else if (TakeoverSessionHolder.session.value?.asBinder()?.isBinderAlive != true) {
            context.sendBroadcast(Intent(HookConfigSnapshot.ACTION_REQUEST_HOME_SESSION))
        }

        val targetTaskId = intent?.getIntExtra(RecentTasksController.EXTRA_TARGET_TASK_ID, -1) ?: -1
        if (targetTaskId >= 0) {
            _uiState.update { current ->
                val idx = current.tasks.indexOfFirst { it.taskId == targetTaskId }
                if (idx > 0) {
                    val reordered = listOf(current.tasks[idx]) +
                        current.tasks.filterIndexed { i, _ -> i != idx }
                    current.copy(tasks = reordered.mapIndexed { i, t -> t.copy(isCurrentTask = i == 0) })
                } else {
                    current
                }
            }
        }

        val intentTasks = intent?.let(::extractTasksFromIntent)
        if (!intentTasks.isNullOrEmpty()) {
            applyTasks(intentTasks, TakeoverSessionHolder.session.value)
        } else {
            refreshTasks(forceRefresh = true)
        }
    }

    fun refreshTasks(forceRefresh: Boolean = true) {
        val activeSession = TakeoverSessionHolder.session.value
        if (activeSession == null || !activeSession.asBinder().isBinderAlive) return
        if (!forceRefresh && _uiState.value.tasks.isNotEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val tasks = runCatching { activeSession.refreshRecentTasks() }.getOrNull().orEmpty()
            applyTasks(tasks, activeSession)
        }
    }

    fun setHomePageIndex(context: Context, pageIndex: Int) {
        val safeIndex = LauncherPageAllocator.resolveHomePageIndex(
            storedIndex = pageIndex,
            pageCount = _uiState.value.workspacePages.size,
        )
        _uiState.update { it.copy(homePageIndex = safeIndex) }
        context.putConfig(AppConfig.LAUNCHER_HOME_PAGE_INDEX, safeIndex.toString())
        persistWorkspace(context)
    }

    fun pinApp(context: Context, entry: LaunchableAppEntry, pageIndex: Int) {
        val safePage = pageIndex.coerceIn(0, (_uiState.value.workspacePages.size - 1).coerceAtLeast(0))
        val assignments = readPinnedApps(context).toMutableMap()
        assignments[entry.packageName] = safePage
        writePinnedApps(context, assignments)
        val current = _uiState.value
        val nextPages = current.workspacePages.mapIndexed { index, items ->
            val withoutApp = items.mapNotNull { item ->
                when {
                    item.app?.packageName == entry.packageName -> null
                    item.folder != null -> {
                        val children = item.folder.apps.filterNot { it.packageName == entry.packageName }
                        if (children.isEmpty()) null else item.copy(folder = item.folder.copy(apps = children))
                    }
                    else -> item
                }
            }
            if (index == safePage) withoutApp + LauncherWorkspaceItem(
                id = "app:${entry.packageName}",
                app = entry,
            ) else withoutApp
        }
        _uiState.update { current ->
            current.copy(
                workspacePages = nextPages,
                dockItems = removeAppFromDock(current.dockItems, entry.packageName),
            )
        }
        persistWorkspace(context)
    }

    fun unpinApp(context: Context, packageName: String) {
        val assignments = readPinnedApps(context).toMutableMap()
        assignments.remove(packageName)
        writePinnedApps(context, assignments)
        _uiState.update { current ->
            current.copy(
                workspacePages = current.workspacePages.map { page ->
                    page.mapNotNull { item ->
                        when {
                            item.app?.packageName == packageName -> null
                            item.folder != null -> {
                                val children = item.folder.apps.filterNot { it.packageName == packageName }
                                if (children.isEmpty()) null else item.copy(folder = item.folder.copy(apps = children))
                            }
                            else -> item
                        }
                    }
                },
                dockItems = removeAppFromDock(current.dockItems, packageName),
            )
        }
        appContext?.let(::persistWorkspace)
    }

    private fun removeAppFromDock(
        items: List<LauncherWorkspaceItem>,
        packageName: String,
    ): List<LauncherWorkspaceItem> = items.mapNotNull { item ->
        when {
            item.app?.packageName == packageName -> null
            item.folder != null -> {
                val children = item.folder.apps.filterNot { it.packageName == packageName }
                if (children.isEmpty()) null else item.copy(folder = item.folder.copy(apps = children))
            }
            else -> item
        }
    }

    fun clearIconBounds() {
        iconBoundsMap.clear()
        scheduleBoundsPush()
    }

    fun moveWorkspaceItem(context: Context, fromPage: Int, fromIndex: Int, toPage: Int, toIndex: Int) {
        val current = _uiState.value
        val fromList = current.workspacePages.getOrNull(fromPage) ?: return
        if (fromIndex !in fromList.indices || toPage !in current.workspacePages.indices) return
        if (toPage == fromPage && toIndex == fromIndex) return
        val item = fromList[fromIndex]
        val pages = current.workspacePages.map { it.toMutableList() }.toMutableList()
        pages[fromPage].removeAt(fromIndex)
        val target = pages[toPage]
        if (toPage == fromPage && toIndex.coerceIn(0, target.size) == fromIndex) return
        target.add(toIndex.coerceIn(0, target.size), item)
        _uiState.update { it.copy(workspacePages = pages) }
        persistWorkspace(context)
    }

    fun moveDockItem(context: Context, fromIndex: Int, toIndex: Int) {
        val current = _uiState.value
        if (fromIndex !in current.dockItems.indices || toIndex !in current.dockItems.indices) return
        if (fromIndex == toIndex) return
        val dock = current.dockItems.toMutableList()
        val item = dock.removeAt(fromIndex)
        dock.add(toIndex.coerceIn(0, dock.size), item)
        _uiState.update { it.copy(dockItems = dock) }
        persistWorkspace(context)
    }

    fun moveItemToDock(context: Context, fromPage: Int, fromIndex: Int, toDockIndex: Int) {
        val current = _uiState.value
        if (current.dockItems.size >= MAX_DOCK_ITEMS) return
        val fromList = current.workspacePages.getOrNull(fromPage) ?: return
        if (fromIndex !in fromList.indices) return
        val item = fromList[fromIndex]
        val pages = current.workspacePages.map { it.toMutableList() }
        pages[fromPage].removeAt(fromIndex)
        val dock = current.dockItems.toMutableList()
        dock.add(toDockIndex.coerceIn(0, dock.size), item)
        _uiState.update { it.copy(workspacePages = pages, dockItems = dock) }
        persistWorkspace(context)
    }

    fun moveDockItemToPage(context: Context, fromDockIndex: Int, toPage: Int, toIndex: Int) {
        val current = _uiState.value
        if (fromDockIndex !in current.dockItems.indices) return
        if (toPage !in current.workspacePages.indices) return
        val item = current.dockItems[fromDockIndex]
        val dock = current.dockItems.toMutableList()
        dock.removeAt(fromDockIndex)
        val pages = current.workspacePages.map { it.toMutableList() }
        pages[toPage].add(toIndex.coerceIn(0, pages[toPage].size), item)
        _uiState.update { it.copy(dockItems = dock, workspacePages = pages) }
        persistWorkspace(context)
    }

    private fun readPinnedApps(context: Context): Map<String, Int> =
        context.getConfigString(AppConfig.LAUNCHER_PINNED_APPS)
            .split(';')
            .mapNotNull { token ->
                val separator = token.lastIndexOf('@')
                if (separator <= 0) return@mapNotNull null
                val packageName = token.substring(0, separator)
                val pageIndex = token.substring(separator + 1).toIntOrNull()
                if (packageName.isBlank() || pageIndex == null || pageIndex < 0) null
                else packageName to pageIndex
            }
            .toMap()

    private fun writePinnedApps(context: Context, assignments: Map<String, Int>) {
        val serialized = assignments.entries
            .sortedBy { it.key }
            .joinToString(";") { "${it.key}@${it.value}" }
        context.putConfig(AppConfig.LAUNCHER_PINNED_APPS, serialized)
    }

    private fun resolveTargetPageCount(context: Context): Int {
        val raw = LauncherLayoutBackup.readRaw(context) ?: return DEFAULT_WORKSPACE_PAGES
        return runCatching {
            org.json.JSONObject(raw).optInt("pageCount", DEFAULT_WORKSPACE_PAGES).coerceIn(DEFAULT_WORKSPACE_PAGES, 7)
        }.getOrDefault(DEFAULT_WORKSPACE_PAGES)
    }

    private fun defaultSeededLayout(apps: List<LaunchableAppEntry>, homeIndex: Int): LauncherLayoutSnapshot {
        val sorted = apps.sortedBy { it.label.lowercase() }
        fun toItems(list: List<LaunchableAppEntry>) =
            list.map { LauncherWorkspaceItem(id = "app:${it.packageName}", app = it) }
        val pool = sorted.drop(DOCK_DEFAULT_COUNT)
        val safeHome = homeIndex.coerceIn(0, DEFAULT_WORKSPACE_PAGES - 1)
        val pages = List(DEFAULT_WORKSPACE_PAGES) { pageIndex ->
            val chunkIndex = (pageIndex - safeHome + DEFAULT_WORKSPACE_PAGES) % DEFAULT_WORKSPACE_PAGES
            val slice = pool.drop(chunkIndex * DEFAULT_PAGE_CAPACITY).take(DEFAULT_PAGE_CAPACITY)
            if (slice.isNotEmpty()) toItems(slice) else toItems(sorted.take(DEFAULT_PAGE_CAPACITY))
        }
        return LauncherLayoutSnapshot(
            pageCount = DEFAULT_WORKSPACE_PAGES,
            homePageIndex = safeHome,
            pages = pages,
            columns = LauncherLayoutBackup.DEFAULT_COLUMNS,
            dockItems = toItems(sorted.take(DOCK_DEFAULT_COUNT)),
        )
    }

    private fun applyLauncherLayout(context: Context, pageCount: Int = resolveTargetPageCount(context)) {
        if (!appsCatalogLoaded) return
        val current = _uiState.value
        val stored = LauncherLayoutBackup.readRaw(context)
        val layout = if (!stored.isNullOrBlank()) {
            runCatching {
                LauncherLayoutBackup.decode(
                    raw = stored,
                    installedApps = current.allApps,
                    targetPageCount = pageCount,
                ).layout
            }.getOrNull()
        } else {
            null
        }
        val seedFlagKey = "launcher_default_seeded_v2"
        val storedIsEmpty = layout?.let { l ->
            l.pages.all { p -> p.none { it.app != null || it.folder != null } } &&
                l.dockItems.none { it.app != null || it.folder != null }
        } ?: false
        val shouldSeed = layout == null ||
            (storedIsEmpty && context.getConfigString(seedFlagKey, "false") != "true")
        val resolved = if (shouldSeed && current.allApps.isNotEmpty()) {
            defaultSeededLayout(current.allApps, current.homePageIndex).also {
                context.putConfig(seedFlagKey, "true")
            }
        } else {
            layout ?: defaultSeededLayout(current.allApps, current.homePageIndex)
        }
        _uiState.update {
            it.copy(
                dockItems = resolved.dockItems,
                workspacePages = resolved.pages,
                workspaceColumns = resolved.columns,
                homePageIndex = resolved.homePageIndex,
            )
        }
        if (current.homePageIndex != resolved.homePageIndex) {
            context.putConfig(AppConfig.LAUNCHER_HOME_PAGE_INDEX, resolved.homePageIndex.toString())
        }
        val storedJson = stored?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { org.json.JSONObject(raw) }.getOrNull()
        }
        val storedPageCount = storedJson?.optInt("pageCount", resolved.pageCount) ?: resolved.pageCount
        val storedHomePage = storedJson?.optInt("homePageIndex", resolved.homePageIndex)
            ?: resolved.homePageIndex
        val storedColumns = storedJson?.optInt("columns", resolved.columns) ?: resolved.columns
        val storedLayoutNeedsNormalization = storedJson == null || shouldSeed ||
            resolved.pageCount != storedPageCount ||
            resolved.homePageIndex != storedHomePage ||
            resolved.columns != storedColumns
        if (storedLayoutNeedsNormalization) persistWorkspace(context)
    }

    fun reloadLauncherLayout(context: Context) {
        applyLauncherLayout(context.applicationContext)
    }

    fun exportLauncherLayoutBackup(): String =
        LauncherLayoutBackup.encode(currentWorkspaceSnapshot())

    fun restoreLauncherLayoutBackup(context: Context, raw: String): LauncherLayoutRestoreResult {
        val result = LauncherLayoutBackup.decode(
            raw = raw,
            installedApps = _uiState.value.allApps,
            targetPageCount = _uiState.value.workspacePages.size.coerceIn(1, 7),
        )
        _uiState.update {
            it.copy(
                workspacePages = result.layout.pages,
                workspaceColumns = result.layout.columns,
                dockItems = result.layout.dockItems,
                homePageIndex = result.layout.homePageIndex,
            )
        }
        context.putConfig(AppConfig.LAUNCHER_HOME_PAGE_INDEX, result.layout.homePageIndex.toString())
        persistWorkspace(context)
        return result
    }

    private fun currentWorkspaceSnapshot(): LauncherLayoutSnapshot {
        val state = _uiState.value
        return LauncherLayoutSnapshot(
            pageCount = state.workspacePages.size.coerceIn(1, 7),
            homePageIndex = state.homePageIndex.coerceIn(0, (state.workspacePages.size - 1).coerceAtLeast(0)),
            pages = state.workspacePages,
            columns = state.workspaceColumns,
            dockItems = state.dockItems,
        )
    }

    private fun persistWorkspace(context: Context) {
        LauncherLayoutBackup.save(context, currentWorkspaceSnapshot())
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleViewMode() {
        _uiState.update { current ->
            current.copy(
                viewMode = if (current.viewMode == RecentsViewMode.GRID) {
                    RecentsViewMode.DECK
                } else {
                    RecentsViewMode.GRID
                },
            )
        }
    }

    fun reportIconBounds(packageName: String, rect: Rect) {
        if (rect.isEmpty) return
        val existing = iconBoundsMap[packageName]
        if (existing == rect) return
        iconBoundsMap[packageName] = Rect(rect)
        scheduleBoundsPush()
    }

    fun reportFirstRecentsCardBounds(rect: Rect?) {
        if (rect == null || rect.isEmpty) return
        if (firstRecentsCardBounds == rect) return
        firstRecentsCardBounds = Rect(rect)
        scheduleBoundsPush()
    }

    fun launchApp(
        context: Context,
        entry: LaunchableAppEntry,
        sourceBounds: Rect?,
        onLaunched: () -> Unit = {},
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val activeSession = TakeoverSessionHolder.session.value
            val launchedViaHook = if (activeSession != null && activeSession.asBinder().isBinderAlive) {
                runCatching { activeSession.launchAppWithBounds(entry.packageName, sourceBounds) }
                    .getOrDefault(false)
            } else {
                false
            }

            withContext(Dispatchers.Main) {
                if (!launchedViaHook) {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(entry.packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    }
                    if (launchIntent != null) {
                        runCatching { context.startActivity(launchIntent) }
                    }
                }
                onLaunched()
            }
        }
    }

    fun reportRecentsCardPreviewBounds(taskId: Int, rect: Rect) {
        if (rect.isEmpty) return
        if (cardPreviewBoundsMap[taskId] == rect) return
        cardPreviewBoundsMap[taskId] = Rect(rect)
        scheduleCardBoundsPush()
    }

    fun reportHomeMode(mode: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val activeSession = TakeoverSessionHolder.session.value ?: return@launch
            runCatching { activeSession.reportHomeMode(mode) }
        }
    }

    private fun scheduleCardBoundsPush() {
        cardBoundsPushJob?.cancel()
        cardBoundsPushJob = viewModelScope.launch(Dispatchers.IO) {
            delay(32L)
            val activeSession = TakeoverSessionHolder.session.value ?: return@launch
            if (!activeSession.asBinder().isBinderAlive) return@launch
            val bundle = Bundle().apply {
                cardPreviewBoundsMap.forEach { (taskId, rect) -> putParcelable("card_$taskId", Rect(rect)) }
            }
            runCatching { activeSession.updateRecentsCardBounds(bundle) }
        }
    }

    fun switchToTask(
        task: RecentTaskItem,
        sourceBounds: Rect?,
        onComplete: () -> Unit,
        onFailure: () -> Unit = {},
    ) {
        val effectiveBounds = sourceBounds ?: cardPreviewBoundsMap[task.taskId]
        android.util.Log.i(
            "TakeoverRecents",
            "switchToTask task=${task.taskId} pkg=${task.packageName} sourceBounds=$sourceBounds " +
                "fallbackBounds=${cardPreviewBoundsMap[task.taskId]} effective=$effectiveBounds",
        )
        viewModelScope.launch(Dispatchers.IO) {
            val activeSession = TakeoverSessionHolder.session.value
            val switched = if (activeSession != null && activeSession.asBinder().isBinderAlive) {
                runCatching { activeSession.switchToTaskWithBounds(task.taskId, effectiveBounds) }
                    .getOrDefault(false)
            } else {
                false
            }
            withContext(Dispatchers.Main) {
                if (switched) {
                    onComplete()
                } else {
                    onFailure()
                }
            }
        }
    }

    fun dismissTask(task: RecentTaskItem) {
        _uiState.update { current ->
            current.copy(
                tasks = current.tasks.filterNot { it.taskId == task.taskId },
                thumbnails = current.thumbnails - task.taskId,
            )
        }
        val activeSession = TakeoverSessionHolder.session.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession.removeTask(task.taskId) }
        }
    }

    fun clearAllTasks(onComplete: () -> Unit) {
        if (_uiState.value.isClearingAll) return
        _uiState.update { it.copy(isClearingAll = true) }
        val activeSession = TakeoverSessionHolder.session.value
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession?.clearAllTasks() }
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(tasks = emptyList(), thumbnails = emptyMap(), isClearingAll = false) }
                onComplete()
            }
        }
    }

    fun createDiagnosticsReport(context: Context): String {
        RecentDiagnostics.info("User requested diagnostics export from Unified Home")
        val backendReport = runCatching {
            TakeoverSessionHolder.session.value?.getDiagnosticsReport()
                ?: "No active IRecentsSession Binder is available."
        }.getOrElse { t ->
            "Binder diagnostics request failed: ${t.javaClass.name}: ${t.message}"
        }
        return RecentDiagnostics.buildReport(context, backendReport)
    }

    private fun ensureSessionObserver() {
        if (sessionObserverJob != null) return
        sessionObserverJob = viewModelScope.launch {
            TakeoverSessionHolder.session.collectLatest { session ->
                _uiState.update { it.copy(hasSession = session != null) }
                if (session != null && session.asBinder().isBinderAlive) {
                    scheduleBoundsPush()
                    scheduleCardBoundsPush()
                    withContext(Dispatchers.IO) {
                        val tasks = runCatching { session.refreshRecentTasks() }.getOrNull().orEmpty()
                        applyTasks(tasks, session)
                    }
                }
            }
        }
    }

    private fun scheduleBoundsPush() {
        boundsPushJob?.cancel()
        boundsPushJob = viewModelScope.launch(Dispatchers.IO) {
            delay(80L)
            val activeSession = TakeoverSessionHolder.session.value ?: return@launch
            if (!activeSession.asBinder().isBinderAlive) return@launch
            val bundle = Bundle().apply {
                iconBoundsMap.forEach { (pkg, rect) -> putParcelable(pkg, Rect(rect)) }
            }
            runCatching {
                activeSession.updateHomeLayoutBounds(bundle, firstRecentsCardBounds)
            }
        }
    }

    private fun loadInstalledApps(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = context.packageManager
            val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(queryIntent, 0)

            val entries = ArrayList<LaunchableAppEntry>(resolved.size)
            val seenPackages = HashSet<String>()
            for (info in resolved) {
                val act = info.activityInfo ?: continue
                val pkg = act.packageName ?: continue
                if (!seenPackages.add(pkg)) continue
                val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                entries.add(
                    LaunchableAppEntry(
                        packageName = pkg,
                        activityName = act.name.orEmpty(),
                        label = label,
                    ),
                )
            }

            _uiState.update { current ->
                current.copy(
                    allApps = entries.sortedBy { it.label.lowercase() },
                )
            }
            appsCatalogLoaded = true
            appContext?.let { context -> applyLauncherLayout(context) }

            val icons = HashMap<String, ImageBitmap?>(entries.size)
            for (entry in entries) {
                icons[entry.packageName] = loadIconBitmap(pm, entry.packageName)
            }
            _uiState.update { current ->
                current.copy(appIcons = current.appIcons + icons)
            }
        }
    }

    private fun applyTasks(tasks: List<RecentTaskItem>, activeSession: IRecentsSession?) {
        _uiState.update { current ->
            current.copy(
                tasks = tasks,
                hasSession = activeSession != null,
                isClearingAll = false,
            )
        }
        snapshotJob?.cancel()
        if (tasks.isEmpty() || activeSession == null) return

        snapshotJob = viewModelScope.launch(Dispatchers.IO) {
            val pmIcons = HashMap<String, ImageBitmap?>()
            for (task in tasks) {
                if (_uiState.value.appIcons[task.packageName] == null && !pmIcons.containsKey(task.packageName)) {
                    // ViewModel has no direct context here unless passed; rely on already-loaded launcher icons
                    // or keep null placeholder cleanly.
                }
                val bmp = fetchTaskThumbnail(activeSession, task.taskId)
                _uiState.update { current ->
                    current.copy(thumbnails = current.thumbnails + (task.taskId to bmp))
                }
            }
        }
    }

    private fun fetchTaskThumbnail(session: IRecentsSession, taskId: Int): ImageBitmap? {
        return try {
            val bytes = runCatching { session.getTaskSnapshotBytes(taskId) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            } else {
                val buffer = session.getTaskSnapshotBuffer(taskId) ?: return null
                var hwBitmap: Bitmap? = null
                try {
                    hwBitmap = Bitmap.wrapHardwareBuffer(buffer, null)
                    hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)?.asImageBitmap()
                } finally {
                    runCatching { hwBitmap?.recycle() }
                    buffer.close()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadIconBitmap(pm: PackageManager, packageName: String): ImageBitmap? =
        runCatching {
            pm.getApplicationIcon(packageName).toBitmap(width = 128, height = 128).asImageBitmap()
        }.getOrNull()

    private companion object {
        const val DEFAULT_WORKSPACE_PAGES = 3
        const val DOCK_DEFAULT_COUNT = 4
        const val DEFAULT_PAGE_CAPACITY = 12
        const val MAX_DOCK_ITEMS = 5
    }

    private fun extractTasksFromIntent(intent: Intent): List<RecentTaskItem>? {
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(
                RecentTasksController.EXTRA_TASKS,
                RecentTaskItem::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(RecentTasksController.EXTRA_TASKS)
        }
        return list?.takeIf { it.isNotEmpty() }
    }
}
