package com.example.guiagent

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Transparente Hilfs-Activity: prüft die Voraussetzungen, holt die MediaProjection-Zustimmung
 * und startet die Session (Ergebnis: PAUSED mit Kreis am Rand). Danach schließt sie sich.
 */
class ProjectionRequestActivity : ComponentActivity() {

    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            AgentController.start(this, res.resultCode, data)
            Toast.makeText(
                this, "Agent bereit – öffne dein Spiel und tippe auf den Kreis am Rand",
                Toast.LENGTH_LONG
            ).show()
            finishAndRemoveTask()
        } else {
            backToMain("Bildschirmfreigabe abgelehnt")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return        // Dialog läuft bereits (Rotation etc.)
        when {
            !LocalModelStore.isReady(this) -> backToMain("Keine Modelldatei gewählt")
            !Settings.canDrawOverlays(this) -> backToMain("Overlay-Berechtigung fehlt")
            AgentAccessibilityService.instance == null -> backToMain("Bedienungshilfe-Dienst ist nicht aktiv")
            else -> launcher.launch(
                getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()
            )
        }
    }

    private fun backToMain(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finishAndRemoveTask()
    }
}
