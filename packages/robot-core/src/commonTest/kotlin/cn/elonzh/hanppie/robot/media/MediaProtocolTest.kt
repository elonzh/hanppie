package cn.elonzh.hanppie.robot.media

import cn.elonzh.hanppie.robot.protocol.hex
import cn.elonzh.hanppie.robot.protocol.hexBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaProtocolTest {
    @Test
    fun speakerUploadPayloadsMatchRecoveredTransport() {
        assertEquals("000000010002002c010000000000000000", SpeakerAudio.start(2, 300).hex())
        assertEquals("00030000000300010203", SpeakerAudio.block(byteArrayOf(1, 2, 3), 3).hex())
        assertEquals("0b040000010001000001", SpeakerAudio.playPayload.hex())
    }

    @Test
    fun fragmentedAnnexBAndMultiSliceFrames() {
        val parser = AnnexB()
        assertTrue(parser.accept("0000".hexBytes()).isEmpty())
        val nals = parser.accept("00016580000001654000000001618000000109f0".hexBytes())
        assertEquals(3, nals.size)
        val frames = H264AccessUnits()
        assertNull(frames.accept(nals[0]))
        assertNull(frames.accept(nals[1]))
        assertContentEquals(nals[0] + nals[1], frames.accept(nals[2]))
    }

    @Test
    fun frameAssemblerGatesInterFramesUntilCleanIdrAndTracksConfigChanges() {
        val assembler = H264FrameAssembler()
        val sps1 = "000000016742001e".hexBytes()
        val pps1 = "0000000168ce3c80".hexBytes()
        val sps2 = "0000000167420028".hexBytes()
        val pps2 = "0000000168ce3c81".hexBytes()
        val idr = "000000016580aa".hexBytes()
        val pFrame = "000000016180bb".hexBytes()
        val aud = "0000000109f0".hexBytes()

        // Mid-GOP inter-frames before any IDR must be dropped even after SPS/PPS arrive.
        assertTrue(assembler.accept(pFrame + sps1 + pps1 + pFrame + pFrame).isEmpty())

        // First clean IDR passes through with configChanged=true, followed by normal P-frames.
        val initial = assembler.accept(idr + pFrame + aud + aud)
        assertEquals(2, initial.size)
        assertTrue(initial[0].keyFrame)
        assertTrue(initial[0].configChanged)
        assertContentEquals(sps1, initial[0].sps)
        assertContentEquals(pps1, initial[0].pps)
        assertContentEquals(sps1 + pps1 + idr, initial[0].withParameterSets())
        assertFalse(initial[1].keyFrame)
        assertFalse(initial[1].configChanged)

        // After a discontinuity reset, P-frames are suppressed until the next IDR; cached SPS/PPS remain usable.
        assembler.reset()
        val recovered = assembler.accept(pFrame + pFrame + idr + aud + aud)
        assertEquals(1, recovered.size)
        assertTrue(recovered[0].keyFrame)
        assertFalse(recovered[0].configChanged)
        assertContentEquals(sps1 + pps1 + idr, recovered[0].withParameterSets())

        // Changing SPS invalidates the previous PPS and waits for matching PPS + IDR.
        assertTrue(assembler.accept(sps2 + idr + pFrame).isEmpty())
        val resized = assembler.accept(pps2 + idr + aud + aud)
        assertEquals(1, resized.size)
        assertTrue(resized[0].keyFrame)
        assertTrue(resized[0].configChanged)
        assertContentEquals(sps2, resized[0].sps)
        assertContentEquals(pps2, resized[0].pps)
    }

    @Test
    fun videoResolutionsMapToExpectedDimensionsAndPayloads() {
        assertEquals("0403000000", VideoResolution.R720P.payloadHex)
        assertEquals(1280, VideoResolution.R720P.width)
        assertEquals(720, VideoResolution.R720P.height)
        assertEquals("0a03000000", VideoResolution.R1080P.payloadHex)
        assertEquals(1920, VideoResolution.R1080P.width)
        assertEquals(1080, VideoResolution.R1080P.height)
        assertEquals(VideoResolution.R720P, VideoResolution.fromId("720p"))
        assertEquals(VideoResolution.R1080P, VideoResolution.fromId("1080p"))
        assertEquals(VideoResolution.R720P, VideoResolution.fromId("unknown"))
    }
}
