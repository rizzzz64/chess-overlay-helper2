package com.chessoverlay.helper

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var overlayStatus: TextView
    private lateinit var accessibilityStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (16 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }

        overlayStatus = TextView(this)
        accessibilityStatus = TextView(this)
        content.addView(overlayStatus)
        content.addView(Button(this).apply {
            setText(R.string.overlay_settings)
            setOnClickListener {
                openSettings(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.fromParts("package", packageName, null)
                    )
                )
            }
        })
        content.addView(accessibilityStatus)
        content.addView(Button(this).apply {
            setText(R.string.accessibility_settings)
            setOnClickListener { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        val scroll = ScrollView(this).apply {
            addView(content)
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                view.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
                insets.consumeSystemWindowInsets()
            }
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        overlayStatus.text = getString(
            R.string.overlay_status,
            statusText(Settings.canDrawOverlays(this))
        )
        val service = ComponentName(this, MoveAccessibilityService::class.java)
        val manager = getSystemService(AccessibilityManager::class.java)
        val enabled = manager
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { entry ->
                val info = entry.resolveInfo.serviceInfo
                ComponentName(info.packageName, info.name) == service
            }
        accessibilityStatus.text = getString(R.string.accessibility_status, statusText(enabled))
    }

    private fun statusText(enabled: Boolean): String =
        getString(if (enabled) R.string.enabled else R.string.disabled)

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
