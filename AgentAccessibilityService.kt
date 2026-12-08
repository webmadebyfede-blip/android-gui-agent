package com.example.guiagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    /** Tippt kurz auf (x, y). Nur im Zustand RUNNING; sonst false und keine Geste. */
    suspend fun tap(x: Float, y: Float): Boolean =
        perform(Path().apply { moveTo(x, y) }, 50L)

    /** Wischt von (x1, y1) nach (x2, y2). Nur im Zustand RUNNING. */
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean =
        perform(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, durationMs.coerceIn(100L, 1500L))

    private suspend fun perform(path: Path, durationMs: Long): Boolean {
        if (!AgentController.running) return false
        return suspendCancellableCoroutine { cont ->
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
                .build()
            val callback = object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }
            val dispatched = AgentController.running && dispatchGesture(gesture, callback, null)
            if (!dispatched && cont.isActive) cont.resume(false)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        AgentController.pause("Accessibility unterbrochen")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AgentController.terminate("Accessibility-Dienst beendet")
        instance = null
        return super.onUnbind(intent)
    }
}
