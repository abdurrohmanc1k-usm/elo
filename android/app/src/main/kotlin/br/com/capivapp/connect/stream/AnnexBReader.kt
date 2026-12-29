package br.com.capivapp.connect.stream

import java.io.InputStream

/**
 * Separa um fluxo H.264 Annex-B em unidades NAL, cada uma com o seu código de início. Uma unidade
 * só sai quando o próximo código de início chega: o PC fecha cada quadro com um AUD, então o quadro
 * sai assim que chega, sem esperar o seguinte.
 */
class AnnexBReader(private val input: InputStream) {
    private var buffer = ByteArray(INITIAL_SIZE)
    private var length = 0
    private var isEnded = false

    /** A próxima unidade NAL (com o código de início), ou `null` no fim do fluxo. */
    fun next(): ByteArray? {
        while (true) {
            val start = findStartCode(0)
            val end = start?.let { findStartCode(it + MIN_START_CODE) }
            if (start != null && end != null) return take(start, end)
            if (isEnded) return remainder(start)
            dropGarbage(start)
            fill()
        }
    }

    /** No fim do fluxo: a última unidade, se houver. */
    private fun remainder(start: Int?): ByteArray? {
        val rest = start?.takeIf { length > it + MIN_START_CODE }?.let { buffer.copyOfRange(it, length) }
        length = 0
        return rest
    }

    /** Sem código de início no que já chegou, só os últimos bytes podem ser o começo de um. */
    private fun dropGarbage(start: Int?) {
        if (start != null || length <= MIN_START_CODE) return
        System.arraycopy(buffer, length - MIN_START_CODE, buffer, 0, MIN_START_CODE)
        length = MIN_START_CODE
    }

    private fun fill() {
        growIfFull()
        val read = input.read(buffer, length, buffer.size - length)
        if (read < 0) isEnded = true else length += read
    }

    private fun take(start: Int, end: Int): ByteArray {
        val unit = buffer.copyOfRange(start, end)
        System.arraycopy(buffer, end, buffer, 0, length - end)
        length -= end
        return unit
    }

    /** Posição do próximo `00 00 01` a partir de [from], incluindo o zero a mais do código de 4 bytes. */
    private fun findStartCode(from: Int): Int? {
        var index = from
        while (index + 2 < length) {
            if (buffer[index] == ZERO && buffer[index + 1] == ZERO && buffer[index + 2] == ONE) {
                return if (index > from && buffer[index - 1] == ZERO) index - 1 else index
            }
            index++
        }
        return null
    }

    private fun growIfFull() {
        if (length < buffer.size) return
        buffer = buffer.copyOf(buffer.size * 2)
    }

    companion object {
        private const val INITIAL_SIZE = 1 shl 20
        private const val MIN_START_CODE = 3
        private const val ZERO: Byte = 0
        private const val ONE: Byte = 1

        /** Tipo da unidade (5 bits depois do código de início). */
        fun typeOf(unit: ByteArray): Int = unit[headerIndex(unit)].toInt() and 0x1F

        /** `first_mb_in_slice == 0`: a fatia começa um quadro novo. */
        fun isFirstSlice(unit: ByteArray): Boolean {
            val index = headerIndex(unit) + 1
            return index < unit.size && unit[index].toInt() and 0x80 != 0
        }

        private fun headerIndex(unit: ByteArray): Int = if (unit.size > 3 && unit[2] == ZERO) 4 else 3
    }
}
