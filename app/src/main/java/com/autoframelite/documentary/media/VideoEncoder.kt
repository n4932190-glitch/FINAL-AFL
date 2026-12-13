package com.autoframelite.documentary.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.domain.models.ImportedImage
import com.autoframelite.documentary.domain.models.TimelinePlan
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Hardware-assisted MediaCodec H.264 video encoder driven by OpenGL ES 2.0 via EGL14 input Surface.
 * All EGL and GL calls run on a dedicated single thread to guarantee strict thread-affinity.
 */
object VideoEncoder {

    private const val MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val TIMEOUT_US = 10_000L
    private const val EGL_RECORDABLE_ANDROID = 0x3142

    fun encodeTimelineToTempMp4(
        context: Context,
        plan: TimelinePlan,
        images: List<ImportedImage>,
        resolution: ExportResolution,
        fps: ExportFps,
        encoderName: String?,
        outputVideoMp4: File,
        isCancelled: () -> Boolean,
        onFrameProgress: (renderedFrames: Int, totalFrames: Int) -> Unit,
    ) {
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "AutoFrameVideoEncoderThread")
        }
        try {
            val future = executor.submit<Unit> {
                encodeOnGlThread(
                    context = context,
                    plan = plan,
                    images = images,
                    resolution = resolution,
                    fps = fps,
                    encoderName = encoderName,
                    outputVideoMp4 = outputVideoMp4,
                    isCancelled = isCancelled,
                    onFrameProgress = onFrameProgress,
                )
            }
            future.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw (e.cause ?: e)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun encodeOnGlThread(
        context: Context,
        plan: TimelinePlan,
        images: List<ImportedImage>,
        resolution: ExportResolution,
        fps: ExportFps,
        encoderName: String?,
        outputVideoMp4: File,
        isCancelled: () -> Boolean,
        onFrameProgress: (renderedFrames: Int, totalFrames: Int) -> Unit,
    ) {
        val width = resolution.width
        val height = resolution.height
        val targetFps = fps.fps
        val totalFrames = ((plan.totalDurationMs.toDouble() / 1000.0) * targetFps)
            .roundToInt()
            .coerceAtLeast(1)

        var encoder: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrackIndex = -1

        var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        var renderer: OpenGLRenderer? = null

        try {
            val format = MediaFormat.createVideoFormat(MIME_AVC, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, resolution.bitrateForFps(targetFps))
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = if (encoderName != null) {
                MediaCodec.createByCodecName(encoderName)
            } else {
                MediaCodec.createEncoderByType(MIME_AVC)
            }
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            // Set up EGL14 on the encoder's input Surface
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                throw IllegalStateException("Unable to open EGL14 display.")
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IllegalStateException("Unable to initialize EGL14.")
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0 || configs[0] == null
            ) {
                throw IllegalStateException("No matching EGLConfig for OpenGL ES 2.0 video encoding.")
            }

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                throw IllegalStateException("Failed to create EGLContext.")
            }

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], inputSurface, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                throw IllegalStateException("Failed to create EGLSurface from encoder input Surface.")
            }

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw IllegalStateException("Failed to make EGLContext current.")
            }

            renderer = OpenGLRenderer(context = context, maxCachedTextures = 4).apply {
                initialize()
            }

            muxer = MediaMuxer(outputVideoMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                while (true) {
                    val outputIndex = encoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) {
                                throw IllegalStateException("Video encoder format changed after muxer started.")
                            }
                            muxerTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outputIndex >= 0 -> {
                            val encodedData = encoder.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Encoder outputBuffer $outputIndex was null.")
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(muxerTrackIndex, encodedData, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            for (frameIndex in 0 until totalFrames) {
                if (isCancelled()) {
                    throw InterruptedException("Export cancelled by user.")
                }

                val ptsUs = (frameIndex.toLong() * 1_000_000L) / targetFps.toLong()
                val timeMs = ptsUs / 1000L

                renderer.drawFrame(
                    plan = plan,
                    images = images,
                    timeMs = timeMs,
                    viewportWidth = width,
                    viewportHeight = height,
                )

                EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsUs * 1000L)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                drainEncoder(endOfStream = false)
                onFrameProgress(frameIndex + 1, totalFrames)
            }

            drainEncoder(endOfStream = true)
        } finally {
            runCatching { renderer?.release() }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(
                        eglDisplay,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT,
                    )
                }
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
                }
                runCatching { EGL14.eglReleaseThread() }
                runCatching { EGL14.eglTerminate(eglDisplay) }
            }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { inputSurface?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }
}
