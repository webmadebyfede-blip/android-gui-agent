package com.example.guiagent

import android.graphics.PointF
import kotlin.math.hypot

/**
 * Bremst wiederholte Fehlklicks: Bleibt der Bildschirm nach [maxFailures] Aktionen an
 * (ungefähr) derselben Stelle unverändert, wird dieser Bereich für [cooldownSteps] Schritte gesperrt.
 */
class ClickGuard(
    private val radiusPx: Float,
    private val maxFailures: Int,
    private val cooldownSteps: Int
) {
    private class Spot(val x: Float, val y: Float) {
        var failures = 0
        var blockedUntil = -1
    }

    private val spots = ArrayList<Spot>()
    private var step = 0

    fun nextStep() {
        step++
    }

    fun isBlocked(a: AgentAction): Boolean {
        val p = anchor(a) ?: return false
        return spots.any { it.blockedUntil > step && dist(it, p) < radiusPx }
    }

    fun record(a: AgentAction, changed: Boolean) {
        val p = anchor(a) ?: return
        if (changed) {
            // Fortschritt: unbewiesene Fehlzähler und abgelaufene Sperren verwerfen, aktive Sperren bleiben
            spots.removeAll { it.blockedUntil <= step }
            return
        }
        val spot = spots.firstOrNull { it.blockedUntil <= step && dist(it, p) < radiusPx }
            ?: Spot(p.x, p.y).also { spots.add(it) }
        spot.failures++
        if (spot.failures >= maxFailures) spot.blockedUntil = step + cooldownSteps
        if (spots.size > 64) spots.removeAt(0)
    }

    /** Gesperrte Bereiche in relativen Koordinaten (0..1000) für den Modell-Prompt. */
    fun blockedAreas(w: Int, h: Int): List<String> =
        spots.filter { it.blockedUntil > step }
            .map { "x≈${(it.x * 1000f / w).toInt()}, y≈${(it.y * 1000f / h).toInt()}" }

    private fun anchor(a: AgentAction): PointF? = when (a) {
        is AgentAction.Tap -> PointF(a.x, a.y)
        is AgentAction.Swipe -> PointF(a.x1, a.y1)
        else -> null
    }

    private fun dist(s: Spot, p: PointF) = hypot(s.x - p.x, s.y - p.y)
}
