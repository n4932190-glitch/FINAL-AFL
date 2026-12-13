package com.autoframelite.documentary.export

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.models.ExportedVideoVerification
import kotlin.math.abs
import kotlin.math.roundToInt

object ExportVerifier {

    fun verifyExportedMp4(
        context: Context,
        outputUri: Uri,
        displayName: String,
        relativePath: String,
        expectedResolution: ExportResolution,
        expectedFps: ExportFps,
        expectedDurationMs: Long,
        expectAudioTrack: Boolean,
    ): ExportedVideoVerification {
        val extractor = MediaExtractor()
        val retriever = MediaMetadataRetriever()
        var pfd: android.os.ParcelFileDescriptor? = null

        return try {
            pfd = context.contentResolver.openFileDescriptor(outputUri, "r")
                ?: return fail(outputUri, displayName, relativePath, "Exported file could not be reopened.")

            if (pfd.statSize <= 0L) {
                return fail(outputUri, displayName, relativePath, "Exported MP4 file is empty (0 bytes).")
            }

            extractor.setDataSource(pfd.fileDescriptor)

            var hasVideo = false
            var hasAudio = false
            var actualWidth = 0
            var actualHeight = 0
            var videoTrackIndex = -1
            var videoDurationUs = 0L
            var metadataFps = 0

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") && !hasVideo) {
                    hasVideo = true
                    videoTrackIndex = i
                    actualWidth = fmt.getIntegerOrZero(MediaFormat.KEY_WIDTH)
                    actualHeight = fmt.getIntegerOrZero(MediaFormat.KEY_HEIGHT)
                    videoDurationUs = fmt.getLongOrZero(MediaFormat.KEY_DURATION)
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        metadataFps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                    }
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                }
            }

            if (!hasVideo) {
                return fail(outputUri, displayName, relativePath, "Exported MP4 is missing a video track.")
            }
            if (expectAudioTrack && !hasAudio) {
                return fail(outputUri, displayName, relativePath, "Exported MP4 is missing the expected audio track.")
            }

            // Cross-check dimensions and duration via MediaMetadataRetriever (verifies playability too)
            retriever.setDataSource(pfd.fileDescriptor)
            val retrieverW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val retrieverH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val retrieverDurMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

            if (retrieverW > 0) actualWidth = retrieverW
            if (retrieverH > 0) actualHeight = retrieverH

            if (actualWidth != expectedResolution.width || actualHeight != expectedResolution.height) {
                return fail(
                    outputUri,
                    displayName,
                    relativePath,
                    "Dimension mismatch: expected ${expectedResolution.width}×${expectedResolution.height}, got ${actualWidth}×${actualHeight}.",
                )
            }

            // Compute actual FPS from video track samples when track metadata omits KEY_FRAME_RATE
            val measuredFps = if (metadataFps > 0) {
                metadataFps
            } else {
                measureTrackFps(extractor, videoTrackIndex)
            }

            if (measuredFps > 0 && abs(measuredFps - expectedFps.fps) > 2) {
                return fail(
                    outputUri,
                    displayName,
                    relativePath,
                    "Frame rate mismatch: expected ${expectedFps.fps} FPS, measured $measuredFps FPS.",
                )
            }

            val actualDurationMs = if (retrieverDurMs > 0L) retrieverDurMs else (videoDurationUs / 1000L)
            val toleranceMs = maxOf(600L, (expectedDurationMs * 0.05).toLong())
            if (abs(actualDurationMs - expectedDurationMs) > toleranceMs) {
                return fail(
                    outputUri,
                    displayName,
                    relativePath,
                    "Duration mismatch: expected ${expectedDurationMs}ms, got ${actualDurationMs}ms.",
                )
            }

            ExportedVideoVerification(
                isValid = true,
                outputUri = outputUri,
                displayName = displayName,
                relativePath = relativePath,
                width = actualWidth,
                height = actualHeight,
                fps = if (measuredFps > 0) measuredFps else expectedFps.fps,
                durationMs = actualDurationMs,
                hasVideoTrack = hasVideo,
                hasAudioTrack = hasAudio,
                failureReason = null,
            )
        } catch (t: Throwable) {
            fail(
                outputUri,
                displayName,
                relativePath,
                "MP4 verification failed: ${t.localizedMessage ?: "unreadable output"}",
            )
        } finally {
            runCatching { extractor.release() }
            runCatching { retriever.release() }
            runCatching { pfd?.close() }
        }
    }

    private fun measureTrackFps(extractor: MediaExtractor, trackIndex: Int): Int {
        if (trackIndex < 0) return 0
        extractor.selectTrack(trackIndex)
        var count = 0
        var firstTs = -1L
        var lastTs = -1L
        while (true) {
            val ts = extractor.sampleTime
            if (ts < 0) break
            if (firstTs < 0) firstTs = ts
            lastTs = ts
            count++
            if (!extractor.advance()) break
        }
        val spanUs = (lastTs - firstTs).coerceAtLeast(0L)
        return if (count > 1 && spanUs > 0L) {
            (((count - 1).toDouble() * 1_000_000.0) / spanUs.toDouble()).roundToInt()
        } else 0
    }

    private fun MediaFormat.getIntegerOrZero(key: String): Int =
        if (containsKey(key)) getInteger(key) else 0

    private fun MediaFormat.getLongOrZero(key: String): Long =
        if (containsKey(key)) getLong(key) else 0L

    private fun fail(
        uri: Uri,
        displayName: String,
        relativePath: String,
        reason: String,
    ) = ExportedVideoVerification(
        isValid = false,
        outputUri = uri,
        displayName = displayName,
        relativePath = relativePath,
        width = 0,
        height = 0,
        fps = 0,
        durationMs = 0L,
        hasVideoTrack = false,
        hasAudioTrack = false,
        failureReason = reason,
    )
}
