package com.example.guiagent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Verwaltet die vom Nutzer gewählte Modelldatei.
 * MediaPipe braucht einen Dateipfad, keine content://-URI. Die Datei wird daher einmalig in den
 * App-Speicher kopiert; die URI-Berechtigung wird zusätzlich dauerhaft gehalten.
 */
object LocalModelStore {
    private const val KEY_URI = "model_uri"
    private const val KEY_FILE = "model_file"
    private const val KEY_NAME = "model_name"

    private class Info(val name: String, val size: Long)

    fun persistPermission(ctx: Context, uri: Uri) {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Provider bietet keine dauerhafte Berechtigung an; die Kopie im App-Speicher genügt.
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun queryInfo(ctx: Context, uri: Uri): Info {
        var name = "model.task"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        return Info(name, size)
    }

    /** Kopiert die Modelldatei in den App-Speicher (mit Fortschritt, abbrechbar). */
    suspend fun import(ctx: Context, uri: Uri, onProgress: (done: Long, total: Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val info = queryInfo(ctx, uri)
            val dir = File(ctx.filesDir, "models").apply { mkdirs() }
            val safe = info.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val target = File(dir, safe)

            val alreadyThere = target.exists() && info.size > 0 && target.length() == info.size
            if (!alreadyThere) {
                val tmp = File(dir, "$safe.part")
                try {
                    val input = ctx.contentResolver.openInputStream(uri)
                        ?: throw IOException("Datei kann nicht geöffnet werden")
                    input.use { src ->
                        tmp.outputStream().use { dst ->
                            val buf = ByteArray(1 shl 20)
                            var total = 0L
                            while (true) {
                                val n = src.read(buf)
                                if (n < 0) break
                                dst.write(buf, 0, n)
                                total += n
                                ensureActive()
                                onProgress(total, info.size)
                            }
                        }
                    }
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) throw IOException("Modell konnte nicht gespeichert werden")
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
            }
            // ältere Modelle entfernen, um Speicher zu sparen
            dir.listFiles()?.filter { it.absolutePath != target.absolutePath }?.forEach { it.delete() }

            prefs(ctx).edit()
                .putString(KEY_URI, uri.toString())
                .putString(KEY_FILE, target.name)
                .putString(KEY_NAME, info.name)
                .apply()
            target
        }

    fun modelFile(ctx: Context): File? {
        val name = prefs(ctx).getString(KEY_FILE, null) ?: return null
        val f = File(File(ctx.filesDir, "models"), name)
        return if (f.isFile && f.length() > 0) f else null
    }

    fun modelName(ctx: Context): String? = prefs(ctx).getString(KEY_NAME, null)

    fun isReady(ctx: Context): Boolean = modelFile(ctx) != null
}
