package com.autoframelite.documentary.viewmodel

import android.app.Application
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.autoframelite.documentary.AutoFrameLiteApplication
import com.autoframelite.documentary.data.repository.ProjectState
import com.autoframelite.documentary.domain.models.EncoderCheckResult
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.timeline.FrameRenderState
import com.autoframelite.documentary.domain.timeline.TimelineBuilder
import com.autoframelite.documentary.export.ExportProgressState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PreviewPlaybackState(
    val isPlaying: Boolean = false,
    val currentTimeMs: Long = 0L,
    val activeStatusLabel: String = "",
)

class AutoFrameViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AutoFrameLiteApplication
    private val repository = app.projectRepository
    private val exportManager = app.exportManager

    val projectState: StateFlow<ProjectState> = repository.state
    val exportState: StateFlow<ExportProgressState> = exportManager.state

    private val _previewState = MutableStateFlow(PreviewPlaybackState())
    val previewState: StateFlow<PreviewPlaybackState> = _previewState.asStateFlow()

    private val _encoderCheck = MutableStateFlow<EncoderCheckResult?>(null)
    val encoderCheck: StateFlow<EncoderCheckResult?> = _encoderCheck.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var preparedAudioUri: Uri? = null
    private var isMediaPlayerPrepared = false
    private var playbackTickerJob: Job? = null
    private var playWallAnchorMs: Long = 0L
    private var playTimelineAnchorMs: Long = 0L

    init {
        refreshEncoderCheck()
    }

    fun onImagesPicked(resultIntent: Intent?) {
        stopPreview()
        repository.importImagesFromPickerResult(resultIntent)
    }

    fun onAudioPicked(resultIntent: Intent?) {
        stopPreview()
        releaseAudioPlayer()
        repository.importAudioFromPickerResult(resultIntent)
    }

    fun onScriptChanged(newScript: String) {
        stopPreview()
        repository.updateScriptText(newScript)
    }

    fun onTransitionDurationChanged(durationMs: Long) {
        repository.updateTransitionDurationMs(durationMs)
        updateActiveLabel(_previewState.value.currentTimeMs)
    }

    fun onResolutionSelected(resolution: ExportResolution) {
        repository.updateResolution(resolution)
        refreshEncoderCheck()
    }

    fun onFpsSelected(fps: ExportFps) {
        repository.updateFps(fps)
        refreshEncoderCheck()
    }

    fun refreshEncoderCheck() {
        val state = projectState.value
        _encoderCheck.value = exportManager.checkCompatibility(
            resolution = state.selectedResolution,
            fps = state.selectedFps,
            hasAudio = state.importedAudio != null,
        )
    }

    fun preparePreviewIfNeeded() {
        val audio = projectState.value.importedAudio
        if (audio == null) {
            releaseAudioPlayer()
            return
        }
        if (preparedAudioUri == audio.uri && isMediaPlayerPrepared) return

        releaseAudioPlayer()
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(app, audio.uri)
            mp.prepare()
            mediaPlayer = mp
            preparedAudioUri = audio.uri
            isMediaPlayerPrepared = true
        }.onFailure {
            releaseAudioPlayer()
        }
        updateActiveLabel(_previewState.value.currentTimeMs)
    }

    fun togglePlayPause() {
        if (_previewState.value.isPlaying) {
            pausePreview()
        } else {
            playPreview()
        }
    }

    fun playPreview() {
        val plan = projectState.value.timelinePlan ?: return
        if (plan.totalDurationMs <= 0L) return

        preparePreviewIfNeeded()

        val startPos = if (_previewState.value.currentTimeMs >= plan.totalDurationMs) {
            0L
        } else {
            _previewState.value.currentTimeMs
        }

        playTimelineAnchorMs = startPos
        playWallAnchorMs = SystemClock.elapsedRealtime()
        syncAudioPlayback(startPos, shouldPlay = true)

        _previewState.update {
            it.copy(
                isPlaying = true,
                currentTimeMs = startPos,
                activeStatusLabel = computeLabel(startPos),
            )
        }

        playbackTickerJob?.cancel()
        playbackTickerJob = viewModelScope.launch {
            while (isActive) {
                val activePlan = projectState.value.timelinePlan ?: break
                val audioDuration = projectState.value.importedAudio?.durationMs ?: 0L
                val wallElapsed = SystemClock.elapsedRealtime() - playWallAnchorMs
                var currentMs = playTimelineAnchorMs + wallElapsed

                // Keep clock tightly aligned with MediaPlayer while audio is active
                val mp = mediaPlayer
                if (mp != null && isMediaPlayerPrepared && currentMs < audioDuration) {
                    runCatching {
                        if (!mp.isPlaying) {
                            seekMediaPlayer(currentMs)
                            mp.start()
                        } else {
                            val mpPos = mp.currentPosition.toLong()
                            if (kotlin.math.abs(mpPos - currentMs) > 90L && mpPos >= 0L) {
                                currentMs = mpPos
                                playTimelineAnchorMs = mpPos
                                playWallAnchorMs = SystemClock.elapsedRealtime()
                            }
                        }
                    }
                } else if (mp != null && isMediaPlayerPrepared && currentMs >= audioDuration) {
                    runCatching {
                        if (mp.isPlaying) mp.pause()
                    }
                }

                if (currentMs >= activePlan.totalDurationMs) {
                    _previewState.update {
                        it.copy(
                            isPlaying = false,
                            currentTimeMs = activePlan.totalDurationMs,
                            activeStatusLabel = computeLabel(activePlan.totalDurationMs),
                        )
                    }
                    runCatching {
                        if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
                    }
                    break
                }

                _previewState.update {
                    it.copy(
                        currentTimeMs = currentMs,
                        activeStatusLabel = computeLabel(currentMs),
                    )
                }
                delay(16L)
            }
        }
    }

    fun pausePreview() {
        playbackTickerJob?.cancel()
        playbackTickerJob = null
        runCatching {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
        }
        _previewState.update { it.copy(isPlaying = false) }
    }

    fun stopPreview() {
        pausePreview()
        _previewState.update {
            it.copy(
                isPlaying = false,
                currentTimeMs = 0L,
                activeStatusLabel = computeLabel(0L),
            )
        }
        syncAudioPlayback(0L, shouldPlay = false)
    }

    fun seekPreview(targetMs: Long) {
        val plan = projectState.value.timelinePlan ?: return
        val clamped = targetMs.coerceIn(0L, plan.totalDurationMs)
        val wasPlaying = _previewState.value.isPlaying

        playTimelineAnchorMs = clamped
        playWallAnchorMs = SystemClock.elapsedRealtime()
        syncAudioPlayback(clamped, shouldPlay = wasPlaying)

        _previewState.update {
            it.copy(
                currentTimeMs = clamped,
                activeStatusLabel = computeLabel(clamped),
            )
        }
    }

    fun restartPreview() {
        seekPreview(0L)
        playPreview()
    }

    fun startExport() {
        pausePreview()
        val state = projectState.value
        val plan = state.timelinePlan ?: return
        if (state.importedImages.isEmpty()) return

        exportManager.startExport(
            plan = plan,
            images = state.importedImages,
            audio = state.importedAudio,
            resolution = state.selectedResolution,
            fps = state.selectedFps,
        )
    }

    fun cancelExport() {
        exportManager.cancelExport()
    }

    fun clearExportStatus() {
        exportManager.resetStatus()
    }

    private fun syncAudioPlayback(positionMs: Long, shouldPlay: Boolean) {
        val mp = mediaPlayer ?: return
        if (!isMediaPlayerPrepared) return
        val audioDuration = projectState.value.importedAudio?.durationMs ?: 0L

        runCatching {
            if (positionMs < audioDuration) {
                seekMediaPlayer(positionMs)
                if (shouldPlay && !mp.isPlaying) {
                    mp.start()
                } else if (!shouldPlay && mp.isPlaying) {
                    mp.pause()
                }
            } else {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    private fun seekMediaPlayer(positionMs: Long) {
        val mp = mediaPlayer ?: return
        val target = positionMs.coerceAtLeast(0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mp.seekTo(target, MediaPlayer.SEEK_CLOSEST)
        } else {
            mp.seekTo(target.toInt())
        }
    }

    private fun releaseAudioPlayer() {
        isMediaPlayerPrepared = false
        preparedAudioUri = null
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    private fun updateActiveLabel(timeMs: Long) {
        _previewState.update { it.copy(activeStatusLabel = computeLabel(timeMs)) }
    }

    private fun computeLabel(timeMs: Long): String {
        val plan = projectState.value.timelinePlan ?: return ""
        return when (val state = TimelineBuilder.resolveFrameState(plan, timeMs)) {
            is FrameRenderState.Single ->
                "Image ${state.segment.imageNumberOneBased} • ${state.segment.zoomSpec.displayName}"
            is FrameRenderState.Transition ->
                "${state.boundary.transitionType.displayName} (${state.fromSegment.imageNumberOneBased} → ${state.toSegment.imageNumberOneBased})"
            null -> ""
        }
    }

    override fun onCleared() {
        super.onCleared()
        playbackTickerJob?.cancel()
        releaseAudioPlayer()
    }
}
