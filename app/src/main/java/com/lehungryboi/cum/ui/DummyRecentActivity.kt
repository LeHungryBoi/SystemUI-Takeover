package com.lehungryboi.cum.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Static stand-in for Recents. It deliberately does not enumerate or control real tasks.
 */
class DummyRecentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(14, 17, 24)
        window.navigationBarColor = Color.rgb(14, 17, 24)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(Color.rgb(14, 17, 24))
        }

        val title = TextView(this).apply {
            text = "Recent"
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Prototype task switcher"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(28))
        }
        root.addView(subtitle)

        root.addView(recentCard("Browser", "Example page · just now", Color.rgb(51, 76, 115)))
        root.addView(recentCard("Settings", "System settings · 2 min ago", Color.rgb(76, 83, 101)))
        root.addView(recentCard("CuM", "Gesture prototype · current", Color.rgb(70, 91, 137)))

        val dismiss = Button(this).apply {
            text = "Dismiss"
            setOnClickListener { finish() }
        }
        val dismissParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(20)
        }
        root.addView(dismiss, dismissParams)

        setContentView(root)
    }

    private fun recentCard(label: String, detail: String, accent: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.rgb(34, 40, 53))
                cornerRadius = dp(18).toFloat()
            }
        }

        val appName = TextView(this).apply {
            text = label
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        val description = TextView(this).apply {
            text = detail
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(6), 0, 0)
        }

        val accentBar = TextView(this).apply {
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(64),
            ).apply {
                bottomMargin = dp(14)
            }
        }

        card.addView(accentBar)
        card.addView(appName)
        card.addView(description)

        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(14)
        }
        return card
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
