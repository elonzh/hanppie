package cn.elonzh.hanppie.robot.media

/** S1-verified Annex-B: group slices into complete access units for Android MediaCodec. */
class H264AccessUnits {
    private var bytes = byteArrayOf()
    private var hasSlice = false
    fun reset() { bytes = byteArrayOf(); hasSlice = false }
    fun accept(nal: ByteArray): ByteArray? {
        val offset = if (nal.size > 2 && nal[2] == 1.toByte()) 3 else 4
        if (nal.size <= offset) return null
        val type = nal[offset].toInt() and 31
        val slice = type in 1..5
        // first_mb_in_slice == 0 has Exp-Golomb code '1', including before emulation prevention.
        val firstSlice = slice && nal.size > offset+1 && (nal[offset+1].toInt() and 128) != 0
        val boundary = hasSlice && (firstSlice || type in listOf(7,8,9))
        val completed = if (boundary) bytes else null
        if (boundary || bytes.size + nal.size > 2_000_000) reset()
        bytes += nal
        hasSlice = hasSlice || slice
        return completed
    }
}

/** Complete Annex-B access unit paired with active SPS/PPS and keyframe recovery metadata. */
class H264VideoFrame(
    val bytes: ByteArray,
    val sps: ByteArray,
    val pps: ByteArray,
    val keyFrame: Boolean,
    val configChanged: Boolean,
    val refreshComplete: Boolean = true,
) {
    fun withParameterSets(): ByteArray {
        val prefixSps = if (containsAnnexBNalType(bytes, 7)) null else sps
        val prefixPps = if (containsAnnexBNalType(bytes, 8)) null else pps
        if (prefixSps == null && prefixPps == null) return bytes
        val total = (prefixSps?.size ?: 0) + (prefixPps?.size ?: 0) + bytes.size
        return ByteArray(total).also { out ->
            var offset = 0
            prefixSps?.let { it.copyInto(out, offset); offset += it.size }
            prefixPps?.let { it.copyInto(out, offset); offset += it.size }
            bytes.copyInto(out, offset)
        }
    }
}

/**
 * Assembles raw UDP Annex-B chunks and suppresses inter-frames until a clean recovery point
 * (IDR, full intra frame, or the leading I-slice frame of a GDR refresh wave) after start or discontinuity.
 */
class H264FrameAssembler {
    private val parser = AnnexB()
    private val units = H264AccessUnits()
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var waitingForKeyFrame = true
    private var configChanged = true
    private var refreshedSlices: BooleanArray? = null

    fun reset(clearParameterSets: Boolean = false) {
        parser.reset()
        units.reset()
        waitingForKeyFrame = true
        refreshedSlices = null
        if (clearParameterSets) {
            sps = null
            pps = null
            configChanged = true
        }
    }

    fun accept(chunk: ByteArray): List<H264VideoFrame> = buildList {
        for (nal in parser.accept(chunk)) {
            val offset = if (nal.size > 2 && nal[2] == 1.toByte()) 3 else 4
            if (nal.size <= offset) continue
            val type = nal[offset].toInt() and 31
            // units.accept(nal) flushes the access unit that ended before nal, so evaluate it against the active parameter sets first.
            val frame = units.accept(nal)
            if (frame != null) {
                val activeSps = sps
                val activePps = pps
                if (activeSps != null && activePps != null) {
                    val sliceIntraFlags = annexBSliceIntraFlags(frame)
                    val fullIntra = sliceIntraFlags.isNotEmpty() && sliceIntraFlags.all { it }
                    val keyFrame = fullIntra || (sliceIntraFlags.firstOrNull() == true)
                    if (!waitingForKeyFrame || keyFrame) {
                        val openedRecovery = waitingForKeyFrame
                        waitingForKeyFrame = false
                        if (fullIntra) {
                            refreshedSlices = null
                        } else if (openedRecovery) {
                            // Rolling GDR waves (e.g. S1's 5-slice IPPPP..PPPPI cycle) need every slice
                            // to intra-refresh before the decoded picture is free of unrefreshed bands.
                            val wave = BooleanArray(sliceIntraFlags.size) { sliceIntraFlags[it] }
                            refreshedSlices = if (wave.all { it }) null else wave
                        } else {
                            val activeWave = refreshedSlices
                            if (activeWave != null) {
                                if (sliceIntraFlags.size == activeWave.size) {
                                    for (index in sliceIntraFlags.indices) {
                                        if (sliceIntraFlags[index]) activeWave[index] = true
                                    }
                                    if (activeWave.all { it }) refreshedSlices = null
                                }
                            }
                        }
                        add(
                            H264VideoFrame(
                                bytes = frame,
                                sps = activeSps,
                                pps = activePps,
                                keyFrame = keyFrame,
                                configChanged = configChanged,
                                refreshComplete = refreshedSlices == null,
                            ),
                        )
                        configChanged = false
                    }
                }
            }
            if (type == 7 && !sps.contentEquals(nal)) {
                sps = nal
                pps = null
                configChanged = true
                waitingForKeyFrame = true
                refreshedSlices = null
            } else if (type == 8 && !pps.contentEquals(nal)) {
                pps = nal
                configChanged = true
                waitingForKeyFrame = true
                refreshedSlices = null
            }
        }
    }
}

