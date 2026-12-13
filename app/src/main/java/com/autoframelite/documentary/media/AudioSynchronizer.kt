package com.autoframelite.documentary.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decodes imported audio (MP3, WAV, M4A, AAC) and encodes it into a synchronized AAC MP4 track
 * clipped cleanly at [targetDurationMs] without altering playback speed or adding unintended silence.
 */
object AudioSynchronizer {

    private const val TIMEOUT_US = 10_000L
    private const val AAC_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
    private const val AAC_BITRATE = 192_000
    private val VALID_AAC_RATES = setOf(8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000)

    fun isAacEncoderAvailable(): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        return list.codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(AAC_MIME, ignoreCase = true) }
        }
    }

    fun processAudioToTempMp4(
        context: Context,
        audioUri: Uri,
        targetDurationMs: Long,
        outputAudioMp4: File,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ) {
        val targetDurationUs = targetDurationMs.coerceAtLeast(1L) * 1000L
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(context, audioUri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("Selected audio file has no decodable audio track.")
            }
            extractor.selectTrack(audioTrackIndex)

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Missing audio MIME type.")
            val srcSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            val targetSampleRate = if (srcSampleRate in VALID_AAC_RATES) srcSampleRate else 44100
            val targetChannels = srcChannels.coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val encodeFormat = MediaFormat.createAudioFormat(AAC_MIME, targetSampleRate, targetChannels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(AAC_MIME).apply {
                configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outputAudioMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrackIndex = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            var extractorDone = false
            var decoderDone = false
            var encoderInputDone = false
            var encoderDone = false

            var decodedSampleRate = srcSampleRate
            var decodedChannels = srcChannels
            var totalOutSampleFrames = 0L

            val pendingPcmQueue = ArrayDeque<ShortArray>()
            var activePcm: ShortArray? = null
            var activePcmOffset = 0

            while (!encoderDone) {
                if (isCancelled()) throw InterruptedException("Export cancelled during audio processing.")

                // 1. Feed extractor -> decoder
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        val sampleTimeUs = extractor.sampleTime
                        if (sampleSize < 0 || sampleTimeUs > targetDurationUs + 250_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2. Drain decoder -> PCM queue
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                decodedSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                decodedChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && decInfo.size > 0 &&
                                (decInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val shorts = ShortArray(decInfo.size / 2)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

                                val converted = convertPcm(
                                    input = shorts,
                                    srcRate = decodedSampleRate,
                                    srcChannels = decodedChannels,
                                    dstRate = targetSampleRate,
                                    dstChannels = targetChannels,
                                )
                                if (converted.isNotEmpty()) {
                                    pendingPcmQueue.addLast(converted)
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                decoderDone = true
                            }
                        }
                    }
                }

                // 3. Feed PCM -> AAC encoder
                if (!encoderInputDone) {
                    if (activePcm == null && pendingPcmQueue.isNotEmpty()) {
                        activePcm = pendingPcmQueue.removeFirst()
                        activePcmOffset = 0
                    }

                    val currentPtsUs = (totalOutSampleFrames * 1_000_000L) / targetSampleRate
                    if (currentPtsUs >= targetDurationUs) {
                        val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                        if (encInIdx >= 0) {
                            encoder.queueInputBuffer(
                                encInIdx, 0, 0, currentPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            encoderInputDone = true
                        }
                    } else if (activePcm != null) {
                        val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                        if (encInIdx >= 0) {
                            val encBuf = encoder.getInputBuffer(encInIdx)!!
                            encBuf.clear()

                            val remainingTargetFrames =
                                ((targetDurationUs - currentPtsUs) * targetSampleRate / 1_000_000L)
                                    .coerceAtLeast(1L)
                            val maxFramesInBuf = (encBuf.capacity() / (2 * targetChannels)).toLong()
                            val availableFrames =
                                ((activePcm!!.size - activePcmOffset) / targetChannels).toLong()

                            val framesToWrite = min(
                                min(remainingTargetFrames, maxFramesInBuf),
                                availableFrames
                            ).toInt()

                            if (framesToWrite > 0) {
                                val shortCount = framesToWrite * targetChannels
                                encBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    .put(activePcm!!, activePcmOffset, shortCount)
                                val bytesWritten = shortCount * 2
                                encoder.queueInputBuffer(encInIdx, 0, bytesWritten, currentPtsUs, 0)

                                totalOutSampleFrames += framesToWrite
                                activePcmOffset += shortCount
                                if (activePcmOffset >= activePcm!!.size) {
                                    activePcm = null
                                    activePcmOffset = 0
                                }
                                onProgress((currentPtsUs.toFloat() / targetDurationUs.toFloat()).coerceIn(0f, 1f))
                            } else {
                                encoder.queueInputBuffer(
                                    encInIdx, 0, 0, currentPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                encoderInputDone = true
                            }
                        }
                    } else if (decoderDone && pendingPcmQueue.isEmpty()) {
                        // Audio naturally shorter than video: end audio stream cleanly
                        val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                        if (encInIdx >= 0) {
                            encoder.queueInputBuffer(
                                encInIdx, 0, 0, currentPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            encoderInputDone = true
                        }
                    }
                }

                // 4. Drain AAC encoder -> MediaMuxer
                var drainLoop = true
                while (drainLoop) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                    when {
                        encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> drainLoop = false
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(encOutIdx)
                            if (outBuf != null && encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted
                            ) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrackIndex, outBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                drainLoop = false
                            }
                        }
                    }
                }
            }
            onProgress(1f)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun convertPcm(
        input: ShortArray,
        srcRate: Int,
        srcChannels: Int,
        dstRate: Int,
        dstChannels: Int,
    ): ShortArray {
        if (input.isEmpty() || srcChannels <= 0 || srcRate <= 0) return ShortArray(0)
        val srcFrames = input.size / srcChannels
        if (srcFrames == 0) return ShortArray(0)

        // Channel normalization first
        val channelMatched: ShortArray = if (srcChannels == dstChannels) {
            input
        } else {
            ShortArray(srcFrames * dstChannels).also { out ->
                for (f in 0 until srcFrames) {
                    if (dstChannels == 1) {
                        var sum = 0
                        for (c in 0 until srcChannels) {
                            sum += input[f * srcChannels + c]
                        }
                        out[f] = (sum / srcChannels).toInt().coerceIn(-32768, 32767).toShort()
                    } else {
                        val left = input[f * srcChannels]
                        val right = if (srcChannels >= 2) input[f * srcChannels + 1] else left
                        out[f * 2] = left
                        out[f * 2 + 1] = right
                    }
                }
            }
        }

        if (srcRate == dstRate) return channelMatched

        // Linear resampling if sample rate differs
        val inFrames = channelMatched.size / dstChannels
        val outFrames = ((inFrames.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val resampled = ShortArray(outFrames * dstChannels)
        for (f in 0 until outFrames) {
            val srcPos = f.toDouble() * srcRate / dstRate
            val idx0 = srcPos.toInt().coerceIn(0, inFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, inFrames - 1)
            val frac = srcPos - idx0
            for (c in 0 until dstChannels) {
                val s0 = channelMatched[idx0 * dstChannels + c].toDouble()
                val s1 = channelMatched[idx1 * dstChannels + c].toDouble()
                resampled[f * dstChannels + c] =
                    (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
        return resampled
    }
}
