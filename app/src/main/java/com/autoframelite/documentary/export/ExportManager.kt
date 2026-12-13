package com.autoframelite.documentary.export

import android.content.Context
import android.os.StatFs
import com.autoframelite.documentary.data.storage.MediaStoreVideoSaver
import com.autoframelite.documentary.data.storage.PendingMediaStoreVideo
import com.autoframelite.documentary.domain.models.EncoderCheckResult
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.models.ExportStage
import com.autoframelite.documentary.domain.models.ExportedVideoVerification
import com.autoframelite.documentary.domain.models.ImportedAudio
import com.autoframelite.documentary.domain.models.ImportedImage
import com.autoframelite.documentary.domain.models.TimelinePlan
import com.autoframelite.documentary.media.AudioSynchronizer
import com.autoframelite.documentary.media.VideoEncoder
import com.autoframelite.documentary.media.VideoMuxer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class ExportProgressState(
    val isExporting: Boolean = false,
    val stage: ExportStage = ExportStage.IDLE,
    val progressPercent: Int = 0,
    val statusDetail: String = "",
    val resolution: ExportResolution = ExportResolution.P1080,
    val fps: ExportFps = ExportFps.FPS_30,
    val renderedFrames: Int = 0,
    val totalFrames: Int = 0,
    val errorMessage: String? = null,
    val verificationResult: ExportedVideoVerification? = null,
)

