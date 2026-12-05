package com.chessoverlay.helper

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class MoveAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
