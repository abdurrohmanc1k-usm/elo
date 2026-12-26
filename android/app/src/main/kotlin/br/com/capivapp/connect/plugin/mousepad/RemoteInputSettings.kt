package br.com.capivapp.connect.plugin.mousepad

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Sensibilidade do touchpad, guardada no celular e igual para todos os PCs. */
data class TouchpadTuning(
    val pointerSpeed: Float = DEFAULT_POINTER_SPEED,
    val scrollSpeed: Float = DEFAULT_SCROLL_SPEED,
    val isAccelerated: Boolean = true,
    val isScrollReversed: Boolean = false,
) {
    /** Ganho do ponteiro para um movimento de [distance] px: mais rápido o dedo, mais longe vai. */
    fun pointerGain(distance: Float): Float = pointerSpeed * accelerations.getValue(isAccelerated)(distance)

    /** Rolagem invertida: o conteúdo anda contra os dedos, como uma roda de mouse. */
    val scrollSign: Float
        get() = if (isScrollReversed) -1f else 1f

    companion object {
        private const val ACCELERATION_DISTANCE = 24f
        private const val MAX_EXTRA_GAIN = 1.5f
        private val accelerations: Map<Boolean, (Float) -> Float> = mapOf(
            true to { distance -> 1f + (distance / ACCELERATION_DISTANCE).coerceAtMost(MAX_EXTRA_GAIN) },
            false to { _ -> 1f },
        )

        const val DEFAULT_POINTER_SPEED = 1.6f
        const val DEFAULT_SCROLL_SPEED = 0.4f
        val POINTER_SPEEDS = 0.4f..4f
        val SCROLL_SPEEDS = 0.1f..1.5f
    }
}

class RemoteInputSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val flow = MutableStateFlow(read())
    val tuning: StateFlow<TouchpadTuning> = flow.asStateFlow()

    fun update(change: (TouchpadTuning) -> TouchpadTuning) {
        val next = change(flow.value)
        flow.value = next
        prefs.edit {
            putFloat(KEY_POINTER, next.pointerSpeed)
            putFloat(KEY_SCROLL, next.scrollSpeed)
            putBoolean(KEY_ACCELERATION, next.isAccelerated)
            putBoolean(KEY_REVERSED, next.isScrollReversed)
        }
    }

    fun reset() = update { TouchpadTuning() }

    private fun read() = TouchpadTuning(
        pointerSpeed = prefs.getFloat(KEY_POINTER, TouchpadTuning.DEFAULT_POINTER_SPEED),
        scrollSpeed = prefs.getFloat(KEY_SCROLL, TouchpadTuning.DEFAULT_SCROLL_SPEED),
        isAccelerated = prefs.getBoolean(KEY_ACCELERATION, true),
        isScrollReversed = prefs.getBoolean(KEY_REVERSED, false),
    )

    private companion object {
        const val PREFS = "elo_remote_input"
        const val KEY_POINTER = "pointer_speed"
        const val KEY_SCROLL = "scroll_speed"
        const val KEY_ACCELERATION = "acceleration"
        const val KEY_REVERSED = "scroll_reversed"
    }
}
