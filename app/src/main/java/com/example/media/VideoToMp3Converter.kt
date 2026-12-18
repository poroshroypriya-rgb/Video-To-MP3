package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.R
import com.example.model.AudioInputInfo
import com.example.model.ConversionStage
import com.example.model.ConversionState
import com.example.model.SavedMp3
import com.example.model.VideoInfo
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.min

object VideoToMp3Converter {

    suspend fun inspectVideo(context: Context, uri: Uri): VideoInfo = withContext(Dispatchers.IO) {
        var displayName = "video_${System.currentTimeMillis()}"
        var sizeBytes = 0L

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        var durationMs = 0L
        var thumbnail: Bitmap? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val frame = retriever.getFrameAtTime(
                min(1_000_000L, (durationMs * 1000L) / 4L),
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
            thumbnail = frame?.let { scaleBitmap(it, 480) }
        } catch (_: Exception) {
            // Best-effort metadata retrieval
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        var hasAudio = false
        var sampleRate = 44100
        var channelCount = 2
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    hasAudio = true
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (durationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        } catch (_: Exception) {
            // Ignore; handled by hasAudio check
        } finally {
            extractor.release()
        }

        val baseName = displayName.substringBeforeLast('.').ifBlank { "audio_${System.currentTimeMillis()}" }
        VideoInfo(
            uri = uri,
            displayName = displayName,
            baseName = baseName,
            durationMs = durationMs.coerceAtLeast(0L),
            sizeBytes = sizeBytes,
            thumbnail = thumbnail,
            hasAudioTrack = hasAudio,
            sampleRate = sampleRate,
            channelCount = channelCount,
        )
    }

    suspend fun convertToMp3(
        context: Context,
        videoUri: Uri,
        outputBaseName: String,
        bitrateKbps: Int,
        startMs: Long,
        endMs: Long,
        totalVideoDurationMs: Long,
        onProgress: (Float, ConversionStage) -> Unit,
    ): SavedMp3 = withContext(Dispatchers.IO) {
        val sanitizedName = sanitizeFilename(outputBaseName).ifBlank {
            "audio_${System.currentTimeMillis()}"
        }
        val tempMp3File = File(context.cacheDir, "conv_${System.currentTimeMillis()}.mp3")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var lame: Lame? = null
        var gfp: LameGlobalFlags? = null
        var outStream: BufferedOutputStream? = null

        try {
            onProgress(0.02f, ConversionStage.DECODING)
            extractor.setDataSource(context, videoUri, null)

            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = format
                    break
                }
            }

            if (audioTrackIndex < 0 || trackFormat == null) {
                throw IllegalStateException(context.getString(R.string.error_no_audio_track))
            }

            extractor.selectTrack(audioTrackIndex)
            val startUs = (startMs.coerceAtLeast(0L)) * 1000L
            val trackDurationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                totalVideoDurationMs * 1000L
            }
            val effectiveEndUs = if (endMs > startMs) {
                min(endMs * 1000L, if (trackDurationUs > 0L) trackDurationUs else endMs * 1000L)
            } else {
                trackDurationUs
            }
            val progressSpanUs = (effectiveEndUs - startUs).coerceAtLeast(1_000_000L)

            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException(context.getString(R.string.error_no_audio_track))
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(trackFormat, null, null, 0)
            decoder.start()

            outStream = BufferedOutputStream(FileOutputStream(tempMp3File), 32 * 1024)

            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            var lameInitialized = false
            var outChannels = 2
            var mp3Buffer = ByteArray(16384)