private fun annexBSliceIntraFlags(bytes: ByteArray): List<Boolean> = buildList {
    forEachAnnexBNalUnit(bytes) { header, end ->
        when (bytes[header].toInt() and 31) {
            5 -> add(true)
            in 1..4 -> {
                val sliceType = readH264SliceType(bytes, header + 1, end)
                add(sliceType == 2 || sliceType == 4 || sliceType == 7 || sliceType == 9)
            }
        }
    }
}

/** Counts slice NAL units (types 1..5) in an Annex-B access unit. */
fun countAnnexBSlices(bytes: ByteArray): Int {
    var count = 0
    forEachAnnexBNalUnit(bytes) { header, _ ->
        if ((bytes[header].toInt() and 31) in 1..5) count++
    }
    return count
}

/** True when the Annex-B byte stream contains a NAL unit of the given type. */
fun containsAnnexBNalType(bytes: ByteArray, expected: Int): Boolean {
    forEachAnnexBNalUnit(bytes) { header, _ ->
        if ((bytes[header].toInt() and 31) == expected) return true
    }
    return false
}

/**
 * True when an Annex-B access unit is a completely self-contained intra picture:
 * an IDR picture (NAL type 5) or a non-IDR picture whose slices are all I/SI.
 * Unlike [isAnnexBRecoveryFrame], partial rolling-GDR frames (e.g. IPPPP) return false.
 */
fun isAnnexBFullIntraFrame(bytes: ByteArray): Boolean {
    var hasSlice = false
    var allIntra = true
    forEachAnnexBNalUnit(bytes) { header, end ->
        when (bytes[header].toInt() and 31) {
            5 -> return true
            in 1..4 -> {
                hasSlice = true
                val sliceType = readH264SliceType(bytes, header + 1, end)
                if (sliceType !in listOf(2, 4, 7, 9)) allIntra = false
            }
        }
    }
    return hasSlice && allIntra
}

/**
 * True when an Annex-B access unit starts a clean decode/recovery point:
 * - an IDR picture (NAL type 5),
 * - a non-IDR full intra picture (NAL type 1..4 with I/SI slices), or
 * - the start frame of a rolling Gradual Decoder Refresh (GDR) wave whose leading slice is I/SI
 *   (e.g. RoboMaster S1's 5-frame IPPPP -> PIPPP -> PPIPP -> PPPIP -> PPPPI refresh cycle).
 *
 * Mid-GDR frames (PIPPP..PPPPI) and pure inter-frames (PPP) have a non-intra leading slice and return false.
 */
fun isAnnexBRecoveryFrame(bytes: ByteArray): Boolean {
    var firstSliceIntra: Boolean? = null
    forEachAnnexBNalUnit(bytes) { header, end ->
        when (bytes[header].toInt() and 31) {
            5 -> return true
            in 1..4 -> {
                if (firstSliceIntra == null) {
                    val sliceType = readH264SliceType(bytes, header + 1, end)
                    firstSliceIntra = sliceType == 2 || sliceType == 4 || sliceType == 7 || sliceType == 9
                }
            }
        }
    }
    return firstSliceIntra == true
}

private inline fun forEachAnnexBNalUnit(bytes: ByteArray, action: (header: Int, end: Int) -> Unit) {
    var index = 0
    var currentHeader = -1
    while (index + 2 < bytes.size) {
        val startCodeLen = when {
            bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte() && bytes[index + 2] == 1.toByte() -> 3
            index + 3 < bytes.size && bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte() &&
                bytes[index + 2] == 0.toByte() && bytes[index + 3] == 1.toByte() -> 4
            else -> 0
        }
        if (startCodeLen > 0) {
            if (currentHeader in 0 until index) action(currentHeader, index)
            currentHeader = index + startCodeLen
            index = currentHeader
        } else index++
    }
    if (currentHeader in 0 until bytes.size) action(currentHeader, bytes.size)
}

/** Reads slice_type (second ue(v) field of slice_header) after stripping H.264 emulation-prevention bytes. */
private fun readH264SliceType(bytes: ByteArray, start: Int, end: Int): Int? {
    if (start >= end) return null
    val rbsp = ByteArray(minOf(16, end - start))
    var count = 0
    var zeros = 0
    var i = start
    while (i < end && count < rbsp.size) {
        val b = bytes[i++]
        if (zeros >= 2 && b == 3.toByte()) {
            zeros = 0
            continue
        }
        rbsp[count++] = b
        zeros = if (b == 0.toByte()) zeros + 1 else 0
    }
    val reader = H264BitReader(rbsp, count)
    reader.readUe() ?: return null // first_mb_in_slice
    return reader.readUe() // slice_type
}

private class H264BitReader(private val bytes: ByteArray, private val length: Int) {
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
