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
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.wide.takeover.R
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.getConfigString
import com.wide.takeover.ui.compose.screens.CustomRecentsScreen
import com.wide.takeover.ui.compose.theme.EdgeXAccent
import com.wide.takeover.ui.compose.theme.EdgeXTheme

class CustomRecentsActivity : ComponentActivity() {

    private val viewModel: CustomRecentsViewModel by viewModels()
    private var pendingDiagnosticsReport: String? = null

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
                        this@CustomRecentsActivity,
                        R.string.recents_export_success,
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(
                        this@CustomRecentsActivity,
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

        viewModel.loadFromIntent(intent, packageManager)

        setContent {
            val accent = EdgeXAccent.fromId(getConfigString(AppConfig.UI_ACCENT, EdgeXAccent.Default.id))
            val uiState by viewModel.uiState.collectAsState()

            EdgeXTheme(darkTheme = true, accent = accent) {
                CustomRecentsScreen(
                    state = uiState,
                    onSwitchTask = { task ->
                        viewModel.switchToTask(
                            task = task,
                            onComplete = { finishAndNoAnim() },
                        )
                    },
                    onDismissTask = { task ->
                        viewModel.dismissTask(task)
                    },
                    onClearAll = {
                        viewModel.clearAllTasks(onComplete = { finishAndNoAnim() })
                    },
                    onToggleViewMode = { viewModel.toggleViewMode() },
                    onExportDiagnostics = { exportDiagnostics() },
                    onDismiss = { finishAndNoAnim() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.loadFromIntent(intent, packageManager)
    }

    private fun exportDiagnostics() {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                viewModel.createDiagnosticsReport(this@CustomRecentsActivity)
            }
            pendingDiagnosticsReport = report
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            createDiagnosticsDocument.launch("Takeover-Recent-Diagnostics-$timestamp.txt")
        }
    }

    @Suppress("DEPRECATION")
    private fun finishAndNoAnim() {
        finish()
        overridePendingTransition(0, 0)
    }
}