            fun ensureLameInitialized() {
                if (lameInitialized) return
                val engine = createWiredLame()
                val flags = engine.lame_init()
                outChannels = if (channelCount <= 1) 1 else 2
                flags.in_samplerate = sampleRate
                flags.out_samplerate = sampleRate
                flags.num_channels = outChannels
                flags.brate = bitrateKbps
                flags.quality = 2
                flags.mode = if (outChannels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
                flags.VBR = VbrMode.vbr_off
                flags.bWriteVbrTag = false
                flags.write_id3tag_automatic = false
                val initResult = engine.lame_init_params(flags)
                if (initResult < 0) {
                    engine.lame_close(flags)
                    throw IllegalStateException("LAME initialization failed: $initResult")
                }
                lame = engine
                gfp = flags
                lameInitialized = true
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var encodedFrames = 0

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val sampleTimeUs = extractor.sampleTime
                                if (effectiveEndUs > 0L && sampleTimeUs > effectiveEndUs) {
                                    decoder.queueInputBuffer(
                                        inIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(inIndex, 0, sampleSize, sampleTimeUs, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        ensureLameInitialized()
                    }

                    outIndex >= 0 -> {
                        val outBuffer = decoder.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            val ptsUs = bufferInfo.presentationTimeUs
                            val withinTrim = ptsUs >= startUs - 50_000L &&
                                (effectiveEndUs <= 0L || ptsUs <= effectiveEndUs + 50_000L)

                            if (withinTrim) {
                                ensureLameInitialized()
                                val engine = lame!!
                                val flags = gfp!!

                                outBuffer.position(bufferInfo.offset)
                                outBuffer.limit(bufferInfo.offset + bufferInfo.size)

                                val (leftPcm, rightPcm, samplesPerChannel) = extractPcmSamples(
                                    buffer = outBuffer,
                                    byteCount = bufferInfo.size,
                                    channelCount = channelCount.coerceAtLeast(1),
                                    pcmEncoding = pcmEncoding,
                                )

                                if (samplesPerChannel > 0) {
                                    val neededMp3Size = (1.25 * samplesPerChannel + 7200).toInt()
                                    if (mp3Buffer.size < neededMp3Size) {
                                        mp3Buffer = ByteArray(neededMp3Size)
                                    }
                                    val encodedBytes = engine.lame_encode_buffer_int(
                                        flags,
                                        leftPcm,
                                        rightPcm,
                                        samplesPerChannel,
                                        mp3Buffer,
                                        0,
                                        mp3Buffer.size,
                                    )
                                    if (encodedBytes > 0) {
                                        outStream.write(mp3Buffer, 0, encodedBytes)
                                    }
                                    encodedFrames++
                                    val rawProgress = ((ptsUs - startUs).toFloat() / progressSpanUs.toFloat())
                                        .coerceIn(0.05f, 0.92f)
                                    onProgress(
                                        rawProgress,
                                        if (encodedFrames < 3) ConversionStage.DECODING else ConversionStage.ENCODING,
                                    )
                                }
                            }
                        }

                        decoder.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (lame != null && gfp != null) {
                val flushedBytes = lame!!.lame_encode_flush(gfp!!, mp3Buffer, 0, mp3Buffer.size)
                if (flushedBytes > 0) {
                    outStream.write(mp3Buffer, 0, flushedBytes)
                }
            }
            outStream.flush()
            outStream.close()
            outStream = null

            if (!tempMp3File.exists() || tempMp3File.length() == 0L) {
                throw IllegalStateException(context.getString(R.string.error_conversion_failed))
            }

            onProgress(0.96f, ConversionStage.SAVING)
            val savedDurationMs = if (endMs > startMs) {
                endMs - startMs
            } else {
                totalVideoDurationMs.coerceAtLeast(0L)
            }
            val savedMp3 = Mp3StorageManager.saveMp3ToDevice(
                context = context,
                tempMp3File = tempMp3File,
                desiredBaseName = sanitizedName,
                durationMs = savedDurationMs,
            )
            onProgress(1.0f, ConversionStage.SAVING)
            savedMp3
        } finally {
            try {
                outStream?.close()
            } catch (_: Exception) {
            }
            try {
                if (lame != null && gfp != null) {
                    lame!!.lame_close(gfp!!)
                }
            } catch (_: Exception) {
            }
            try {
                decoder?.stop()
            } catch (_: Exception) {
            }
            try {
                decoder?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            if (tempMp3File.exists()) {
                tempMp3File.delete()
            }
        }
    }

    private fun createWiredLame(): Lame {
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
        return lame
    }

    private data class PcmPlanarChunk(
        val left: IntArray,
        val right: IntArray,
        val samplesPerChannel: Int,
    )

    private fun extractPcmSamples(
        buffer: ByteBuffer,
        byteCount: Int,
        channelCount: Int,
        pcmEncoding: Int,
    ): PcmPlanarChunk {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSample = when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> 2
        }
        val frameSize = bytesPerSample * channelCount
        val samplesPerChannel = byteCount / frameSize
        if (samplesPerChannel <= 0) {
            return PcmPlanarChunk(IntArray(0), IntArray(0), 0)
        }

        val left = IntArray(samplesPerChannel)
        val right = IntArray(samplesPerChannel)

        for (i in 0 until samplesPerChannel) {
            var lVal = 0
            var rVal = 0
            for (ch in 0 until channelCount) {
                val sampleScaled = when (pcmEncoding) {
                    AudioFormat.ENCODING_PCM_FLOAT -> {
                        val f = dup.float.coerceIn(-1.0f, 1.0f)
                        (f * 32767.0f).toInt() shl 16
                    }
                    AudioFormat.ENCODING_PCM_8BIT -> {
                        val b = (dup.get().toInt() and 0xFF) - 128
                        (b shl 8) shl 16
                    }
                    else -> {
                        dup.short.toInt() shl 16
                    }
                }
                if (ch == 0) {
                    lVal = sampleScaled
                    rVal = sampleScaled
                } else if (ch == 1) {
                    rVal = sampleScaled
                }
            }
            left[i] = lVal
            right[i] = rVal
        }
        return PcmPlanarChunk(left, right, samplesPerChannel)
    }

    private fun scaleBitmap(source: Bitmap, maxDim: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDim && height <= maxDim) return source
        val scale = min(maxDim.toFloat() / width, maxDim.toFloat() / height)
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    suspend fun inspectAudio(context: Context, uri: Uri): AudioInputInfo = withContext(Dispatchers.IO) {
        var displayName = "audio_${System.currentTimeMillis()}.mp3"
        var sizeBytes = 0L

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        if (sizeBytes <= 0L) {
            try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            } catch (_: Exception) {
            }
        }

        val mime = context.contentResolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        val baseName = displayName.substringBeforeLast('.').ifBlank { "audio_${System.currentTimeMillis()}" }

        AudioInputInfo(
            uri = uri,
            displayName = displayName,
            baseName = baseName,
            durationMs = durationMs.coerceAtLeast(0L),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            mimeType = mime,
        )
    }

    suspend fun prepareAudioBytesForAi(
        context: Context,
        audioInfo: AudioInputInfo,
        maxBytes: Int = 13_500_000,
    ): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val rawBytes = context.contentResolver.openInputStream(audioInfo.uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("অডিও ফাইল পড়া যায়নি।")

        if (rawBytes.size <= maxBytes) {
            val supportedMime = when (audioInfo.mimeType.lowercase()) {
                "audio/mp3", "audio/mpeg", "audio/mp4", "audio/m4a",
                "audio/aac", "audio/wav", "audio/ogg", "audio/opus",
                "audio/flac", "audio/webm",
                -> audioInfo.mimeType
                else -> "audio/mpeg"
            }
            return@withContext rawBytes to supportedMime
        }

        // Compress large MP3/audio to lightweight 48 kbps mono MP3 to stay under Gemini 20 MB inline limit
        val tempFile = File(context.cacheDir, "ai_comp_${System.currentTimeMillis()}.mp3")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var lame: Lame? = null
        var gfp: LameGlobalFlags? = null
        var outStream: BufferedOutputStream? = null

        try {
            extractor.setDataSource(context, audioInfo.uri, null)
            var audioTrack = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || trackFormat == null) {
                throw IllegalStateException(context.getString(R.string.error_no_audio_track))
            }
            extractor.selectTrack(audioTrack)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(trackFormat, null, null, 0)
            decoder.start()

            outStream = BufferedOutputStream(FileOutputStream(tempFile), 32 * 1024)
            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var lameInitialized = false
            var mp3Buffer = ByteArray(16384)

            fun initMonoLame() {
                if (lameInitialized) return
                val engine = createWiredLame()
                val flags = engine.lame_init()
                flags.in_samplerate = sampleRate
                flags.out_samplerate = minOf(sampleRate, 24000)
                flags.num_channels = 1
                flags.brate = 48
                flags.quality = 5
                flags.mode = MPEGMode.MONO
                flags.VBR = VbrMode.vbr_off
                flags.bWriteVbrTag = false
                flags.write_id3tag_automatic = false
                engine.lame_init_params(flags)
                lame = engine
                gfp = flags
                lameInitialized = true
            }

            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            while (!outDone) {
                coroutineContext.ensureActive()
                if (!inDone) {
                    val idx = decoder.dequeueInputBuffer(10_000L)
                    if (idx >= 0) {
                        val buf = decoder.getInputBuffer(idx)
                        if (buf != null) {
                            val sz = extractor.readSampleData(buf, 0)
                            if (sz < 0) {
                                decoder.queueInputBuffer(idx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                decoder.queueInputBuffer(idx, 0, sz, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = decoder.outputFormat
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channelCount = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        initMonoLame()
                    }
                    outIdx >= 0 -> {
                        val buf = decoder.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            initMonoLame()
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val (left, right, nSamples) = extractPcmSamples(buf, info.size, channelCount.coerceAtLeast(1), pcmEncoding)
                            if (nSamples > 0) {
                                val mono = if (channelCount <= 1) left else IntArray(nSamples) { i ->
                                    ((left[i].toLong() + right[i].toLong()) / 2L).toInt()
                                }
                                val needed = (1.25 * nSamples + 7200).toInt()
                                if (mp3Buffer.size < needed) mp3Buffer = ByteArray(needed)
                                val encoded = lame!!.lame_encode_buffer_int(gfp!!, mono, mono, nSamples, mp3Buffer, 0, mp3Buffer.size)
                                if (encoded > 0) outStream.write(mp3Buffer, 0, encoded)
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                }
            }
            if (lame != null && gfp != null) {
                val flushed = lame!!.lame_encode_flush(gfp!!, mp3Buffer, 0, mp3Buffer.size)
                if (flushed > 0) outStream.write(mp3Buffer, 0, flushed)
            }
            outStream.flush()
            outStream.close()
            outStream = null

            val compressed = tempFile.readBytes()
            if (compressed.size > maxBytes) {
                throw IllegalStateException(context.getString(R.string.srt_error_too_large))
            }
            compressed to "audio/mpeg"
        } finally {
            try { outStream?.close() } catch (_: Exception) {}
            try { if (lame != null && gfp != null) lame!!.lame_close(gfp!!) } catch (_: Exception) {}
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun sanitizeFilename(raw: String): String {
        return raw.trim()
            .removeSuffix(".mp3")
            .removeSuffix(".MP3")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(80)
    }
}
