package com.example.guiagent

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * PAUSED  : Session steht (Projection + Overlay), aber kein Loop, keine Frames für den Agenten, keine Klicks.
 * RUNNING : Loop läuft (Screenshot -> lokales Modell mit Regeln -> Klick per AccessibilityService).
 * STOPPED : Nichts läuft mehr: Projection freigegeben, Overlay entfernt, Service beendet.
 */
enum class AgentState { PAUSED, RUNNING, STOPPED }

/** Eingabe aus dem Balken: Spielregeln + Aufgabe für das lokale Modell. */
data class AgentTask(val rules: String = "", val task: String = "")

object AgentController {
    private const val TAG = "GuiAgent"

    private val _state = MutableStateFlow(AgentState.STOPPED)
    val state: StateFlow<AgentState> = _state.asStateFlow()

    /** Hartes Gate: nur im Zustand RUNNING true. Frames und Gesten werden sonst verweigert. */
    @Volatile
    var running: Boolean = false
        private set

    /** true von start() bis terminate(): Capture-Service wird gestartet bzw. läuft. */
    @Volatile
    var sessionActive: Boolean = false
        private set

    /** Bereich des Overlays; der Agent tippt nie dorthin. */
    @Volatile
    var killZone: Rect = Rect()

    @Volatile
    var task: AgentTask = AgentTask()
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var generation = 0
    private var appContext: Context? = null
    private var overlay: KillSwitchOverlay? = null

    /** Startet die Session (nach erteilter MediaProjection-Zustimmung). Ergebnis: PAUSED. */
    @Synchronized
    fun start(ctx: Context, resultCode: Int, data: Intent) {
        if (sessionActive) return
        if (AgentAccessibilityService.instance == null) {
            toast(ctx, "Bedienungshilfe-Dienst ist nicht aktiv")
            return
        }
        appContext = ctx.applicationContext
        sessionActive = true
        ctx.startForegroundService(
            Intent(ctx, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureService.EXTRA_CODE, resultCode)
                .putExtra(ScreenCaptureService.EXTRA_DATA, data)
        )
    }

    /** Vom ScreenCaptureService gerufen, sobald das VirtualDisplay läuft. */
    @Synchronized
    fun onCaptureReady() {
        if (!sessionActive || _state.value != AgentState.STOPPED) return
        val a11y = AgentAccessibilityService.instance
        if (a11y == null) {
            terminate("Bedienungshilfe-Dienst fehlt")
            return
        }
        _state.value = AgentState.PAUSED
        overlay = KillSwitchOverlay(a11y).also { it.show() }
    }

    /** STOPP: Gate zu, laufenden Schritt sofort abbrechen, Kreis und Overlay bleiben. */
    @Synchronized
    fun pause(reason: String = "Stopp") {
        if (_state.value != AgentState.RUNNING) return
        running = false
        cancelLoop()
        _state.value = AgentState.PAUSED
        Log.i(TAG, "PAUSED: $reason")
    }

    /** WEITER: Loop startet komplett neu, ab dem aktuellen Bildschirminhalt. */
    @Synchronized
    fun resume() {
        if (_state.value != AgentState.PAUSED) return
        startLoop()
    }

    /** Eingabe im Balken: übernimmt Regeln/Aufgabe und (neu) startet den Loop. */
    @Synchronized
    fun submit(newTask: AgentTask) {
        task = newTask
        when (_state.value) {
            AgentState.PAUSED -> startLoop()
            AgentState.RUNNING -> {
                cancelLoop()
                startLoop()
            }
            AgentState.STOPPED -> Unit
        }
    }

    /**
     * BEENDEN: idempotent, von jedem Thread aufrufbar.
     * Gate zu -> Loop abbrechen -> Overlay entfernen -> MediaProjection freigeben + Service stopSelf.
     */
    @Synchronized
    fun terminate(reason: String = "Beenden") {
        running = false
        cancelLoop()
        _state.value = AgentState.STOPPED
        sessionActive = false
        overlay?.hide()
        overlay = null
        killZone = Rect()
        LocalModelHolder.release()                 // Modellspeicher freigeben
        appContext?.let { ScreenCaptureService.shutdown(it) }
        Log.i(TAG, "STOPPED: $reason")
    }

    private fun startLoop() {
        val gen = ++generation
        val current = task
        running = true
        _state.value = AgentState.RUNNING
        job = scope.launch {
            try {
                AgentLoop(current).run()
                if (gen == generation) pause("Loop beendet")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Loop-Fehler", e)
                if (gen == generation) pause("Fehler: ${e.message}")
            }
        }
    }

    private fun cancelLoop() {
        generation++
        job?.cancel()
        job = null
    }

    private fun toast(ctx: Context, msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        }
    }
}
