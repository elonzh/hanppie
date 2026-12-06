package cn.elonzh.hanppie.ui.robot.remote

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class H264RecordingTest {
    @Test fun codecConfigIsKeptInTrackFormatAndRemovedFromSamples() {
        val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1)
        val pps = byteArrayOf(0, 0, 1, 0x68, 2)
        val idr = byteArrayOf(0, 0, 0, 1, 0x65, 3, 4)
        val sample = sps + pps + idr

        val stripped = sample.withoutNalTypes(setOf(7, 8))

        assertContentEquals(idr, stripped)
        assertTrue(stripped.hasNalType(5))
        assertTrue(stripped.isIntraFrame())
        assertFalse(stripped.hasNalType(7))
        assertTrue(byteArrayOf(0, 0, 1, 0x65).hasNalType(5))
    }

    @Test fun nonIdrAndGdrStartFramesAreRecognizedAsSyncSamples() {
        // NAL type 1 (0x41), first_mb_in_slice=0 ('1'), slice_type=2 ('011') -> 0xB0
        val iSlice2 = byteArrayOf(0, 0, 0, 1, 0x41, 0xB0.toByte(), 0x00)
        // NAL type 1 (0x41), first_mb_in_slice=0 ('1'), slice_type=7 ('0001000') -> 0x88
        val iSlice7 = byteArrayOf(0, 0, 1, 0x41, 0x88.toByte(), 0x00)
        // Multi-slice non-IDR I-frame (second slice has first_mb_in_slice=1 '010', slice_type=2 '011' -> 010_011_00 = 0x4C)
        val multiSliceI = iSlice2 + byteArrayOf(0, 0, 0, 1, 0x41, 0x4C, 0x00)
        // RoboMaster S1 GDR wave start: leading I-slice followed by trailing P-slice (IPPPP)
        val pSliceTrailing = byteArrayOf(0, 0, 0, 1, 0x21, 0x00, 0x25, 0x8C.toByte(), 0x08)
        val gdrStart = iSlice2 + pSliceTrailing

        assertTrue(iSlice2.isIntraFrame())
        assertTrue(iSlice7.isIntraFrame())
        assertTrue(multiSliceI.isIntraFrame())
        assertTrue(gdrStart.isIntraFrame())

        assertTrue(iSlice2.isFullIntraFrame())
        assertTrue(iSlice7.isFullIntraFrame())
        assertTrue(multiSliceI.isFullIntraFrame())
        assertFalse(gdrStart.isFullIntraFrame())
    }

    @Test fun interAndMidGdrFramesAreNotRecognizedAsSyncSamples() {
        // NAL type 1, first_mb_in_slice=0 ('1'), slice_type=0 ('1') -> 0xC0 (P-slice)
        val pSlice0 = byteArrayOf(0, 0, 0, 1, 0x41, 0xC0.toByte(), 0x00)
        // NAL type 1, first_mb_in_slice=0 ('1'), slice_type=5 ('00110') -> 0x98 (all-P slice)
        val pSlice5 = byteArrayOf(0, 0, 0, 1, 0x41, 0x98.toByte(), 0x00)
        // Mid-GDR frame (PIPPP): leading P-slice followed by trailing I-slice
        val iSliceTrailing = byteArrayOf(0, 0, 0, 1, 0x41, 0x4C, 0x00)
        val midGdr = pSlice0 + iSliceTrailing
        val audOnly = byteArrayOf(0, 0, 0, 1, 0x09, 0x10)

        assertFalse(pSlice0.isIntraFrame())
        assertFalse(pSlice5.isIntraFrame())
        assertFalse(midGdr.isIntraFrame())
        assertFalse(audOnly.isIntraFrame())
    }

    @Test fun emulationPreventionBytesAreSkippedWhenReadingSliceType() {
        // first_mb_in_slice = 65535 (16 leading zeros, then '1' + 16 zeros? No: 16 leading zeros = 00 00,
        // followed by 0x03 emulation prevention byte, then 1_0000_0000_0000_0000 = 65535, then slice_type=2 '011').
        // Bit stream before EPB: 00000000 00000000 10000000 00000000 00110000
        // With EPB after 00 00: 00 00 03 80 00 30 -> RBSP = 00 00 80 00 30
        // Let's trace RBSP 00 00 80 00 30:
        // bits 0..15: 16 zeros
        // bit 16: 1 (first_mb_in_slice has 16 following bits: bits 17..32 = 16 zeros -> value = 2^16 - 1 = 65535)
        // bits 33..35: 0 1 1 -> slice_type = 2!
        // Byte 0 = 0x00, Byte 1 = 0x00, Byte 2 = 0x80 (bit16=1, bits17..23=0), Byte 3 = 0x00 (bits24..31=0),
        // Byte 4 = bit32=0, bit33=0, bit34=1, bit35=1, rest 0 -> 0011_0000 = 0x30!
        val withEpb = byteArrayOf(0, 0, 0, 1, 0x41, 0x00, 0x00, 0x03, 0x80.toByte(), 0x00, 0x30)
        assertTrue(withEpb.isIntraFrame())
    }
}
