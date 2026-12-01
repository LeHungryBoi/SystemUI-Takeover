package com.wide.takeover.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.wide.takeover.hook.RecentTasksController

/**
 * Legacy gesture-action entry point. The home scene now owns the launcher,
 * gesture destination, and Recents surface in one Activity.
 */
class DummyTakeoverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        forwardToHomeScene(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forwardToHomeScene(intent)
    }

    private fun forwardToHomeScene(source: Intent?) {
        val homeIntent = Intent(source ?: Intent())
            .setClass(this, TakeoverHomeActivity::class.java)
            .putExtra(RecentTasksController.EXTRA_HOME_MODE, RecentTasksController.MODE_LAUNCHER)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        startActivity(homeIntent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
