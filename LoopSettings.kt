package com.example.guiagent

import android.content.Context

internal const val PREFS_NAME = "agent_prefs"

/** Einstellungen des Agent-Loops (über [SettingsActivity] änderbar). */
data class LoopSettings(
    val settleMs: Long = 450,
    val maxSteps: Int = 1000,
    val maxUnchanged: Int = 6,
    val maxRejected: Int = 5,
    val tapFailuresBeforeBlock: Int = 2,
    val blockCooldownSteps: Int = 8
) {
    fun sanitized() = LoopSettings(
        settleMs.coerceIn(100L, 5000L),
        maxSteps.coerceIn(1, 100000),
        maxUnchanged.coerceIn(1, 50),
        maxRejected.coerceIn(1, 50),
        tapFailuresBeforeBlock.coerceIn(1, 10),
        blockCooldownSteps.coerceIn(1, 100)
    )

    companion object {
        fun load(ctx: Context): LoopSettings {
            val p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val d = LoopSettings()
            return LoopSettings(
                p.getLong("settle_ms", d.settleMs),
                p.getInt("max_steps", d.maxSteps),
                p.getInt("max_unchanged", d.maxUnchanged),
                p.getInt("max_rejected", d.maxRejected),
                p.getInt("tap_failures", d.tapFailuresBeforeBlock),
                p.getInt("block_cooldown", d.blockCooldownSteps)
            ).sanitized()
        }

        fun save(ctx: Context, s: LoopSettings) {
            val v = s.sanitized()
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putLong("settle_ms", v.settleMs)
                .putInt("max_steps", v.maxSteps)
                .putInt("max_unchanged", v.maxUnchanged)
                .putInt("max_rejected", v.maxRejected)
                .putInt("tap_failures", v.tapFailuresBeforeBlock)
                .putInt("block_cooldown", v.blockCooldownSteps)
                .apply()
        }
    }
}
