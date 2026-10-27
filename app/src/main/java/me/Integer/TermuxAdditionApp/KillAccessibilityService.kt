package me.Integer.TermuxAdditionApp

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class KillAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val rootNode = rootInActiveWindow ?: return
            
            // 1. Look for "Force stop" button (text depends on system locale, but IDs are somewhat stable)
            // We search by text as a fallback
            val forceStopNodes = rootNode.findAccessibilityNodeInfosByText("Force stop")
            for (node in forceStopNodes) {
                if (node.isClickable && node.isEnabled) {
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }

            // 2. Look for "OK" or "Force stop" in the confirmation dialog
            val okNodes = rootNode.findAccessibilityNodeInfosByText("OK")
            for (node in okNodes) {
                if (node.isClickable) {
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }
        }
    }

    override fun onInterrupt() {}

    companion object {
        var isRunning = false
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
    }
}
