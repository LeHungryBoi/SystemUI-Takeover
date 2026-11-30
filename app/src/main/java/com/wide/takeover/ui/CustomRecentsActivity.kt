package com.wide.takeover.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowInsetsControllerCompat
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.getConfigString
import com.wide.takeover.ui.compose.screens.CustomRecentsScreen
import com.wide.takeover.ui.compose.theme.EdgeXAccent
import com.wide.takeover.ui.compose.theme.EdgeXTheme

class CustomRecentsActivity : ComponentActivity() {

    private val viewModel: CustomRecentsViewModel by viewModels()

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
                            packageManager = packageManager,
                            launchFallback = { startActivity(it) },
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

    @Suppress("DEPRECATION")
    private fun finishAndNoAnim() {
        finish()
        overridePendingTransition(0, 0)
    }
}
