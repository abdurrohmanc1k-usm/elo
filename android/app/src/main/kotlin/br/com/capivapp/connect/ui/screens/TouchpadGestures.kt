package br.com.capivapp.connect.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange

/** O que o touchpad entende, já separado em gestos. */
interface TouchpadListener {
    fun onMove(delta: Offset)

    fun onScroll(delta: Offset)

    /** Toque rápido sem mover, com quantos dedos (1, 2 ou 3). */
    fun onTap(fingers: Int)

    /** Toque longo parado: o botão fica apertado até soltar o dedo (arrastar). */
    fun onHoldStart()

    fun onHoldEnd()
}

/** Estado de um gesto, do primeiro dedo até o último sair. */
private class Gesture(val startedAt: Long) {
    var fingers = 1
    var isHolding = false
    var hasMoved = false

    /** O que o dedo andou antes de passar da folga do toque: vai junto no primeiro movimento. */
    var pending = Offset.Zero

    val canStillHold: Boolean
        get() = !isHolding && !hasMoved && fingers == 1
}

/**
 * Touchpad como o de um notebook: um dedo move, toque clica (dois dedos, botão direito; três, o
 * do meio), dois dedos rolam e o toque longo segura o botão para arrastar.
 */
fun Modifier.touchpadGestures(key: Any, listener: TouchpadListener): Modifier = pointerInput(key) {
    val slop = viewConfiguration.touchSlop
    val longPressMs = viewConfiguration.longPressTimeoutMillis
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val gesture = Gesture(down.uptimeMillis)
        while (true) {
            val event = awaitNext(gesture, longPressMs)
            if (event == null) {
                gesture.isHolding = true
                listener.onHoldStart()
                continue
            }
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) return@awaitEachGesture finish(gesture, longPressMs, listener)
            gesture.fingers = maxOf(gesture.fingers, pressed.size)
            track(gesture, pressed, slop, listener)
            event.changes.forEach { it.consume() }
        }
    }
}

/** O próximo evento; `null` quando o dedo ficou parado o tempo de um toque longo. */
private suspend fun AwaitPointerEventScope.awaitNext(gesture: Gesture, longPressMs: Long): PointerEvent? {
    if (!gesture.canStillHold) return awaitPointerEvent()
    val left = gesture.startedAt + longPressMs - SystemClock.uptimeMillis()
    if (left <= 0) return null
    return withTimeoutOrNull(left) { awaitPointerEvent() }
}

private fun track(gesture: Gesture, pressed: List<PointerInputChange>, slop: Float, listener: TouchpadListener) {
    val delta = pressed.fold(Offset.Zero) { sum, change -> sum + change.positionChange() } / pressed.size.toFloat()
    if (!gesture.hasMoved) {
        gesture.pending += delta
        if (gesture.pending.getDistance() <= slop) return
        gesture.hasMoved = true
        dispatch(gesture, pressed.size, gesture.pending, listener)
        return
    }
    if (delta != Offset.Zero) dispatch(gesture, pressed.size, delta, listener)
}

/** Dois dedos rolam; um dedo (ou o arrasto, segurando) move. */
private fun dispatch(gesture: Gesture, fingers: Int, delta: Offset, listener: TouchpadListener) {
    val isScroll = fingers >= 2 && !gesture.isHolding
    motions.getValue(isScroll)(listener, delta)
}

private val motions: Map<Boolean, (TouchpadListener, Offset) -> Unit> = mapOf(
    true to { listener, delta -> listener.onScroll(delta) },
    false to { listener, delta -> listener.onMove(delta) },
)

private fun finish(gesture: Gesture, longPressMs: Long, listener: TouchpadListener) {
    if (gesture.isHolding) return listener.onHoldEnd()
    val isTap = !gesture.hasMoved && SystemClock.uptimeMillis() - gesture.startedAt < longPressMs
    if (isTap) listener.onTap(gesture.fingers)
}
