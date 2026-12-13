package com.autoframelite.documentary.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autoframelite.documentary.data.repository.ProjectState
import com.autoframelite.documentary.domain.models.ScriptValidationResult
import com.autoframelite.documentary.domain.validation.TimestampScriptParser
import com.autoframelite.documentary.picker.AudioDocumentPicker
import com.autoframelite.documentary.picker.ImageDocumentPicker
import com.autoframelite.documentary.ui.components.StatusBanner
import com.autoframelite.documentary.ui.components.StudioSectionCard
import com.autoframelite.documentary.ui.theme.CinemaAmber
import com.autoframelite.documentary.ui.theme.ElevatedCard
import com.autoframelite.documentary.ui.theme.HairlineBorder
import com.autoframelite.documentary.ui.theme.JetBrainsMonoFamily
import com.autoframelite.documentary.ui.theme.ObsidianBackground
import com.autoframelite.documentary.ui.theme.StatusEmerald
import com.autoframelite.documentary.ui.theme.StatusEmeraldBg
import com.autoframelite.documentary.ui.theme.StatusError
import com.autoframelite.documentary.ui.theme.StatusErrorBg
import com.autoframelite.documentary.ui.theme.StatusWarning
import com.autoframelite.documentary.ui.theme.StatusWarningBg
import com.autoframelite.documentary.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    projectState: ProjectState,
    onImagesPickedIntent: (android.content.Intent?) -> Unit,
    onAudioPickedIntent: (android.content.Intent?) -> Unit,
    onScriptChanged: (String) -> Unit,
    onNavigateToPreview: () -> Unit,
) {
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        onImagesPickedIntent(result.data)
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        onAudioPickedIntent(result.data)
    }

    Scaffold(
        containerColor = ObsidianBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianBackground,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = CinemaAmber.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.45f)),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Movie,
                                contentDescription = "AutoFrameLite",
                                tint = CinemaAmber,
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(20.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "AutoFrameLite",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = "Documentary Video Builder",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Add Images (SAF Document Picker Only)
                StudioSectionCard(
                    title = "1. Images",
                    icon = Icons.Filled.PhotoLibrary,
                    badgeText = if (projectState.importedImages.isEmpty()) {
                        "0 selected"
                    } else {
                        "${projectState.importedImages.size} selected"
                    },
                    badgeColor = if (projectState.importedImages.isNotEmpty()) StatusEmerald else TextSecondary,
                ) {
                    Text(
                        text = "Select JPG, PNG, or WEBP files via the Android Document Picker. Your picker selection order is preserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )

                    OutlinedButton(
                        onClick = {
                            imagePickerLauncher.launch(ImageDocumentPicker.createPickerIntent())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_images_button"),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (projectState.importedImages.isEmpty()) "Add Images" else "Replace Selected Images",
                        )
                    }

                    if (projectState.imageImportNotice != null) {
                        StatusBanner(
                            text = projectState.imageImportNotice,
                            icon = Icons.Filled.WarningAmber,
                            containerColor = StatusWarningBg,
                            contentColor = StatusWarning,
                        )
                    }

                    AnimatedVisibility(visible = projectState.importedImages.isNotEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedCard,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Imported sequence (Document Picker order)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val previewItems = projectState.importedImages.take(8)
                                previewItems.forEach { img ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Image ${img.indexOneBased}: ${img.displayName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${img.width}×${img.height}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                        )
                                    }
                                }
                                if (projectState.importedImages.size > 8) {
                                    Text(
                                        text = "+ ${projectState.importedImages.size - 8} more image(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Add Audio (SAF Document Picker Only)
                StudioSectionCard(
                    title = "2. Voice-Over / Audio",
                    icon = Icons.Filled.AudioFile,
                    badgeText = if (projectState.importedAudio != null) {
                        TimestampScriptParser.formatMsToTimestamp(projectState.importedAudio.durationMs)
                    } else {
                        "Required"
                    },
                    badgeColor = if (projectState.importedAudio != null) StatusEmerald else TextSecondary,
                ) {
                    Text(
                        text = "Select one MP3, WAV, M4A, or AAC audio file via the Android Document Picker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )

                    OutlinedButton(
                        onClick = {
                            audioPickerLauncher.launch(AudioDocumentPicker.createPickerIntent())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_audio_button"),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (projectState.importedAudio == null) "Add Audio" else "Replace Audio",
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }

                    if (projectState.audioImportError != null) {
                        StatusBanner(
                            text = projectState.audioImportError,
                            icon = Icons.Filled.ErrorOutline,
                            containerColor = StatusErrorBg,
                            contentColor = StatusError,
                        )
                    }

                    if (projectState.importedAudio != null) {
                        val audio = projectState.importedAudio
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedCard,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = audio.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("selected_audio_filename"),
                                )
                                Text(
                                    text = "Duration: ${TimestampScriptParser.formatMsToTimestamp(audio.durationMs)} • ${audio.sampleRate} Hz • ${audio.channelCount} ch",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // 3. Timestamp Script
                StudioSectionCard(
                    title = "3. Timestamp Script",
                    icon = Icons.Filled.Description,
                    badgeText = when (val v = projectState.validationResult) {
                        is ScriptValidationResult.Valid ->
                            TimestampScriptParser.formatMsToTimestamp(v.totalDurationMs)
                        is ScriptValidationResult.Invalid -> "Needs fix"
                        null -> "Pending"
                    },
                    badgeColor = when (projectState.validationResult) {
                        is ScriptValidationResult.Valid -> StatusEmerald
                        is ScriptValidationResult.Invalid -> StatusError
                        null -> TextSecondary
                    },
                ) {
                    Text(
                        text = "Paste your timestamp timeline below. Format: 00:00:00 - 00:00:05 | Image 1",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )

                    OutlinedTextField(
                        value = projectState.scriptText,
                        onValueChange = onScriptChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("timestamp_script_input"),
                        minLines = 5,
                        maxLines = 10,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFamily,
                        ),
                        placeholder = {
                            Text(
                                text = "00:00:00 - 00:00:05 | Image 1\n00:00:05 - 00:00:09 | Image 2\n00:00:09 - 00:00:14 | Image 3",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = HairlineBorder,
                            focusedContainerColor = ElevatedCard,
                            unfocusedContainerColor = ElevatedCard,
                        ),
                    )

                    when (val validation = projectState.validationResult) {
                        is ScriptValidationResult.Valid -> {
                            val plan = projectState.timelinePlan
                            val boundaryCount = plan?.boundaries?.size ?: 0
                            StatusBanner(
                                text = "Valid script • ${validation.entries.size} image(s) • $boundaryCount transition(s) • Total duration ${TimestampScriptParser.formatMsToTimestamp(validation.totalDurationMs)}",
                                icon = Icons.Filled.CheckCircle,
                                containerColor = StatusEmeraldBg,
                                contentColor = StatusEmerald,
                                modifier = Modifier.testTag("validation_status_card"),
                            )
                        }
                        is ScriptValidationResult.Invalid -> {
                            Column(
                                modifier = Modifier.testTag("validation_status_card"),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                validation.errors.take(4).forEach { error ->
                                    StatusBanner(
                                        text = error.message,
                                        icon = Icons.Filled.ErrorOutline,
                                        containerColor = StatusErrorBg,
                                        contentColor = StatusError,
                                    )
                                }
                                if (validation.errors.size > 4) {
                                    Text(
                                        text = "+ ${validation.errors.size - 4} additional validation error(s).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusError,
                                    )
                                }
                            }
                        }
                        null -> Unit
                    }

                    if (projectState.audioDurationWarning != null) {
                        StatusBanner(
                            text = projectState.audioDurationWarning!!,
                            icon = Icons.Filled.WarningAmber,
                            containerColor = StatusWarningBg,
                            contentColor = StatusWarning,
                        )
                    }
                }

                // 4. Preview CTA
                Button(
                    onClick = onNavigateToPreview,
                    enabled = projectState.isProjectReadyForPreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("preview_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaAmber,
                        contentColor = ObsidianBackground,
                    ),
                ) {
                    Text(
                        text = "Preview Documentary",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                    )
                }

                if (!projectState.isProjectReadyForPreview) {
                    val missingHint = buildList {
                        if (projectState.importedImages.isEmpty()) add("images")
                        if (projectState.importedAudio == null) add("audio")
                        if (projectState.validationResult !is ScriptValidationResult.Valid) add("valid timestamp script")
                    }.joinToString(", ")
                    Text(
                        text = "Add $missingHint to enable Preview.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
