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
        assertTrue(initial[0].refreshComplete)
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
    fun frameAssemblerOpensAndRecoversOnGdrAndNonIdrIntraFrames() {
        val assembler = H264FrameAssembler()
        val sps = "00000001274d6029da01".hexBytes()
        val pps = "00000001280206e04720".hexBytes()
        // NAL type 1, first_mb_in_slice=0 ('1'), slice_type=0 ('1') -> 0xC0 (P-slice)
        val pSlice0 = "0000000121c08000".hexBytes()
        // NAL type 1, first_mb_in_slice=1200, slice_type=0 (trailing P-slice as emitted by RoboMaster S1)
        val pSlice1 = "000000012100258c0808".hexBytes()
        // NAL type 1, first_mb_in_slice=0 ('1'), slice_type=2 ('011') -> 0xB0 (leading I-slice)
        val iSlice0 = "0000000121b02058".hexBytes()
        // NAL type 1, first_mb_in_slice=1 ('010'), slice_type=2 ('011') -> 0x4C (trailing I-slice)
        val iSlice1 = "00000001214c00".hexBytes()
        val aud = "000000010910".hexBytes()

        val pFrame = pSlice0 + pSlice1 + aud
        // RoboMaster S1 GDR refresh wave: IPPPP starts recovery, PIPPP is mid-wave (must NOT open recovery).
        val gdrStart = iSlice0 + pSlice1 + aud
        val gdrMid = pSlice0 + iSlice1 + aud

        // Inter-frames and mid-GDR frames before GDR wave start must be suppressed.
        assertTrue(assembler.accept(pFrame + sps + pps + pFrame + gdrMid).isEmpty())

        // GDR wave start (leading I-slice) opens decoding; refreshComplete becomes true only once all slices refresh.
        val initial = assembler.accept(gdrStart + gdrMid + pFrame + aud)
        assertEquals(3, initial.size)
        assertTrue(initial[0].keyFrame)
        assertTrue(initial[0].configChanged)
        assertFalse(initial[0].refreshComplete)
        assertContentEquals(sps + pps + aud + iSlice0 + pSlice1, initial[0].withParameterSets())
        assertFalse(initial[1].keyFrame)
        assertFalse(initial[1].configChanged)
        assertTrue(initial[1].refreshComplete)
        assertFalse(initial[2].keyFrame)
        assertTrue(initial[2].refreshComplete)

        // Discontinuity recovery ignores mid-GDR frames and resumes cleanly on the next GDR wave start.
        assembler.reset()
        val recovered = assembler.accept(pFrame + gdrMid + gdrStart + aud)
        assertEquals(1, recovered.size)
        assertTrue(recovered[0].keyFrame)
        assertFalse(recovered[0].configChanged)
        assertFalse(recovered[0].refreshComplete)
        assertContentEquals(sps + pps + aud + iSlice0 + pSlice1, recovered[0].withParameterSets())

        // A pure P-frame following GDR wave start must NOT satisfy the remaining slice refresh.
        val pureP = assembler.accept(pFrame + aud)
        assertEquals(1, pureP.size)
        assertFalse(pureP[0].refreshComplete)
        val completed = assembler.accept(gdrMid + aud)
        assertEquals(1, completed.size)
        assertTrue(completed[0].refreshComplete)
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
