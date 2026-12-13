package com.autoframelite.documentary.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.autoframelite.documentary.data.repository.ProjectState
import com.autoframelite.documentary.domain.validation.TimestampScriptParser
import com.autoframelite.documentary.media.DocumentaryPreviewGLView
import com.autoframelite.documentary.ui.components.StudioSectionCard
import com.autoframelite.documentary.ui.theme.CinemaAmber
import com.autoframelite.documentary.ui.theme.CinemaCyan
import com.autoframelite.documentary.ui.theme.ElevatedCard
import com.autoframelite.documentary.ui.theme.HairlineBorder
import com.autoframelite.documentary.ui.theme.ObsidianBackground
import com.autoframelite.documentary.ui.theme.TextSecondary
import com.autoframelite.documentary.viewmodel.PreviewPlaybackState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    projectState: ProjectState,
    previewState: PreviewPlaybackState,
    onPreparePreview: () -> Unit,
    onPlayPause: () -> Unit,
    onRestart: () -> Unit,
    onSeek: (Long) -> Unit,
    onPauseForLeave: () -> Unit,
    onTransitionDurationChanged: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToExport: () -> Unit,
) {
    val plan = projectState.timelinePlan
    val totalMs = plan?.totalDurationMs ?: 0L

    LaunchedEffect(Unit) {
        onPreparePreview()
    }

    DisposableEffect(Unit) {
        onDispose {
            onPauseForLeave()
        }
    }

    var glViewRef by remember { mutableStateOf<DocumentaryPreviewGLView?>(null) }
    DisposableEffect(glViewRef) {
        onDispose {
            glViewRef?.releaseRenderer()
        }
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
                        onClick = {
                            onPauseForLeave()
                            onNavigateBack()
                        },
                        modifier = Modifier.testTag("preview_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to setup",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Preview",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    Button(
                        onClick = {
                            onPauseForLeave()
                            onNavigateToExport()
                        },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .height(40.dp)
                            .testTag("go_to_export_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaAmber,
                            contentColor = ObsidianBackground,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export")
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
                // 16:9 OpenGL ES Preview Viewport
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                    shape = MaterialTheme.shapes.medium,
                    color = Color.Black,
                    border = BorderStroke(1.dp, HairlineBorder),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = { ctx ->
                                DocumentaryPreviewGLView(ctx).also { glViewRef = it }
                            },
                            update = { view ->
                                view.updateScene(
                                    plan = plan,
                                    images = projectState.importedImages,
                                    timeMs = previewState.currentTimeMs,
                                )
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.medium),
                        )

                        if (previewState.activeStatusLabel.isNotBlank()) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = ObsidianBackground.copy(alpha = 0.78f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = previewState.activeStatusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                // Seek Bar & Transport Controls
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = ElevatedCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val sliderFraction = if (totalMs > 0L) {
                            (previewState.currentTimeMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f

                        Slider(
                            value = sliderFraction,
                            onValueChange = { frac ->
                                if (totalMs > 0L) {
                                    onSeek((frac * totalMs).toLong())
                                }
                            },
                            enabled = totalMs > 0L,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("preview_seek_bar"),
                            colors = SliderDefaults.colors(
                                thumbColor = CinemaAmber,
                                activeTrackColor = CinemaAmber,
                            ),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = TimestampScriptParser.formatMsToTimestamp(previewState.currentTimeMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedIconButton(
                                    onClick = onRestart,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("preview_restart_button"),
                                    border = BorderStroke(1.dp, HairlineBorder),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Replay,
                                        contentDescription = "Restart preview",
                                    )
                                }

                                FilledIconButton(
                                    onClick = onPlayPause,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .testTag("preview_play_pause_button"),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = CinemaAmber,
                                        contentColor = ObsidianBackground,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = if (previewState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (previewState.isPlaying) "Pause preview" else "Play preview",
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                            }

                            Text(
                                text = TimestampScriptParser.formatMsToTimestamp(totalMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                }

                // Transition Duration Control (0.1s .. 1.0s discrete steps, default 0.5s)
                val durationSec = (projectState.transitionDurationMs / 100.0).roundToInt() / 10.0
                StudioSectionCard(
                    title = "Transition Duration",
                    icon = Icons.Filled.AutoAwesomeMotion,
                    badgeText = "${"%.1f".format(durationSec)}s",
                    badgeColor = CinemaCyan,
                ) {
                    Text(
                        text = "Applies uniformly across all image boundaries without altering video duration or audio sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )

                    Slider(
                        value = (projectState.transitionDurationMs / 100L).toFloat().coerceIn(1f, 10f),
                        onValueChange = { step ->
                            val snappedMs = (step.roundToInt().coerceIn(1, 10)) * 100L
                            onTransitionDurationChanged(snappedMs)
                        },
                        valueRange = 1f..10f,
                        steps = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("transition_duration_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = CinemaCyan,
                            activeTrackColor = CinemaCyan,
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("0.1s", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Text("0.5s (Default)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Text("1.0s", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    }
                }

                // Shared Shuffle Bag Schedule Overview
                if (plan != null && plan.boundaries.isNotEmpty()) {
                    StudioSectionCard(
                        title = "Transition Schedule (${plan.boundaries.size})",
                        icon = Icons.Filled.AutoAwesomeMotion,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ElevatedCard, MaterialTheme.shapes.small)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            plan.boundaries.forEach { b ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Img ${b.fromSegmentIndex + 1} → ${b.toSegmentIndex + 1} @ ${TimestampScriptParser.formatMsToTimestamp(b.boundaryTimeMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary,
                                    )
                                    Text(
                                        text = b.transitionType.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CinemaAmber,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
