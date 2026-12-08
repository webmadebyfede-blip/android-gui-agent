package com.example.guiagent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Allgemeiner Agent-Loop, unabhängig von einem bestimmten Spiel:
 *   Frame holen -> Brain entscheidet (Regeln/Aufgabe + Bild) -> validieren -> Fehlklick-Bremse -> Geste -> Wirkung messen.
 *
 * Abbruch: Zwischen allen Schritten wird [live] geprüft (ensureActive + Gate). Bei STOPP/BEENDEN bricht
 * der Controller die Coroutine ab; das Ende des Loops (normal, Fehler, Abbruch) führt über den
 * Controller (generationsgesichert) nach PAUSED bzw. STOPPED – der Loop pausiert sich nicht selbst,
 * damit ein schon neu gestarteter Loop nie versehentlich mitpausiert wird.
 */
class AgentLoop(private val task: AgentTask) {

    private companion object {
        const val TAG = "AgentLoop"
        const val CHANGE_THRESHOLD = 2.0
        const val MAX_HISTORY = 6
        const val MAX_NO_FRAME = 40
    }

    private suspend fun live(): Boolean {
        currentCoroutineContext().ensureActive()
        return AgentController.running
    }

    suspend fun run() {
        val ctx = AgentAccessibilityService.instance?.applicationContext ?: return
        if (task.rules.isBlank() && task.task.isBlank()) {
            say(ctx, "Bitte zuerst Regeln oder Aufgabe im Eingabebalken eingeben")
            return
        }
        val settings = LoopSettings.load(ctx)
        val brain = try {
            AgentBrainFactory.create(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Modell konnte nicht geladen werden", e)
            say(ctx, "Modell konnte nicht geladen werden: ${e.message}")
            return
        }

        val density = ctx.resources.displayMetrics.density
        val guard = ClickGuard(36f * density, settings.tapFailuresBeforeBlock, settings.blockCooldownSteps)
        val history = ArrayDeque<StepRecord>()
        var steps = 0
        var unchanged = 0
        var rejected = 0
        var noFrame = 0

        while (true) {
            if (!live()) return
            if (steps >= settings.maxSteps) {
                say(ctx, "Schrittlimit erreicht (${settings.maxSteps})")
                return
            }

            // 1) Frame holen
            val frame = ScreenCaptureService.grabFrame()
            if (frame == null) {
                if (++noFrame > MAX_NO_FRAME) {
                    say(ctx, "Kein Bildschirmbild verfügbar")
                    return
                }
                delay(150)
                continue
            }
            noFrame = 0
            val w = frame.width
            val h = frame.height
            val before = frame.signature()
            guard.nextStep()

            // 2) Zustand/Regeln auswerten -> Aktion (abbrechbar)
            val decided = brain.decide(BrainInput(frame, task, history.toList(), guard.blockedAreas(w, h)))
            if (!live()) return

            // 3) validieren + Fehlklick-Bremse
            val action = ActionValidator.validate(decided, w, h, AgentController.killZone, 24f * density)
            if (action is AgentAction.Done) {
                say(ctx, "Agent fertig: ${action.reason.ifBlank { "Ziel erreicht" }}")
                return
            }
            val rejection: String? = when {
                action is AgentAction.Invalid -> action.why
                guard.isBlocked(action) -> "Bereich mehrfach ohne Wirkung angetippt – anderes Ziel wählen"
                else -> null
            }
            if (rejection != null) {
                history.push(StepRecord(action.describe(w, h), "abgelehnt: $rejection"))
                if (++rejected >= settings.maxRejected) {
                    say(ctx, "Modell liefert wiederholt unbrauchbare Aktionen")
                    return
                }
                delay(300)
                continue
            }
            rejected = 0

            // 4) Aktion ausführen
            val svc = AgentAccessibilityService.instance
            if (svc == null) {
                say(ctx, "Bedienungshilfe-Dienst nicht verfügbar")
                return
            }
            if (!live()) return
            val executed = when (action) {
                is AgentAction.Tap -> svc.tap(action.x, action.y)
                is AgentAction.Swipe -> svc.swipe(action.x1, action.y1, action.x2, action.y2, action.durationMs)
                is AgentAction.Wait -> {
                    delay(action.millis)
                    true
                }
                else -> false
            }
            if (!live()) return

            // 5) Wirkung messen
            delay(settings.settleMs)
            val afterSig = ScreenCaptureService.grabFrame()?.signature()
            val changed = afterSig == null || before.meanAbsDiff(afterSig) > CHANGE_THRESHOLD
            if (!live()) return

            guard.record(action, changed)
            val outcome = when {
                !executed -> "Geste nicht ausgeführt"
                changed -> "Bildschirm hat sich geändert"
                else -> "keine sichtbare Änderung"
            }
            history.push(StepRecord(action.describe(w, h), outcome))
            unchanged = if (changed) 0 else unchanged + 1
            steps++
            if (unchanged >= settings.maxUnchanged) {
                say(ctx, "Seit ${settings.maxUnchanged} Schritten keine Bildänderung")
                return
            }
        }
    }

    private fun ArrayDeque<StepRecord>.push(r: StepRecord) {
        addLast(r)
        while (size > MAX_HISTORY) removeFirst()
    }

    private fun say(ctx: Context, msg: String) {
        Log.i(TAG, msg)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(ctx, "Agent pausiert: $msg", Toast.LENGTH_LONG).show()
        }
    }
}
