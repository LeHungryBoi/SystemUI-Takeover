package com.wide.takeover.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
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
        if (intent == null) return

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
        Log.i(
            "CustomRecents",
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
                Log.e("CustomRecents", "Cannot load snapshots: IRecentsSession Binder is missing")
                return@launch
            }
            for (task in tasks) {
                val thumbnail = try {
                    val buffer = boundSession.getTaskSnapshotBuffer(task.taskId)
                    if (buffer == null) {
                        Log.w("CustomRecents", "No snapshot HardwareBuffer for task ${task.taskId} (${task.packageName})")
                        null
                    } else {
                        try {
                            Log.d(
                                "CustomRecents",
                                "Received task ${task.taskId} buffer: ${buffer.width}x${buffer.height}, " +
                                    "format=${buffer.format}, usage=0x${buffer.usage.toString(16)}",
                            )
                            val bitmap = Bitmap.wrapHardwareBuffer(buffer, null)
                            if (bitmap == null) {
                                Log.e("CustomRecents", "Bitmap.wrapHardwareBuffer returned null for task ${task.taskId}")
                            }
                            bitmap?.asImageBitmap()
                        } finally {
                            buffer.close()
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(
                        "CustomRecents",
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
        packageManager: PackageManager,
        launchFallback: (Intent) -> Unit,
        onComplete: () -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val activeSession = session
            val switched = try {
                activeSession?.switchToTask(task.taskId) == true
            } catch (t: Throwable) {
                Log.e("CustomRecents", "Task ${task.taskId} switch Binder call failed", t)
                false
            }

            var completed = switched
            if (!switched) {
                Log.w("CustomRecents", "System task restore failed for ${task.taskId}; trying package launch fallback")
                val launchIntent = runCatching {
                    packageManager.getLaunchIntentForPackage(task.packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }.onFailure {
                    Log.e("CustomRecents", "Could not resolve launch intent for ${task.packageName}", it)
                }.getOrNull()

                if (launchIntent != null) {
                    completed = withContext(Dispatchers.Main) {
                        runCatching {
                            launchFallback(launchIntent)
                            true
                        }.onFailure {
                            Log.e("CustomRecents", "Package launch fallback failed for ${task.packageName}", it)
                        }.getOrDefault(false)
                    }
                }
            }

            withContext(Dispatchers.Main) {
                if (completed) {
                    onComplete()
                } else {
                    Log.e("CustomRecents", "Task ${task.taskId} could not be restored; keeping Recents open")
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
        val activeSession = session ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession.removeTask(task.taskId) }
        }
    }

    fun clearAllTasks(onComplete: () -> Unit) {
        if (_uiState.value.isClearingAll) return
        _uiState.update { it.copy(isClearingAll = true) }

        val activeSession = session
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeSession?.clearAllTasks() }
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(tasks = emptyList(), thumbnails = emptyMap(), isClearingAll = false) }
                onComplete()
            }
        }
    }
}
