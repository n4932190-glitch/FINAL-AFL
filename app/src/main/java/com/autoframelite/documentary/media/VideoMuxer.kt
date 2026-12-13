package com.autoframelite.documentary.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer

/**
 * Combines the encoded H.264 video track and optional synchronized AAC audio track
 * into a finalized MP4 container written directly to the target FileDescriptor.
 */
object VideoMuxer {

    private const val BUFFER_SIZE = 1024 * 1024 // 1 MB sample buffer

    fun muxToDescriptor(
        videoMp4: File,
        audioMp4: File?,
        outputFd: FileDescriptor,
        isCancelled: () -> Boolean,
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = if (audioMp4 != null && audioMp4.exists()) MediaExtractor() else null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            videoExtractor.setDataSource(videoMp4.absolutePath)
            var srcVideoTrack = -1
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(android.media.MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    srcVideoTrack = i
                    break
                }
            }
            if (srcVideoTrack < 0) {
                throw IllegalStateException("Rendered video track missing during muxing.")
            }
            videoExtractor.selectTrack(srcVideoTrack)

            var srcAudioTrack = -1
            if (audioExtractor != null && audioMp4 != null) {
                audioExtractor.setDataSource(audioMp4.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val fmt = audioExtractor.getTrackFormat(i)
                    val mime = fmt.getString(android.media.MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        srcAudioTrack = i
                        break
                    }
                }
                if (srcAudioTrack >= 0) {
                    audioExtractor.selectTrack(srcAudioTrack)
                }
            }

            muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(srcVideoTrack))
            val dstAudioTrack = if (audioExtractor != null && srcAudioTrack >= 0) {
                muxer.addTrack(audioExtractor.getTrackFormat(srcAudioTrack))
            } else {
                -1
            }

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
            val info = MediaCodec.BufferInfo()

            // Copy video samples
            while (true) {
                if (isCancelled()) throw InterruptedException("Export cancelled during muxing.")
                buffer.clear()
                val sampleSize = videoExtractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = mapExtractorFlags(videoExtractor.sampleFlags)
                muxer.writeSampleData(dstVideoTrack, buffer, info)
                videoExtractor.advance()
            }

            // Copy audio samples if present
            if (audioExtractor != null && dstAudioTrack >= 0) {
                while (true) {
                    if (isCancelled()) throw InterruptedException("Export cancelled during muxing.")
                    buffer.clear()
                    val sampleSize = audioExtractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = audioExtractor.sampleTime
                    info.flags = mapExtractorFlags(audioExtractor.sampleFlags)
                    muxer.writeSampleData(dstAudioTrack, buffer, info)
                    audioExtractor.advance()
                }
            }
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private fun mapExtractorFlags(extractorFlags: Int): Int {
        var codecFlags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return codecFlags
    }
}
