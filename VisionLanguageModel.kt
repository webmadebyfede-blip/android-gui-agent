package com.example.guiagent

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Schnittstelle zum lokalen Bild+Text-Modell. Austauschbar (MediaPipe, LiteRT-LM, llama.cpp ...). */
interface VisionLanguageModel {
    /**
     * Erzeugt eine Textantwort. MUSS abbruchsicher sein: Bricht der Aufrufer ab,
     * kehrt die Funktion sofort mit CancellationException zurück.
     */
    suspend fun generate(prompt: String, image: Bitmap): String

    fun close()
}

/** Hält das geladene Modell über mehrere Loop-Läufe (Laden dauert Sekunden) und gibt es bei BEENDEN frei. */
object LocalModelHolder {
    private val mutex = Mutex()
    private val lock = Any()
    private var model: VisionLanguageModel? = null
    private var loadedPath: String? = null

    suspend fun get(ctx: Context): VisionLanguageModel = mutex.withLock {
        val file = LocalModelStore.modelFile(ctx)
            ?: throw IllegalStateException("Keine Modelldatei gewählt")
        synchronized(lock) {
            val cur = model
            if (cur != null && loadedPath == file.absolutePath) return@withLock cur
        }
        release()
        val loaded = withContext(Dispatchers.Default) { MediaPipeVlm.load(ctx, file) }
        if (!AgentController.sessionActive) {            // während des Ladens beendet
            loaded.close()
            throw CancellationException("Agent wurde beendet")
        }
        synchronized(lock) {
            model = loaded
            loadedPath = file.absolutePath
        }
        loaded
    }

    fun release() {
        var m: VisionLanguageModel? = null
        synchronized(lock) {
            m = model
            model = null
            loadedPath = null
        }
        m?.close()
    }
}

/** Allgemeines Gehirn: Bildschirm + Regeln/Aufgabe -> Prompt -> Modell -> JSON-Aktion. */
class ModelBrain(private val model: VisionLanguageModel) : AgentBrain {

    override suspend fun decide(input: BrainInput): AgentAction {
        val w = input.frame.width
        val h = input.frame.height
        val raw = model.generate(buildPrompt(input), input.frame.scaledToMaxSide(1024))
        return ActionParser.parse(raw, w, h)
    }

    private fun buildPrompt(i: BrainInput): String = buildString {
        appendLine("Du steuerst ein Android-Gerät. Das Bild zeigt den aktuellen Bildschirm.")
        if (i.task.rules.isNotBlank()) {
            appendLine()
            appendLine("REGELN / ABLAUF:")
            appendLine(i.task.rules)
        }
        if (i.task.task.isNotBlank()) {
            appendLine()
            appendLine("AUFGABE / ZIEL:")
            appendLine(i.task.task)
        }
        if (i.history.isNotEmpty()) {
            appendLine()
            appendLine("LETZTE SCHRITTE (neueste zuletzt):")
            i.history.forEach { appendLine("- ${it.action} -> ${it.outcome}") }
        }
        if (i.blockedAreas.isNotEmpty()) {
            appendLine()
            appendLine("GESPERRT (mehrfach ohne Wirkung, nicht erneut tippen): ${i.blockedAreas.joinToString("; ")}")
        }
        appendLine()
        appendLine("Wähle genau EINE nächste Aktion. Antworte NUR mit einem JSON-Objekt, ohne weiteren Text:")
        appendLine("""{"action":"tap","x":500,"y":500,"reason":"kurz"}""")
        appendLine("""{"action":"swipe","x":500,"y":800,"x2":500,"y2":200,"ms":300,"reason":"kurz"}""")
        appendLine("""{"action":"wait","ms":1000,"reason":"kurz"}""")
        appendLine("""{"action":"done","reason":"kurz"}""")
        appendLine("Koordinaten sind relativ: (0,0) oben links, (1000,1000) unten rechts.")
        appendLine("Bewirkte ein Schritt nichts, wähle ein anderes Ziel. Nutze \"done\", wenn das Ziel erreicht ist oder nichts Sinnvolles mehr möglich ist.")
    }
}

object AgentBrainFactory {
    /** Lädt (bzw. holt) das lokale Modell und baut daraus das Gehirn. Wirft, wenn kein Modell nutzbar ist. */
    suspend fun create(ctx: Context): AgentBrain = ModelBrain(LocalModelHolder.get(ctx))
}
