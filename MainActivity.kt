package com.example.guiagent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val scope = MainScope()
    private var importJob: Job? = null

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pickButton: Button
    private lateinit var startButton: Button

    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importModel(uri)
    }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        fun add(v: View) = col.addView(
            v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        fun button(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        }

        add(TextView(this).apply { text = "GUI Agent"; textSize = 24f })
        add(TextView(this).apply {
            text = "1. Modell wählen  2. Berechtigungen erteilen  3. Start. Danach bleibt nur der Kreis " +
                "am Bildschirmrand. Wähle bei der Bildschirmfreigabe \"Gesamter Bildschirm\"."
            textSize = 13f
        })

        status = TextView(this).apply { textSize = 14f }
        add(status)

        pickButton = button("Modelldatei wählen") { pickModel.launch(arrayOf("*/*")) }
        add(pickButton)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = View.GONE
        }
        add(progress)

        add(button("Overlay-Berechtigung öffnen") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })
        add(button("Bedienungshilfe-Dienst aktivieren") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        add(button("Benachrichtigungen erlauben") {
            if (Build.VERSION.SDK_INT >= 33) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Toast.makeText(this, "Auf dieser Android-Version nicht nötig", Toast.LENGTH_SHORT).show()
            }
        })
        add(button("Loop-Einstellungen") { startActivity(Intent(this, SettingsActivity::class.java)) })

        startButton = button("Start") {
            startActivity(Intent(this, ProjectionRequestActivity::class.java))
            finish()                                   // nur der Kreis am Rand bleibt
        }
        add(startButton)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun importModel(uri: Uri) {
        LocalModelStore.persistPermission(this, uri)
        importJob?.cancel()
        pickButton.isEnabled = false
        progress.progress = 0
        progress.visibility = View.VISIBLE
        importJob = scope.launch {
            try {
                LocalModelStore.import(applicationContext, uri) { done, total ->
                    runOnUiThread {
                        if (total > 0) progress.progress = (done * 1000L / total).toInt()
                    }
                }
                LocalModelHolder.release()             // altes Modell aus dem Speicher werfen
                Toast.makeText(this@MainActivity, "Modell bereit", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.makeText(this@MainActivity, "Import fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                progress.visibility = View.GONE
                pickButton.isEnabled = true
                refresh()
            }
        }
    }

    private fun refresh() {
        val file = LocalModelStore.modelFile(this)
        val modelOk = file != null
        val overlayOk = Settings.canDrawOverlays(this)
        val a11yOk = AgentAccessibilityService.instance != null
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val active = AgentController.sessionActive

        fun mark(ok: Boolean) = if (ok) "✔" else "✘"
        val modelLabel = if (file != null) {
            "${LocalModelStore.modelName(this) ?: file.name} (${String.format("%.1f", file.length() / 1e9)} GB)"
        } else {
            "keine Datei gewählt"
        }
        status.text = listOf(
            "${mark(modelOk)} Modell: $modelLabel",
            "${mark(overlayOk)} Overlay-Berechtigung",
            "${mark(a11yOk)} Bedienungshilfe-Dienst aktiv",
            "${mark(notifOk)} Benachrichtigungen"
        ).joinToString("\n")

        startButton.isEnabled = modelOk && overlayOk && a11yOk && notifOk && !active
        startButton.text = if (active) "Agent läuft bereits (Kreis am Rand)" else "Start"
    }
}
