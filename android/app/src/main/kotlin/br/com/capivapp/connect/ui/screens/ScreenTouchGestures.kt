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
import androidx.compose.ui.unit.IntSize

/**
 * Toque direto na imagem da tela do PC. Pontos de 0 a 1 da imagem; [onScroll] recebe o quanto os
 * dedos andaram, em pixels do celular.
 */
interface ScreenTouchListener {
    /** Toque rápido parado: clique no ponto. */
    fun onTap(at: Offset)

    /** Toque longo parado: botão direito no ponto. */
    fun onLongPress(at: Offset)

    fun onDragStart(at: Offset)

    fun onDragMove(at: Offset)

    fun onDragEnd(at: Offset)

    fun onScroll(at: Offset, fingerDelta: Offset)
}

/** O que o gesto virou. Começa indefinido e decide pelo primeiro sinal claro. */
private enum class TouchMode { UNDECIDED, DRAG, SCROLL, DONE }

private class TouchGesture(val start: Offset, val startedAt: Long) {
    var mode = TouchMode.UNDECIDED
    var last = start
}

/**
 * Um dedo que anda arrasta (aperta no começo, solta no fim); um toque rápido clica; um toque longo
 * parado é o botão direito; dois dedos rolam no ponto entre eles.
 */
fun Modifier.screenTouchGestures(key: Any, listener: ScreenTouchListener): Modifier = pointerInput(key) {
    val slop = viewConfiguration.touchSlop
    val longPressMs = viewConfiguration.longPressTimeoutMillis
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val gesture = TouchGesture(down.position, down.uptimeMillis)
        while (true) {
            val event = awaitTouch(gesture, longPressMs)
            if (event == null) {
                gesture.mode = TouchMode.DONE
                listener.onLongPress(fractionOf(gesture.start, size))
                continue
            }
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) return@awaitEachGesture finishTouch(gesture, size, listener)
            trackTouch(gesture, pressed, slop, size, listener)
            event.changes.forEach { it.consume() }
        }
    }
}

/** O próximo evento; `null` quando o dedo ficou parado o tempo de um toque longo. */
private suspend fun AwaitPointerEventScope.awaitTouch(gesture: TouchGesture, longPressMs: Long): PointerEvent? {
    if (gesture.mode != TouchMode.UNDECIDED) return awaitPointerEvent()
    val left = gesture.startedAt + longPressMs - SystemClock.uptimeMillis()
    if (left <= 0) return null
    return withTimeoutOrNull(left) { awaitPointerEvent() }
}

private fun trackTouch(gesture: TouchGesture, pressed: List<PointerInputChange>, slop: Float, size: IntSize, listener: ScreenTouchListener) {
    val centroid = pressed.fold(Offset.Zero) { sum, change -> sum + change.position } / pressed.size.toFloat()
    decideMode(gesture, pressed.size, centroid, slop, size, listener)
    motions[gesture.mode]?.invoke(listener, gesture, pressed, centroid, size)
    gesture.last = centroid
}

/** Segundo dedo antes de arrastar: rolagem. Um dedo que passou da folga: arrasto. */
private fun decideMode(gesture: TouchGesture, fingers: Int, centroid: Offset, slop: Float, size: IntSize, listener: ScreenTouchListener) {
    if (gesture.mode != TouchMode.UNDECIDED) return
    if (fingers >= 2) {
        gesture.mode = TouchMode.SCROLL
        return
    }
    if ((centroid - gesture.start).getDistance() <= slop) return
    gesture.mode = TouchMode.DRAG
    listener.onDragStart(fractionOf(gesture.start, size))
}

private typealias Motion = (ScreenTouchListener, TouchGesture, List<PointerInputChange>, Offset, IntSize) -> Unit

private val motions: Map<TouchMode, Motion> = mapOf(
    TouchMode.DRAG to { listener, _, _, centroid, size -> listener.onDragMove(fractionOf(centroid, size)) },
    TouchMode.SCROLL to { listener, _, pressed, centroid, size ->
        val delta = pressed.fold(Offset.Zero) { sum, change -> sum + change.positionChange() } / pressed.size.toFloat()
        if (delta != Offset.Zero) listener.onScroll(fractionOf(centroid, size), delta)
    },
)

private val endings: Map<TouchMode, (ScreenTouchListener, TouchGesture, IntSize) -> Unit> = mapOf(
    TouchMode.UNDECIDED to { listener, gesture, size -> listener.onTap(fractionOf(gesture.start, size)) },
    TouchMode.DRAG to { listener, gesture, size -> listener.onDragEnd(fractionOf(gesture.last, size)) },
)

private fun finishTouch(gesture: TouchGesture, size: IntSize, listener: ScreenTouchListener) {
    endings[gesture.mode]?.invoke(listener, gesture, size)
}

private fun fractionOf(position: Offset, size: IntSize): Offset = Offset(
    (position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
    (position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
)
