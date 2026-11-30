package com.wide.takeover.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.wide.takeover.diagnostics.RecentDiagnostics
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wide.takeover.IRecentsSession
import com.wide.takeover.hook.RecentTasksController
import com.wide.takeover.recents.RecentTaskItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RecentsViewMode {
    DECK,
    GRID,
}

data class CustomRecentsUiState(
    val tasks: List<RecentTaskItem> = emptyList(),
    val thumbnails: Map<Int, ImageBitmap?> = emptyMap(),
    val icons: Map<String, ImageBitmap?> = emptyMap(),
    val viewMode: RecentsViewMode = RecentsViewMode.DECK,
    val isClearingAll: Boolean = false,
    val hasSession: Boolean = false,
)

class CustomRecentsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CustomRecentsUiState())
    val uiState: StateFlow<CustomRecentsUiState> = _uiState.asStateFlow()

    @Volatile
    private var session: IRecentsSession? = null
    private var loadJob: Job? = null

    fun loadFromIntent(intent: Intent?, packageManager: PackageManager) {
        loadJob?.cancel()
        if (intent == null) {
            RecentDiagnostics.warning("loadFromIntent received a null Intent")
            return
        }
        RecentDiagnostics.beginSession()

        val tasks: List<RecentTaskItem> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(
                RecentTasksController.EXTRA_TASKS,
                RecentTaskItem::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(RecentTasksController.EXTRA_TASKS)
        }.orEmpty()

        val binder = intent.getBundleExtra(RecentTasksController.EXTRA_SESSION_BUNDLE)
            ?.getBinder(RecentTasksController.EXTRA_SESSION_BINDER)
        val activeSession = binder?.let { IRecentsSession.Stub.asInterface(it) }
        session = activeSession
        RecentDiagnostics.info(
            "Loaded ${tasks.size} task(s); sessionBinderPresent=${binder != null}; " +
                "sessionAlive=${binder?.isBinderAlive == true}; uid=${android.os.Process.myUid()}",
        )

        _uiState.value = CustomRecentsUiState(
            tasks = tasks,
            thumbnails = emptyMap(),
            icons = emptyMap(),
            viewMode = _uiState.value.viewMode,
            isClearingAll = false,
            hasSession = activeSession != null,
        )

        if (tasks.isEmpty()) return

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val distinctPackages = tasks.map { it.packageName }.distinct()
            for (pkg in distinctPackages) {
                val iconBitmap = runCatching {
                    val drawable = packageManager.getApplicationIcon(pkg)
                    drawable.toBitmap(width = 128, height = 128).asImageBitmap()
                }.getOrNull()
                _uiState.update { current ->
                    current.copy(icons = current.icons + (pkg to iconBitmap))
                }
            }

            val boundSession = activeSession ?: run {
                RecentDiagnostics.error("Cannot load snapshots: IRecentsSession Binder is missing")
                return@launch
            }
            for (task in tasks) {
                val thumbnail = try {
                    val bytes = runCatching { boundSession.getTaskSnapshotBytes(task.taskId) }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (decoded != null) {
                            RecentDiagnostics.debug(
                                "Decoded task ${task.taskId} snapshot bytes: ${decoded.width}x${decoded.height}, ${bytes.size}B",
                            )
                            decoded.asImageBitmap()
                        } else {
                            RecentDiagnostics.error("BitmapFactory.decodeByteArray returned null for task ${task.taskId}")
                            null
                        }
                    } else {
                        val buffer = boundSession.getTaskSnapshotBuffer(task.taskId)
                        if (buffer == null) {
                            RecentDiagnostics.warning("No snapshot available for task ${task.taskId} (${task.packageName})")
                            null
                        } else {
                            var hwBitmap: Bitmap? = null
                            try {
                                RecentDiagnostics.debug(
                                    "Received fallback HardwareBuffer for task ${task.taskId}: " +
                                        "${buffer.width}x${buffer.height}, format=${buffer.format}, " +
                                        "usage=0x${buffer.usage.toString(16)}",
                                )
                                hwBitmap = Bitmap.wrapHardwareBuffer(buffer, null)
                                val argb = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                if (argb == null) {
                                    RecentDiagnostics.error("HardwareBuffer conversion returned null for task ${task.taskId}")
                                }
                                argb?.asImageBitmap()
                            } finally {
                                runCatching { hwBitmap?.recycle() }
                                buffer.close()
                            }
                        }
                    }
                } catch (t: Throwable) {
                    RecentDiagnostics.error(
                        "Snapshot conversion failed for task ${task.taskId} (${task.packageName})",
                        t,
                    )
                    null
                }

                _uiState.update { current ->
                    current.copy(thumbnails = current.thumbnails + (task.taskId to thumbnail))
                }
            }
        }
    }

    fun createDiagnosticsReport(context: android.content.Context): String {
        RecentDiagnostics.info("User requested a diagnostics export")
        val backendReport = try {
            val activeSession = session
            if (activeSession == null) {
                "No active IRecentsSession Binder is available."
            } else {
                activeSession.getDiagnosticsReport()
            }
        } catch (t: Throwable) {
            RecentDiagnostics.error("Could not fetch system_server diagnostics over Binder", t)
            "Binder diagnostics request failed: ${t.javaClass.name}: ${t.message}"
        }
        return RecentDiagnostics.buildReport(context, backendReport)
    }

    fun toggleViewMode() {
        _uiState.update { current ->
            current.copy(
                viewMode = if (current.viewMode == RecentsViewMode.DECK) {
                    RecentsViewMode.GRID
                } else {
                    RecentsViewMode.DECK
                },
            )
        }
    }

    fun switchToTask(
        task: RecentTaskItem,
        onComplete: () -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val switched = try {
                session?.switchToTask(task.taskId) == true
            } catch (t: Throwable) {
                RecentDiagnostics.error("Task ${task.taskId} switch Binder call failed", t)
                false
            }

            withContext(Dispatchers.Main) {
                if (switched) {
                    onComplete()
                } else {
                    // Do not launch the package's launcher activity here. That creates a new
                    // app entry point instead of restoring the selected Recent Task and masks
                    // failures in the privileged task-switching backend.
                    RecentDiagnostics.error("Task ${task.taskId} could not be restored; keeping Recents open")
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
        val activeSession = session ?: run {
            RecentDiagnostics.warning("Cannot dismiss task ${task.taskId}: session Binder is missing")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession.removeTask(task.taskId) }
                .onFailure { RecentDiagnostics.error("removeTask(${task.taskId}) Binder call failed", it) }
        }
    }

    fun clearAllTasks(onComplete: () -> Unit) {
        if (_uiState.value.isClearingAll) return
        _uiState.update { it.copy(isClearingAll = true) }

        val activeSession = session
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession?.clearAllTasks() }
                .onFailure { RecentDiagnostics.error("clearAllTasks Binder call failed", it) }
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(tasks = emptyList(), thumbnails = emptyMap(), isClearingAll = false) }
                onComplete()
            }
        }
    }
}
