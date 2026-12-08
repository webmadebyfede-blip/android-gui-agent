package com.example.guiagent

import android.graphics.Bitmap
import android.graphics.Rect
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Aktionen in BILDSCHIRM-PIXELN (nach dem Parsen aus den relativen 0..1000-Koordinaten des Modells). */
sealed class AgentAction {
    data class Tap(val x: Float, val y: Float, val reason: String = "") : AgentAction()
    data class Swipe(
        val x1: Float, val y1: Float, val x2: Float, val y2: Float,
        val durationMs: Long = 300, val reason: String = ""
    ) : AgentAction()
    data class Wait(val millis: Long, val reason: String = "") : AgentAction()
    data class Done(val reason: String = "") : AgentAction()
    data class Invalid(val why: String) : AgentAction()

    /** Beschreibung in relativen Koordinaten (0..1000), so wie das Modell sie benutzt. */
    fun describe(w: Int, h: Int): String {
        fun rx(v: Float) = (v * 1000f / w).roundToInt()
        fun ry(v: Float) = (v * 1000f / h).roundToInt()
        return when (this) {
            is Tap -> "tap(${rx(x)},${ry(y)})"
            is Swipe -> "swipe(${rx(x1)},${ry(y1)} -> ${rx(x2)},${ry(y2)})"
            is Wait -> "wait(${millis}ms)"
            is Done -> "done"
            is Invalid -> "ungültige Antwort"
        }
    }
}

data class StepRecord(val action: String, val outcome: String)

class BrainInput(
    val frame: Bitmap,
    val task: AgentTask,
    val history: List<StepRecord>,
    val blockedAreas: List<String>
)

/**
 * Entscheidet anhand von Bildschirm + Aufgabe über die nächste Aktion.
 * Spielunabhängig: Für ein bestimmtes Spiel kann eine eigene Implementierung
 * (z. B. klassische Bilderkennung) eingesetzt werden, ohne den Loop zu ändern.
 */
interface AgentBrain {
    suspend fun decide(input: BrainInput): AgentAction
}

object ActionParser {
    /** Parst die Modellantwort (JSON, Koordinaten relativ 0..1000) in Pixel-Aktionen. */
    fun parse(raw: String, width: Int, height: Int): AgentAction {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return AgentAction.Invalid("keine JSON-Antwort")
        val obj = try {
            JSONObject(raw.substring(start, end + 1))
        } catch (e: Exception) {
            return AgentAction.Invalid("JSON ungültig: ${e.message}")
        }
        val reason = obj.optString("reason", "").take(120)
        return when (val kind = obj.optString("action", "").trim().lowercase()) {
            "tap" -> {
                val x = rel(obj, "x")
                val y = rel(obj, "y")
                if (x == null || y == null) AgentAction.Invalid("tap ohne gültige x/y (0..1000)")
                else AgentAction.Tap(x * width / 1000f, y * height / 1000f, reason)
            }
            "swipe" -> {
                val x1 = rel(obj, "x")
                val y1 = rel(obj, "y")
                val x2 = rel(obj, "x2")
                val y2 = rel(obj, "y2")
                if (x1 == null || y1 == null || x2 == null || y2 == null) {
                    AgentAction.Invalid("swipe ohne gültige x/y/x2/y2 (0..1000)")
                } else {
                    AgentAction.Swipe(
                        x1 * width / 1000f, y1 * height / 1000f,
                        x2 * width / 1000f, y2 * height / 1000f,
                        obj.optLong("ms", 300), reason
                    )
                }
            }
            "wait" -> AgentAction.Wait(obj.optLong("ms", 1000), reason)
            "done" -> AgentAction.Done(reason)
            else -> AgentAction.Invalid("unbekannte Aktion '$kind'")
        }
    }

    private fun rel(o: JSONObject, key: String): Float? {
        if (!o.has(key)) return null
        val v = o.optDouble(key, Double.NaN)
        if (v.isNaN() || v.isInfinite() || v < -20.0 || v > 1020.0) return null
        return v.toFloat().coerceIn(0f, 1000f)
    }
}

object ActionValidator {
    /** Prüft/korrigiert Pixel-Aktionen. Liefert [AgentAction.Invalid], wenn sie nicht ausführbar sind. */
    fun validate(a: AgentAction, w: Int, h: Int, killZone: Rect, minSwipePx: Float): AgentAction =
        when (a) {
            is AgentAction.Tap -> {
                val x = a.x.coerceIn(0f, w - 1f)
                val y = a.y.coerceIn(0f, h - 1f)
                if (killZone.contains(x.toInt(), y.toInt())) {
                    AgentAction.Invalid("Ziel liegt im Bereich des Agent-Overlays")
                } else {
                    a.copy(x = x, y = y)
                }
            }
            is AgentAction.Swipe -> {
                val x1 = a.x1.coerceIn(0f, w - 1f)
                val y1 = a.y1.coerceIn(0f, h - 1f)
                val x2 = a.x2.coerceIn(0f, w - 1f)
                val y2 = a.y2.coerceIn(0f, h - 1f)
                val mx = ((x1 + x2) / 2f).toInt()
                val my = ((y1 + y2) / 2f).toInt()
                when {
                    hypot(x2 - x1, y2 - y1) < minSwipePx -> AgentAction.Invalid("Wischweg zu kurz")
                    killZone.contains(x1.toInt(), y1.toInt()) ||
                        killZone.contains(x2.toInt(), y2.toInt()) ||
                        killZone.contains(mx, my) ->
                        AgentAction.Invalid("Wischgeste berührt den Bereich des Agent-Overlays")
                    else -> a.copy(
                        x1 = x1, y1 = y1, x2 = x2, y2 = y2,
                        durationMs = a.durationMs.coerceIn(100L, 1500L)
                    )
                }
            }
            is AgentAction.Wait -> a.copy(millis = a.millis.coerceIn(200L, 5000L))
            is AgentAction.Done -> a
            is AgentAction.Invalid -> a
        }
}
