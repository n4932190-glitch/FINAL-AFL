package com.autoframelite.documentary.data.repository

import android.content.Context
import android.content.Intent
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.models.ImportedAudio
import com.autoframelite.documentary.domain.models.ImportedImage
import com.autoframelite.documentary.domain.models.ScriptEntry
import com.autoframelite.documentary.domain.models.ScriptValidationResult
import com.autoframelite.documentary.domain.models.TimelinePlan
import com.autoframelite.documentary.domain.timeline.TimelineBuilder
import com.autoframelite.documentary.domain.validation.TimestampScriptParser
import com.autoframelite.documentary.media.TransitionEngine
import com.autoframelite.documentary.media.TransitionType
import com.autoframelite.documentary.picker.AudioDocumentPicker
import com.autoframelite.documentary.picker.AudioPickOutcome
import com.autoframelite.documentary.picker.ImageDocumentPicker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ProjectState(
    val importedImages: List<ImportedImage> = emptyList(),
    val imageImportNotice: String? = null,
    val importedAudio: ImportedAudio? = null,
    val audioImportError: String? = null,
    val scriptText: String = "",
    val validationResult: ScriptValidationResult? = null,
    val transitionDurationMs: Long = TransitionEngine.DEFAULT_DURATION_MS,
    val transitionSchedule: List<TransitionType> = emptyList(),
    val timelinePlan: TimelinePlan? = null,
    val selectedResolution: ExportResolution = ExportResolution.P1080,
    val selectedFps: ExportFps = ExportFps.FPS_30,
) {
    val isProjectReadyForPreview: Boolean
        get() = importedImages.isNotEmpty() &&
            importedAudio != null &&
            validationResult is ScriptValidationResult.Valid &&
            timelinePlan != null

    val audioDurationWarning: String?
        get() {
            val plan = timelinePlan ?: return null
            val audio = importedAudio ?: return null
            return when {
                audio.durationMs > plan.totalDurationMs + 250L -> {
                    "Audio (${TimestampScriptParser.formatMsToTimestamp(audio.durationMs)}) is longer than video (${TimestampScriptParser.formatMsToTimestamp(plan.totalDurationMs)}) and will be cut at ${TimestampScriptParser.formatMsToTimestamp(plan.totalDurationMs)} during export."
                }
                audio.durationMs + 250L < plan.totalDurationMs -> {
                    "Audio (${TimestampScriptParser.formatMsToTimestamp(audio.durationMs)}) is shorter than video (${TimestampScriptParser.formatMsToTimestamp(plan.totalDurationMs)}); remaining timeline will play silently."
                }
                else -> null
            }
        }
}

class ProjectRepository(private val appContext: Context) {

    private val _state = MutableStateFlow(ProjectState())
    val state: StateFlow<ProjectState> = _state.asStateFlow()

    fun importImagesFromPickerResult(resultIntent: Intent?) {
        val uris = ImageDocumentPicker.extractOrderedUris(resultIntent)
        if (uris.isEmpty()) return

        val outcome = ImageDocumentPicker.inspectAndValidateImages(appContext, uris)
        val notice = buildString {
            if (outcome.images.isEmpty()) {
                append("No valid images were imported.")
            }
            if (outcome.skippedMessages.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                append(outcome.skippedMessages.joinToString(" "))
            }
        }.ifBlank { null }

        _state.update { prev ->
            val updated = prev.copy(
                importedImages = outcome.images,
                imageImportNotice = notice,
            )
            recomputeTimeline(updated, regenerateSchedule = true)
        }
    }

    fun importAudioFromPickerResult(resultIntent: Intent?) {
        val uri = resultIntent?.data ?: return
        when (val outcome = AudioDocumentPicker.inspectAndValidateAudio(appContext, uri)) {
            is AudioPickOutcome.Success -> {
                _state.update { prev ->
                    prev.copy(
                        importedAudio = outcome.audio,
                        audioImportError = null,
                    )
                }
            }
            is AudioPickOutcome.Error -> {
                _state.update { prev ->
                    prev.copy(
                        audioImportError = outcome.message,
                    )
                }
            }
        }
    }

    fun updateScriptText(newText: String) {
        _state.update { prev ->
            val updated = prev.copy(scriptText = newText)
            recomputeTimeline(updated, regenerateSchedule = false)
        }
    }

    fun updateTransitionDurationMs(durationMs: Long) {
        val clamped = durationMs.coerceIn(100L, 1000L)
        _state.update { prev ->
            val updated = prev.copy(transitionDurationMs = clamped)
            recomputeTimeline(updated, regenerateSchedule = false)
        }
    }

    fun updateResolution(resolution: ExportResolution) {
        _state.update { it.copy(selectedResolution = resolution) }
    }

    fun updateFps(fps: ExportFps) {
        _state.update { it.copy(selectedFps = fps) }
    }

    private fun recomputeTimeline(
        current: ProjectState,
        regenerateSchedule: Boolean,
    ): ProjectState {
        val validation = if (current.scriptText.isBlank() && current.importedImages.isEmpty()) {
            null
        } else {
            TimestampScriptParser.validate(current.scriptText, current.importedImages.size)
        }

        if (validation !is ScriptValidationResult.Valid) {
            return current.copy(
                validationResult = validation,
                timelinePlan = null,
            )
        }

        val boundaryCount = (validation.entries.size - 1).coerceAtLeast(0)
        val schedule = if (regenerateSchedule || current.transitionSchedule.size != boundaryCount) {
            TransitionEngine.generateShuffleBagSchedule(boundaryCount)
        } else {
            current.transitionSchedule
        }

        val plan = TimelineBuilder.build(
            entries = validation.entries,
            transitionSchedule = schedule,
            transitionDurationMs = current.transitionDurationMs,
        )

        return current.copy(
            validationResult = validation,
            transitionSchedule = schedule,
            timelinePlan = plan,
        )
    }
}
