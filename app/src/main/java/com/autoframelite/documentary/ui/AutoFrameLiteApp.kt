package com.autoframelite.documentary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.autoframelite.documentary.ui.screens.ExportScreen
import com.autoframelite.documentary.ui.screens.MainScreen
import com.autoframelite.documentary.ui.screens.PreviewScreen
import com.autoframelite.documentary.ui.theme.AutoFrameLiteTheme
import com.autoframelite.documentary.viewmodel.AutoFrameViewModel

object AutoFrameRoutes {
    const val MAIN = "main"
    const val PREVIEW = "preview"
    const val EXPORT = "export"
}

@Composable
fun AutoFrameLiteApp(
    viewModel: AutoFrameViewModel = viewModel(),
) {
    val projectState by viewModel.projectState.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val encoderCheck by viewModel.encoderCheck.collectAsStateWithLifecycle()

    val navController = rememberNavController()

    AutoFrameLiteTheme {
        NavHost(
            navController = navController,
            startDestination = AutoFrameRoutes.MAIN,
        ) {
            composable(AutoFrameRoutes.MAIN) {
                MainScreen(
                    projectState = projectState,
                    onImagesPickedIntent = viewModel::onImagesPicked,
                    onAudioPickedIntent = viewModel::onAudioPicked,
                    onScriptChanged = viewModel::onScriptChanged,
                    onNavigateToPreview = {
                        if (projectState.isProjectReadyForPreview) {
                            navController.navigate(AutoFrameRoutes.PREVIEW)
                        }
                    },
                )
            }

            composable(AutoFrameRoutes.PREVIEW) {
                PreviewScreen(
                    projectState = projectState,
                    previewState = previewState,
                    onPreparePreview = viewModel::preparePreviewIfNeeded,
                    onPlayPause = viewModel::togglePlayPause,
                    onRestart = viewModel::restartPreview,
                    onSeek = viewModel::seekPreview,
                    onPauseForLeave = viewModel::pausePreview,
                    onTransitionDurationChanged = viewModel::onTransitionDurationChanged,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToExport = {
                        viewModel.clearExportStatus()
                        navController.navigate(AutoFrameRoutes.EXPORT)
                    },
                )
            }

            composable(AutoFrameRoutes.EXPORT) {
                ExportScreen(
                    projectState = projectState,
                    exportState = exportState,
                    encoderCheck = encoderCheck,
                    onRefreshEncoderCheck = viewModel::refreshEncoderCheck,
                    onSelectResolution = viewModel::onResolutionSelected,
                    onSelectFps = viewModel::onFpsSelected,
                    onStartExport = viewModel::startExport,
                    onCancelExport = viewModel::cancelExport,
                    onNavigateBack = {
                        if (!exportState.isExporting) {
                            navController.popBackStack()
                        }
                    },
                )
            }
        }
    }
}
