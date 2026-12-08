package com.example.guiagent

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.genai.llminference.GraphOptions
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors

/**
 * MediaPipe-LLM-Inference mit Bildeingabe (z. B. Gemma-3n im MediaPipe-Format).
 * Gradle: implementation("com.google.mediapipe:tasks-genai:0.10.27")
 *
 * Die Inferenz läuft auf einem eigenen Thread. Bricht der Aufrufer ab (STOPP), kehrt generate()
 * sofort zurück; die bereits begonnene, kurze Generierung läuft im Hintergrund zu Ende und wird verworfen.
 */
class MediaPipeVlm private constructor(private val llm: LlmInference) : VisionLanguageModel {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vlm-inference").apply { isDaemon = true }
    }

    companion object {
        fun load(ctx: Context, modelFile: File): MediaPipeVlm {
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(1280)
                .setMaxNumImages(1)
                .build()
            return MediaPipeVlm(LlmInference.createFromOptions(ctx.applicationContext, options))
        }
    }

    override suspend fun generate(prompt: String, image: Bitmap): String =
        suspendCancellableCoroutine { cont ->
            executor.execute {
                val result = runCatching { infer(prompt, image) }
                if (cont.isActive) {
                    try {
                        cont.resumeWith(result)
                    } catch (_: IllegalStateException) {
                        // zwischenzeitlich abgebrochen: Ergebnis verwerfen
                    }
                }
            }
        }

    private fun infer(prompt: String, image: Bitmap): String {
        val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTopK(1)
            .setTemperature(0.2f)
            .setGraphOptions(GraphOptions.builder().setEnableVisionModality(true).build())
            .build()
        LlmInferenceSession.createFromOptions(llm, sessionOptions).use { session ->
            session.addQueryChunk(prompt)
            session.addImage(BitmapImageBuilder(image).build())
            return session.generateResponse()
        }
    }

    override fun close() {
        executor.execute { runCatching { llm.close() } }
        executor.shutdown()
    }
}
