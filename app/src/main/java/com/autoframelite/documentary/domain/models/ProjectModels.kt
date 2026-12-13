package com.autoframelite.documentary.domain.models

import android.net.Uri
import com.autoframelite.documentary.media.TransitionBoundary
import com.autoframelite.documentary.media.ZoomSpec

data class ImportedImage(
    val indexOneBased: Int,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
)

data class ImportedAudio(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val durationMs: Long,
    val sampleRate: Int,
    val channelCount: Int,
)

data class ScriptEntry(
    val lineNumber: Int,
    val startMs: Long,
    val endMs: Long,
    val imageNumber: Int,
    val rawLine: String,
) {
    val durationMs: Long get() = endMs - startMs
}

data class ValidationError(
    val lineNumber: Int?,
    val entryText: String?,
    val message: String,
)

sealed interface ScriptValidationResult {
    data class Valid(
        val entries: List<ScriptEntry>,
        val totalDurationMs: Long,
    ) : ScriptValidationResult

    data class Invalid(
        val errors: List<ValidationError>,
    ) : ScriptValidationResult
}

data class TimelineSegment(
    val segmentIndex: Int,
    val imageIndexZeroBased: Int,
    val imageNumberOneBased: Int,
    val startMs: Long,
    val endMs: Long,
    val zoomSpec: ZoomSpec,
) {
    val durationMs: Long get() = endMs - startMs
}

data class TimelinePlan(
    val segments: List<TimelineSegment>,
    val boundaries: List<TransitionBoundary>,
    val totalDurationMs: Long,
    val transitionDurationMs: Long,
)

enum class ExportResolution(
    val label: String,
    val width: Int,
    val height: Int,
    val bitrate30Fps: Int,
) {
    P480("480p", 854, 480, 3_000_000),
    P720("720p", 1280, 720, 6_000_000),
    P1080("1080p", 1920, 1080, 12_000_000),
    K2("2K", 2560, 1440, 22_000_000),
    K4("4K", 3840, 2160, 40_000_000);

    fun bitrateForFps(fps: Int): Int {
        val factor = when {
            fps >= 60 -> 1.45f
            fps <= 24 -> 0.88f
            fps <= 25 -> 0.90f
            else -> 1.0f
        }
        return (bitrate30Fps * factor).toInt()
    }
}

enum class ExportFps(val fps: Int) {
    FPS_24(24),
    FPS_25(25),
    FPS_30(30),
    FPS_60(60);

    val label: String get() = "$fps FPS"
}

enum class ExportStage(val stepIndex: Int, val label: String) {
    IDLE(0, "Ready"),
    PREPARING(1, "Preparing project"),
    PROCESSING_IMAGES(2, "Processing images"),
    RENDERING_FRAMES(3, "Rendering video frames"),
    PROCESSING_AUDIO(4, "Processing audio"),
    COMBINING_MEDIA(5, "Combining audio and video"),
    SAVING_VIDEO(6, "Saving video"),
    VERIFYING_FILE(7, "Verifying exported file"),
    COMPLETED(7, "Export completed"),
    CANCELLED(0, "Export cancelled"),
    FAILED(0, "Export failed"),
}

data class EncoderCheckResult(
    val isSupported: Boolean,
    val encoderName: String?,
    val failureReason: String?,
    val recommendedResolution: ExportResolution?,
    val recommendedFps: ExportFps?,
)

data class ExportedVideoVerification(
    val isValid: Boolean,
    val outputUri: Uri?,
    val displayName: String,
    val relativePath: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val durationMs: Long,
    val hasVideoTrack: Boolean,
    val hasAudioTrack: Boolean,
    val failureReason: String? = null,
)
