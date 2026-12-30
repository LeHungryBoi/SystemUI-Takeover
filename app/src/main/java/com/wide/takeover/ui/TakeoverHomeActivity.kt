package com.wide.takeover.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.wide.takeover.R
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.getConfigString
import com.wide.takeover.hook.RecentTasksController
import com.wide.takeover.recents.RecentsMotion
import com.wide.takeover.ui.compose.screens.HomeSceneSignal
import com.wide.takeover.ui.compose.screens.TakeoverHomeScreen
import com.wide.takeover.ui.compose.theme.EdgeXAccent
import com.wide.takeover.ui.compose.theme.EdgeXTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TakeoverHomeActivity : ComponentActivity() {

    private val viewModel: TakeoverHomeViewModel by viewModels()
    private val modeSignal = mutableStateOf(
        HomeSceneSignal(RecentTasksController.MODE_LAUNCHER, RecentsMotion.ROUTE_NONE, -1, 0L),
    )
    private val signalSeq = mutableLongStateOf(0L)
    private var pendingDiagnosticsReport: String? = null

    private val launcherBackupScreen =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                viewModel.reloadLauncherLayout(this)
            }
        }


    private val createDiagnosticsDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val report = pendingDiagnosticsReport
            pendingDiagnosticsReport = null
            if (uri == null || report == null) return@registerForActivityResult

            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val output = contentResolver.openOutputStream(uri, "wt")
                            ?: error("Could not open the selected document for writing")
                        output.use { it.write(report.toByteArray(Charsets.UTF_8)) }
                    }
                }
                result.onSuccess {
                    Toast.makeText(
                        this@TakeoverHomeActivity,
                        R.string.recents_export_success,
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(
                        this@TakeoverHomeActivity,
                        getString(R.string.recents_export_failed, it.message ?: it.javaClass.simpleName),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        viewModel.initialize(this, intent)
        emitModeFromIntent(intent)
        com.wide.takeover.service.GestureModeNotificationManager.sync(this)

        setContent {
            val accent = EdgeXAccent.fromId(getConfigString(AppConfig.UI_ACCENT, EdgeXAccent.Default.id))
            val uiState by viewModel.uiState.collectAsState()

            EdgeXTheme(darkTheme = true, accent = accent) {
                TakeoverHomeScreen(
                    state = uiState,
                    modeSignal = modeSignal.value,
                    onLaunchApp = { entry, rect ->
                        viewModel.launchApp(this@TakeoverHomeActivity, entry, rect)
                    },
                    onSwitchTask = { task, rect, onResult ->
                        viewModel.switchToTask(
                            task = task,
                            sourceBounds = rect,
                            onComplete = {
                                viewModel.refreshTasks(forceRefresh = true)
                                onResult(true)
                            },
                            onFailure = { onResult(false) },
                        )
                    },
                    onDismissTask = { task -> viewModel.dismissTask(task) },
                    onClearAll = { viewModel.clearAllTasks(onComplete = {}) },
                    onToggleViewMode = { viewModel.toggleViewMode() },
                    onSetHomePage = { pageIdx ->
                        viewModel.setHomePageIndex(this@TakeoverHomeActivity, pageIdx)
                        Toast.makeText(
                            this@TakeoverHomeActivity,
                            getString(R.string.launcher_home_page_updated, pageIdx + 1),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onUpdateSearchQuery = { query -> viewModel.updateSearchQuery(query) },
                    onRefreshTasks = { viewModel.refreshTasks(forceRefresh = true) },
                    onExportDiagnostics = { exportDiagnostics() },
                    onOpenSettings = {
                        // EdgeX's own settings remain separate from wallpaper controls.
                        startActivity(
                            Intent(this@TakeoverHomeActivity, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            },
                        )
                    },
                    onOpenLayoutBackup = {
                        launcherBackupScreen.launch(
                            Intent(this@TakeoverHomeActivity, LauncherBackupActivity::class.java),
                        )
                    },
                    onOpenWallpaperSettings = {
                        startActivity(
                            Intent(this@TakeoverHomeActivity, com.example.MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    onPinApp = { entry, pageIndex ->
                        viewModel.pinApp(this@TakeoverHomeActivity, entry, pageIndex)
                    },
                    onClearIconBounds = { viewModel.clearIconBounds() },
                    onReportIconBounds = { pkg, rect -> viewModel.reportIconBounds(pkg, rect) },
                    onReportFirstRecentsCardBounds = { rect -> viewModel.reportFirstRecentsCardBounds(rect) },
                    onReportCardPreviewBounds = { taskId, rect -> viewModel.reportRecentsCardPreviewBounds(taskId, rect) },
                    onReportHomeMode = { mode -> viewModel.reportHomeMode(mode) },
                    onMoveWorkspaceItem = { fromPage, fromIndex, toPage, toIndex ->
                        viewModel.moveWorkspaceItem(this@TakeoverHomeActivity, fromPage, fromIndex, toPage, toIndex)
                    },
                    onMoveDockItem = { fromIndex, toIndex ->
                        viewModel.moveDockItem(this@TakeoverHomeActivity, fromIndex, toIndex)
                    },
                    onMoveItemToDock = { fromPage, fromIndex, toDockIndex ->
                        viewModel.moveItemToDock(this@TakeoverHomeActivity, fromPage, fromIndex, toDockIndex)
                    },
                    onMoveDockItemToPage = { fromDockIndex, toPage, toIndex ->
                        viewModel.moveDockItemToPage(this@TakeoverHomeActivity, fromDockIndex, toPage, toIndex)
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(this, intent)
        emitModeFromIntent(intent)
    }

    private fun emitModeFromIntent(intent: Intent?) {
        val mode = intent?.getIntExtra(
            RecentTasksController.EXTRA_HOME_MODE,
            RecentTasksController.MODE_LAUNCHER,
        ) ?: RecentTasksController.MODE_LAUNCHER
        val defaultRoute = if (mode == RecentTasksController.MODE_RECENTS) {
            RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
        } else {
            RecentsMotion.ROUTE_NONE
        }
        val route = intent?.getIntExtra(RecentTasksController.EXTRA_TRANSITION_ROUTE, defaultRoute)
            ?: defaultRoute
        val targetTaskId = intent?.getIntExtra(RecentTasksController.EXTRA_TARGET_TASK_ID, -1) ?: -1
        signalSeq.longValue += 1L
        modeSignal.value = HomeSceneSignal(mode, route, targetTaskId, signalSeq.longValue)
    }

    private fun exportDiagnostics() {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                viewModel.createDiagnosticsReport(this@TakeoverHomeActivity)
            }
            pendingDiagnosticsReport = report
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            createDiagnosticsDocument.launch("Takeover-Recent-Diagnostics-$timestamp.txt")
        }
    }
}
