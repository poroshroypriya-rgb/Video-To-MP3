package com.example

import com.example.media.VideoToMp3Converter
import com.example.ui.formatDurationMs
import com.example.ui.formatFileSize
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class Mp3EncoderUnitTest {

    @Test
    fun jump3rLameEncodesSineWaveToValidMp3Frames() {
        val lame = Lame()
        val ga = GainAnalysis()
        val bs = BitStream()
        val p = Presets()
        val qupvt = QuantizePVT()
        val qu = Quantize()
        val vbr = VBRTag()
        val ver = Version()
        val id3 = ID3Tag()
        val rv = Reservoir()
        val tak = Takehiro()
        val mpg = MPGLib()
        val intf = Interface()
        val common = Common()

        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)

        val gfp = lame.lame_init()
        gfp.in_samplerate = 44100
        gfp.out_samplerate = 44100
        gfp.num_channels = 2
        gfp.brate = 192
        gfp.quality = 2
        gfp.mode = MPEGMode.JOINT_STEREO
        gfp.VBR = VbrMode.vbr_off
        gfp.bWriteVbrTag = false
        gfp.write_id3tag_automatic = false
        assertEquals(0, lame.lame_init_params(gfp))

        val nSamples = 4410
        val left = IntArray(nSamples)
        val right = IntArray(nSamples)
        for (i in 0 until nSamples) {
            val s = (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).toInt() shl 16
            left[i] = s
            right[i] = s
        }
        val mp3Buf = ByteArray(16384)
        val encoded = lame.lame_encode_buffer_int(gfp, left, right, nSamples, mp3Buf, 0, mp3Buf.size)
        val flushed = lame.lame_encode_flush(gfp, mp3Buf, encoded.coerceAtLeast(0), mp3Buf.size - encoded.coerceAtLeast(0))
        lame.lame_close(gfp)

        val totalBytes = encoded + flushed
        assertTrue("Expected encoded MP3 bytes > 500, got $totalBytes", totalBytes > 500)
        // MPEG Audio Frame Sync starts with 0xFF and top 3 bits of next byte set (0xE0)
        val b0 = mp3Buf[0].toInt() and 0xFF
        val b1 = mp3Buf[1].toInt() and 0xE0
        assertEquals(0xFF, b0)
        assertEquals(0xE0, b1)
    }

    @Test
    fun sanitizeFilenameAndFormattersWork() {
        assertEquals("my_song_title", VideoToMp3Converter.sanitizeFilename(" my/song:title.mp3 "))
        assertEquals("01:05", formatDurationMs(65_000L))
        assertEquals("1:01:05", formatDurationMs(3_665_000L))
        assertEquals("2.0 MB", formatFileSize(2L * 1024L * 1024L))
    }
}
