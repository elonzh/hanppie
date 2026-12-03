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

/** Assembles raw UDP Annex-B chunks and suppresses inter-frames until a clean IDR after start or discontinuity. */
class H264FrameAssembler {
    private val parser = AnnexB()
    private val units = H264AccessUnits()
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var waitingForKeyFrame = true
    private var configChanged = true

    fun reset(clearParameterSets: Boolean = false) {
        parser.reset()
        units.reset()
        waitingForKeyFrame = true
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
            if (type == 7 && !sps.contentEquals(nal)) {
                sps = nal
                pps = null
                configChanged = true
                waitingForKeyFrame = true
            } else if (type == 8 && !pps.contentEquals(nal)) {
                pps = nal
                configChanged = true
                waitingForKeyFrame = true
            }
            val frame = units.accept(nal) ?: continue
            val activeSps = sps ?: continue
            val activePps = pps ?: continue
            val keyFrame = containsAnnexBNalType(frame, 5)
            if (waitingForKeyFrame) {
                if (!keyFrame) continue
                waitingForKeyFrame = false
            }
            add(H264VideoFrame(frame, activeSps, activePps, keyFrame, configChanged))
            configChanged = false
        }
    }
}

internal fun containsAnnexBNalType(bytes: ByteArray, expected: Int): Boolean {
    var index = 0
    while (index + 3 < bytes.size) {
        val start = when {
            bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte() && bytes[index + 2] == 1.toByte() -> index + 3
            index + 4 < bytes.size && bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte() &&
                bytes[index + 2] == 0.toByte() && bytes[index + 3] == 1.toByte() -> index + 4
            else -> { index++; continue }
        }
        if ((bytes[start].toInt() and 31) == expected) return true
        index = start + 1
    }
    return false
}
