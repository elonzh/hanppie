package cn.elonzh.hanppie.ui.robot.remote

internal fun ByteArray.hasNalType(expected: Int): Boolean {
    forEachNalUnit { header, _ ->
        if ((this[header].toInt() and 31) == expected) return true
    }
    return false
}

/**
 * True when an Annex-B access unit is a self-contained intra frame: either an IDR (NAL type 5)
 * or a non-IDR picture whose slice NAL units are all I/SI slices (as emitted by RoboMaster S1).
 */
internal fun ByteArray.isIntraFrame(): Boolean {
    var hasSlice = false
    forEachNalUnit { header, end ->
        when (val type = this[header].toInt() and 31) {
            5 -> return true
            in 1..4 -> {
                hasSlice = true
                val sliceType = readSliceType(header + 1, end) ?: return false
                if (sliceType != 2 && sliceType != 4 && sliceType != 7 && sliceType != 9) return false
            }
        }
    }
    return hasSlice
}

/** MediaMuxer receives SPS/PPS through csd-0/csd-1, so samples must omit those NAL units. */
internal fun ByteArray.withoutNalTypes(excluded: Set<Int>): ByteArray {
    val starts = mutableListOf<Int>()
    var index = 0
    while (index + 3 < size) {
        if (this[index] == 0.toByte() && this[index + 1] == 0.toByte() &&
            (this[index + 2] == 1.toByte() || (this[index + 2] == 0.toByte() && this[index + 3] == 1.toByte()))) {
            starts += index
            index += if (this[index + 2] == 1.toByte()) 3 else 4
        } else index++
    }
    if (starts.isEmpty()) return this
    starts += size
    val kept = starts.zipWithNext().filter { (start, _) ->
        val header = start + if (this[start + 2] == 1.toByte()) 3 else 4
        header < size && (this[header].toInt() and 31) !in excluded
    }
    val result = ByteArray(kept.sumOf { it.second - it.first })
    var offset = 0
    kept.forEach { (start, end) ->
        copyInto(result, offset, start, end)
        offset += end - start
    }
    return result
}

private inline fun ByteArray.forEachNalUnit(action: (header: Int, end: Int) -> Unit) {
    var index = 0
    var currentHeader = -1
    while (index + 2 < size) {
        val startCodeLen = when {
            this[index] == 0.toByte() && this[index + 1] == 0.toByte() && this[index + 2] == 1.toByte() -> 3
            index + 3 < size && this[index] == 0.toByte() && this[index + 1] == 0.toByte() &&
                this[index + 2] == 0.toByte() && this[index + 3] == 1.toByte() -> 4
            else -> 0
        }
        if (startCodeLen > 0) {
            if (currentHeader in 0 until index) action(currentHeader, index)
            currentHeader = index + startCodeLen
            index = currentHeader
        } else index++
    }
    if (currentHeader in 0 until size) action(currentHeader, size)
}

/** Reads slice_type (second ue(v) field of slice_header) after stripping H.264 emulation-prevention bytes. */
private fun ByteArray.readSliceType(start: Int, end: Int): Int? {
    if (start >= end) return null
    val rbsp = ByteArray(minOf(16, end - start))
    var count = 0
    var zeros = 0
    var i = start
    while (i < end && count < rbsp.size) {
        val b = this[i++]
        if (zeros >= 2 && b == 3.toByte()) {
            zeros = 0
            continue
        }
        rbsp[count++] = b
        zeros = if (b == 0.toByte()) zeros + 1 else 0
    }
    val reader = BitReader(rbsp, count)
    reader.readUe() ?: return null // first_mb_in_slice
    return reader.readUe() // slice_type
}

private class BitReader(private val bytes: ByteArray, private val length: Int) {
    private var bitOffset = 0

    private fun readBit(): Int? {
        val byteIndex = bitOffset ushr 3
        if (byteIndex >= length) return null
        val shift = 7 - (bitOffset and 7)
        bitOffset++
        return (bytes[byteIndex].toInt() ushr shift) and 1
    }

    fun readUe(): Int? {
        var leadingZeros = 0
        while (true) {
            val bit = readBit() ?: return null
            if (bit == 1) break
            if (++leadingZeros > 24) return null
        }
        if (leadingZeros == 0) return 0
        var value = 1
        repeat(leadingZeros) {
            val bit = readBit() ?: return null
            value = (value shl 1) or bit
        }
        return value - 1
    }
}
