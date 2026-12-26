package com.monoplayer.data

import android.content.Context
import com.monoplayer.domain.EqSettings

/** Настройки эквалайзера: экран пишет, звуковой поток читает. */
object EqualizerStore {

    @Volatile
    var current = EqSettings()
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val saved = prefs(context)
        val gains = saved.getString("gains", null)?.split(';')?.mapNotNull { it.toFloatOrNull() }
        current = EqSettings(
            enabled = saved.getBoolean("enabled", false),
            gains = gains?.takeIf { it.size == EqSettings.FREQUENCIES.size } ?: EqSettings().gains,
            bass = saved.getFloat("bass", 0f)
        )
    }

    fun save(context: Context, settings: EqSettings) {
        current = settings
        prefs(context).edit()
            .putBoolean("enabled", settings.enabled)
            .putString("gains", settings.gains.joinToString(";"))
            .putFloat("bass", settings.bass)
            .apply()
    }
}
