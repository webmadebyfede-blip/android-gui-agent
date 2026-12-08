package com.example.guiagent

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity

/** Einstellungen des Agent-Loops (Wartezeiten, Limits, Fehlklick-Bremse). */
class SettingsActivity : ComponentActivity() {

    private lateinit var fields: List<EditText>

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = LoopSettings.load(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        col.addView(TextView(this).apply { text = "Loop-Einstellungen"; textSize = 22f })

        val defs = listOf(
            "Wartezeit nach jeder Aktion (ms)" to s.settleMs.toString(),
            "Maximale Schritte pro Lauf" to s.maxSteps.toString(),
            "Pause nach X Schritten ohne Bildänderung" to s.maxUnchanged.toString(),
            "Pause nach X abgelehnten Modell-Antworten" to s.maxRejected.toString(),
            "Bereich sperren nach X wirkungslosen Taps" to s.tapFailuresBeforeBlock.toString(),
            "Sperrdauer (Schritte)" to s.blockCooldownSteps.toString()
        )
        fields = defs.map { (label, value) ->
            col.addView(TextView(this).apply {
                text = label
                setPadding(0, dp(16), 0, 0)
            })
            EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(value)
            }.also { col.addView(it) }
        }

        col.addView(Button(this).apply {
            text = "Speichern"
            setOnClickListener { save() }
        })
        col.addView(Button(this).apply {
            text = "Auf Standard zurücksetzen"
            setOnClickListener { fill(LoopSettings()) }
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun fill(v: LoopSettings) {
        val values = listOf(
            v.settleMs, v.maxSteps.toLong(), v.maxUnchanged.toLong(),
            v.maxRejected.toLong(), v.tapFailuresBeforeBlock.toLong(), v.blockCooldownSteps.toLong()
        )
        fields.forEachIndexed { i, f -> f.setText(values[i].toString()) }
    }

    private fun save() {
        val d = LoopSettings()
        fun num(i: Int, fallback: Long) = fields[i].text.toString().trim().toLongOrNull() ?: fallback
        LoopSettings.save(
            this,
            LoopSettings(
                settleMs = num(0, d.settleMs),
                maxSteps = num(1, d.maxSteps.toLong()).coerceIn(1L, 100000L).toInt(),
                maxUnchanged = num(2, d.maxUnchanged.toLong()).coerceIn(1L, 50L).toInt(),
                maxRejected = num(3, d.maxRejected.toLong()).coerceIn(1L, 50L).toInt(),
                tapFailuresBeforeBlock = num(4, d.tapFailuresBeforeBlock.toLong()).coerceIn(1L, 10L).toInt(),
                blockCooldownSteps = num(5, d.blockCooldownSteps.toLong()).coerceIn(1L, 100L).toInt()
            )
        )
        Toast.makeText(this, "Gespeichert", Toast.LENGTH_SHORT).show()
        finish()
    }
}