class ExportManager(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val exportRunning = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(ExportProgressState())
    val state: StateFlow<ExportProgressState> = _state.asStateFlow()

    fun checkCompatibility(
        resolution: ExportResolution,
        fps: ExportFps,
        hasAudio: Boolean,
    ): EncoderCheckResult {
        return EncoderCompatibility.checkSupport(
            resolution = resolution,
            fps = fps,
            requireAudioEncoder = hasAudio,
        )
    }

    fun startExport(
        plan: TimelinePlan,
        images: List<ImportedImage>,
        audio: ImportedAudio?,
        resolution: ExportResolution,
        fps: ExportFps,
    ) {
        if (!exportRunning.compareAndSet(false, true)) {
            return
        }

        cancelRequested.set(false)
        val totalFrames = ((plan.totalDurationMs.toDouble() / 1000.0) * fps.fps)
            .toInt()
            .coerceAtLeast(1)

        _state.value = ExportProgressState(
            isExporting = true,
            stage = ExportStage.PREPARING,
            progressPercent = 2,
            statusDetail = "Checking device encoder compatibility...",
            resolution = resolution,
            fps = fps,
            renderedFrames = 0,
            totalFrames = totalFrames,
            errorMessage = null,
            verificationResult = null,
        )

        ExportForegroundService.start(appContext, "Preparing project...", 2)

        activeJob = scope.launch {
            val tempDir = File(appContext.cacheDir, "export_tmp_${System.currentTimeMillis()}").apply {
                mkdirs()
            }
            val tempVideoFile = File(tempDir, "video_track.mp4")
            val tempAudioFile = File(tempDir, "audio_track.mp4")
            var pendingEntry: PendingMediaStoreVideo? = null

            try {
                // Stage 1: Preparing project & compatibility check
                checkCancelled()
                val compat = EncoderCompatibility.checkSupport(
                    resolution = resolution,
                    fps = fps,
                    requireAudioEncoder = audio != null,
                )
                if (!compat.isSupported) {
                    throw IllegalStateException(compat.failureReason ?: "Selected export configuration is unsupported.")
                }

                // Check approximate available storage space
                val estimatedBytes = ((resolution.bitrateForFps(fps.fps) + 192_000L) *
                    (plan.totalDurationMs / 1000L).coerceAtLeast(1L)) / 8L
                val freeBytes = runCatching { StatFs(appContext.cacheDir.absolutePath).availableBytes }
                    .getOrDefault(Long.MAX_VALUE)
                if (freeBytes < estimatedBytes * 2 + 20 * 1024 * 1024L) {
                    throw IllegalStateException("Insufficient storage space available for MP4 rendering.")
                }

                // Stage 2: Processing & validating source images
                updateProgress(
                    stage = ExportStage.PROCESSING_IMAGES,
                    percent = 8,
                    detail = "Verifying ${images.size} source image(s)...",
                    resolution = resolution,
                    fps = fps,
                    rendered = 0,
                    total = totalFrames,
                )
                for (img in images) {
                    checkCancelled()
                    val canOpen = runCatching {
                        appContext.contentResolver.openInputStream(img.uri)?.use { it.read() } != null
                    }.getOrDefault(false)
                    if (!canOpen) {
                        throw IllegalStateException("Source image #${img.indexOneBased} (\"${img.displayName}\") is no longer accessible.")
                    }
                }

                // Stage 3: Rendering video frames with OpenGL ES + MediaCodec
                updateProgress(
                    stage = ExportStage.RENDERING_FRAMES,
                    percent = 12,
                    detail = "Rendering 0 / $totalFrames frames (${resolution.label} @ ${fps.fps} FPS)...",
                    resolution = resolution,
                    fps = fps,
                    rendered = 0,
                    total = totalFrames,
                )
                var lastNotifiedPercent = 12
                VideoEncoder.encodeTimelineToTempMp4(
                    context = appContext,
                    plan = plan,
                    images = images,
                    resolution = resolution,
                    fps = fps,
                    encoderName = compat.encoderName,
                    outputVideoMp4 = tempVideoFile,
                    isCancelled = { cancelRequested.get() },
                    onFrameProgress = { rendered, total ->
                        val frac = rendered.toFloat() / total.coerceAtLeast(1).toFloat()
                        val pct = 12 + (frac * 60f).toInt()
                        if (pct != lastNotifiedPercent || rendered == total) {
                            lastNotifiedPercent = pct
                            updateProgress(
                                stage = ExportStage.RENDERING_FRAMES,
                                percent = pct.coerceIn(12, 72),
                                detail = "Rendering $rendered / $total frames (${resolution.label} @ ${fps.fps} FPS)...",
                                resolution = resolution,
                                fps = fps,
                                rendered = rendered,
                                total = total,
                            )
                        }
                    },
                )

                // Stage 4: Processing & synchronizing audio
                checkCancelled()
                val audioToMux: File? = if (audio != null) {
                    updateProgress(
                        stage = ExportStage.PROCESSING_AUDIO,
                        percent = 74,
                        detail = "Decoding & synchronizing audio (${audio.displayName})...",
                        resolution = resolution,
                        fps = fps,
                        rendered = totalFrames,
                        total = totalFrames,
                    )
                    AudioSynchronizer.processAudioToTempMp4(
                        context = appContext,
                        audioUri = audio.uri,
                        targetDurationMs = plan.totalDurationMs,
                        outputAudioMp4 = tempAudioFile,
                        isCancelled = { cancelRequested.get() },
                        onProgress = { audioFrac ->
                            val pct = 74 + (audioFrac * 11f).toInt()
                            updateProgress(
                                stage = ExportStage.PROCESSING_AUDIO,
                                percent = pct.coerceIn(74, 85),
                                detail = "Encoding synchronized AAC audio...",
                                resolution = resolution,
                                fps = fps,
                                rendered = totalFrames,
                                total = totalFrames,
                            )
                        },
                    )
                    tempAudioFile
                } else {
                    null
                }

                // Stage 5: Combining audio and video into pending MediaStore MP4
                checkCancelled()
                updateProgress(
                    stage = ExportStage.COMBINING_MEDIA,
                    percent = 87,
                    detail = "Combining audio and video tracks into MP4...",
                    resolution = resolution,
                    fps = fps,
                    rendered = totalFrames,
                    total = totalFrames,
                )
                pendingEntry = MediaStoreVideoSaver.createPendingMp4Entry(appContext)
                MediaStoreVideoSaver.openWriteDescriptor(appContext, pendingEntry.uri).use { pfd ->
                    VideoMuxer.muxToDescriptor(
                        videoMp4 = tempVideoFile,
                        audioMp4 = audioToMux,
                        outputFd = pfd.fileDescriptor,
                        isCancelled = { cancelRequested.get() },
                    )
                }

                // Stage 6: Saving video (committing IS_PENDING = 0)
                checkCancelled()
                updateProgress(
                    stage = ExportStage.SAVING_VIDEO,
                    percent = 94,
                    detail = "Finalizing ${pendingEntry.displayName} in ${MediaStoreVideoSaver.TARGET_RELATIVE_PATH}...",
                    resolution = resolution,
                    fps = fps,
                    rendered = totalFrames,
                    total = totalFrames,
                )
                MediaStoreVideoSaver.finalizePendingEntry(appContext, pendingEntry.uri)

                // Stage 7: Verifying exported file
                checkCancelled()
                updateProgress(
                    stage = ExportStage.VERIFYING_FILE,
                    percent = 97,
                    detail = "Verifying MP4 tracks, dimensions, FPS, and duration...",
                    resolution = resolution,
                    fps = fps,
                    rendered = totalFrames,
                    total = totalFrames,
                )
                val verification = ExportVerifier.verifyExportedMp4(
                    context = appContext,
                    outputUri = pendingEntry.uri,
                    displayName = pendingEntry.displayName,
                    relativePath = pendingEntry.relativePath,
                    expectedResolution = resolution,
                    expectedFps = fps,
                    expectedDurationMs = plan.totalDurationMs,
                    expectAudioTrack = audio != null,
                )

                if (!verification.isValid) {
                    MediaStoreVideoSaver.deleteEntryQuietly(appContext, pendingEntry.uri)
                    throw IllegalStateException(
                        verification.failureReason ?: "Post-export MP4 verification failed."
                    )
                }

                _state.value = ExportProgressState(
                    isExporting = false,
                    stage = ExportStage.COMPLETED,
                    progressPercent = 100,
                    statusDetail = "Saved & verified: ${verification.relativePath}${verification.displayName}",
                    resolution = resolution,
                    fps = fps,
                    renderedFrames = totalFrames,
                    totalFrames = totalFrames,
                    errorMessage = null,
                    verificationResult = verification,
                )
            } catch (e: Throwable) {
                MediaStoreVideoSaver.deleteEntryQuietly(appContext, pendingEntry?.uri)
                val isCancel = cancelRequested.get() ||
                    e is CancellationException ||
                    e is InterruptedException
                if (isCancel) {
                    _state.value = ExportProgressState(
                        isExporting = false,
                        stage = ExportStage.CANCELLED,
                        progressPercent = 0,
                        statusDetail = "Export cancelled. Incomplete output removed.",
                        resolution = resolution,
                        fps = fps,
                        renderedFrames = 0,
                        totalFrames = totalFrames,
                        errorMessage = null,
                        verificationResult = null,
                    )
                } else {
                    _state.value = ExportProgressState(
                        isExporting = false,
                        stage = ExportStage.FAILED,
                        progressPercent = 0,
                        statusDetail = "Export failed",
                        resolution = resolution,
                        fps = fps,
                        renderedFrames = 0,
                        totalFrames = totalFrames,
                        errorMessage = e.localizedMessage ?: "An unexpected encoding error occurred.",
                        verificationResult = null,
                    )
                }
            } finally {
                runCatching { tempDir.deleteRecursively() }
                ExportForegroundService.stop(appContext)
                exportRunning.set(false)
            }
        }
    }

    fun cancelExport() {
        cancelRequested.set(true)
        activeJob?.cancel()
    }

    fun resetStatus() {
        if (!exportRunning.get()) {
            _state.value = _state.value.copy(
                stage = ExportStage.IDLE,
                progressPercent = 0,
                statusDetail = "",
                errorMessage = null,
                verificationResult = null,
            )
        }
    }

    private fun checkCancelled() {
        if (cancelRequested.get()) {
            throw InterruptedException("Export cancelled by user.")
        }
    }

    private fun updateProgress(
        stage: ExportStage,
        percent: Int,
        detail: String,
        resolution: ExportResolution,
        fps: ExportFps,
        rendered: Int,
        total: Int,
    ) {
        _state.value = _state.value.copy(
            isExporting = true,
            stage = stage,
            progressPercent = percent,
            statusDetail = detail,
            resolution = resolution,
            fps = fps,
            renderedFrames = rendered,
            totalFrames = total,
        )
        ExportForegroundService.update(appContext, detail, percent)
    }
}
