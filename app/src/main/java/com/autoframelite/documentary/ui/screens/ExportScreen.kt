package com.autoframelite.documentary.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.autoframelite.documentary.data.repository.ProjectState
import com.autoframelite.documentary.domain.models.EncoderCheckResult
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.models.ExportStage
import com.autoframelite.documentary.domain.validation.TimestampScriptParser
import com.autoframelite.documentary.export.ExportProgressState
import com.autoframelite.documentary.ui.components.StatusBanner
import com.autoframelite.documentary.ui.components.StudioSectionCard
import com.autoframelite.documentary.ui.theme.CinemaAmber
import com.autoframelite.documentary.ui.theme.CinemaAmberDark
import com.autoframelite.documentary.ui.theme.CinemaCyan
import com.autoframelite.documentary.ui.theme.CinemaCyanDark
import com.autoframelite.documentary.ui.theme.ElevatedCard
import com.autoframelite.documentary.ui.theme.HairlineBorder
import com.autoframelite.documentary.ui.theme.ObsidianBackground
import com.autoframelite.documentary.ui.theme.StatusEmerald
import com.autoframelite.documentary.ui.theme.StatusEmeraldBg
import com.autoframelite.documentary.ui.theme.StatusError
import com.autoframelite.documentary.ui.theme.StatusErrorBg
import com.autoframelite.documentary.ui.theme.StatusWarning
import com.autoframelite.documentary.ui.theme.StatusWarningBg
import com.autoframelite.documentary.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
    projectState: ProjectState,
    exportState: ExportProgressState,
    encoderCheck: EncoderCheckResult?,
    onRefreshEncoderCheck: () -> Unit,
    onSelectResolution: (ExportResolution) -> Unit,
    onSelectFps: (ExportFps) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current

    LaunchedEffect(projectState.selectedResolution, projectState.selectedFps, projectState.importedAudio) {
        onRefreshEncoderCheck()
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
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        enabled = !exportState.isExporting,
                        modifier = Modifier.testTag("export_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to preview",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Export MP4",
                        style = MaterialTheme.typography.titleLarge,
                    )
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
                // Resolution Selection
                StudioSectionCard(
                    title = "Output Resolution (16:9)",
                    icon = Icons.Filled.AspectRatio,
                    badgeText = "${projectState.selectedResolution.width}×${projectState.selectedResolution.height}",
                    badgeColor = CinemaAmber,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExportResolution.entries.forEach { res ->
                            val selected = projectState.selectedResolution == res
                            FilterChip(
                                selected = selected,
                                enabled = !exportState.isExporting,
                                onClick = { onSelectResolution(res) },
                                label = {
                                    Text("${res.label} (${res.width}×${res.height})")
                                },
                                modifier = Modifier
                                    .height(44.dp)
                                    .testTag("resolution_chip_${res.label}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberDark,
                                    selectedLabelColor = CinemaAmber,
                                ),
                            )
                        }
                    }
                }

                // Frame Rate Selection
                StudioSectionCard(
                    title = "Frame Rate",
                    icon = Icons.Filled.Speed,
                    badgeText = projectState.selectedFps.label,
                    badgeColor = CinemaCyan,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExportFps.entries.forEach { fps ->
                            val selected = projectState.selectedFps == fps
                            FilterChip(
                                selected = selected,
                                enabled = !exportState.isExporting,
                                onClick = { onSelectFps(fps) },
                                label = { Text(fps.label) },
                                modifier = Modifier
                                    .height(44.dp)
                                    .testTag("fps_chip_${fps.fps}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaCyanDark,
                                    selectedLabelColor = CinemaCyan,
                                ),
                            )
                        }
                    }
                }

                // Device Encoder Compatibility Card
                if (encoderCheck != null) {
                    if (encoderCheck.isSupported) {
                        StatusBanner(
                            text = "Device H.264 encoder supports ${projectState.selectedResolution.label} at ${projectState.selectedFps.fps} FPS (${encoderCheck.encoderName ?: "AVC Encoder"}).",
                            icon = Icons.Filled.CheckCircle,
                            containerColor = StatusEmeraldBg,
                            contentColor = StatusEmerald,
                            modifier = Modifier.testTag("encoder_compat_banner"),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBanner(
                                text = encoderCheck.failureReason
                                    ?: "Selected resolution or frame rate is unsupported on this device.",
                                icon = Icons.Filled.ErrorOutline,
                                containerColor = StatusErrorBg,
                                contentColor = StatusError,
                                modifier = Modifier.testTag("encoder_compat_banner"),
                            )
                            val recRes = encoderCheck.recommendedResolution
                            val recFps = encoderCheck.recommendedFps
                            if (recRes != null && recFps != null && !exportState.isExporting) {
                                OutlinedButton(
                                    onClick = {
                                        onSelectResolution(recRes)
                                        onSelectFps(recFps)
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text("Switch to Compatible: ${recRes.label} @ ${recFps.fps} FPS")
                                }
                            }
                        }
                    }
                }

                // Audio sync notice before export
                if (projectState.audioDurationWarning != null) {
                    StatusBanner(
                        text = projectState.audioDurationWarning!!,
                        icon = Icons.Filled.WarningAmber,
                        containerColor = StatusWarningBg,
                        contentColor = StatusWarning,
                    )
                }

                // Export Progress & Cancellation Panel
                if (exportState.isExporting) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = ElevatedCard,
                        border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_progress_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Stage ${exportState.stage.stepIndex}/7: ${exportState.stage.label}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${exportState.progressPercent}%",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CinemaAmber,
                                )
                            }

                            LinearProgressIndicator(
                                progress = { (exportState.progressPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp),
                                color = CinemaAmber,
                                trackColor = HairlineBorder,
                            )

                            Text(
                                text = exportState.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )

                            Text(
                                text = "Target: ${exportState.resolution.label} (${exportState.resolution.width}×${exportState.resolution.height}) • ${exportState.fps.label} • Frames: ${exportState.renderedFrames}/${exportState.totalFrames}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )

                            OutlinedButton(
                                onClick = onCancelExport,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("cancel_export_button"),
                                border = BorderStroke(1.dp, StatusError),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Cancel,
                                    contentDescription = null,
                                    tint = StatusError,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Cancel Export", color = StatusError)
                            }
                        }
                    }
                } else {
                    // Export Trigger Button
                    val canExport = projectState.isProjectReadyForPreview &&
                        (encoderCheck?.isSupported == true)

                    Button(
                        onClick = onStartExport,
                        enabled = canExport,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("export_mp4_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaAmber,
                            contentColor = ObsidianBackground,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Export Video (${projectState.selectedResolution.label} • ${projectState.selectedFps.label})",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                // Result Banners (Verified Success / Cancelled / Error)
                when (exportState.stage) {
                    ExportStage.COMPLETED -> {
                        val verified = exportState.verificationResult
                        if (verified != null && verified.isValid) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = StatusEmeraldBg,
                                border = BorderStroke(1.dp, StatusEmerald.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("export_success_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = StatusEmerald,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Export Saved & Verified",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = StatusEmerald,
                                        )
                                    }

                                    Text(
                                        text = "Location: ${verified.relativePath}${verified.displayName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Verified: ${verified.width}×${verified.height} • ${verified.fps} FPS • Duration ${TimestampScriptParser.formatMsToTimestamp(verified.durationMs)} • Video: ${if (verified.hasVideoTrack) "OK" else "Missing"} • Audio: ${if (verified.hasAudioTrack) "OK" else "None"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )

                                    if (verified.outputUri != null) {
                                        Button(
                                            onClick = {
                                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(verified.outputUri, "video/mp4")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                runCatching { context.startActivity(viewIntent) }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("open_exported_video_button"),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = StatusEmerald,
                                                contentColor = ObsidianBackground,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PlayCircle,
                                                contentDescription = null,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Open Exported Video")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ExportStage.CANCELLED -> {
                        StatusBanner(
                            text = exportState.statusDetail,
                            icon = Icons.Filled.WarningAmber,
                            containerColor = StatusWarningBg,
                            contentColor = StatusWarning,
                            modifier = Modifier.testTag("export_cancelled_banner"),
                        )
                    }

                    ExportStage.FAILED -> {
                        StatusBanner(
                            text = exportState.errorMessage ?: "Export failed.",
                            icon = Icons.Filled.ErrorOutline,
                            containerColor = StatusErrorBg,
                            contentColor = StatusError,
                            modifier = Modifier.testTag("export_error_banner"),
                        )
                    }

                    else -> Unit
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
