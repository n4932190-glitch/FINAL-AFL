package com.autoframelite.documentary.export

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import com.autoframelite.documentary.domain.models.EncoderCheckResult
import com.autoframelite.documentary.domain.models.ExportFps
import com.autoframelite.documentary.domain.models.ExportResolution
import com.autoframelite.documentary.media.AudioSynchronizer

object EncoderCompatibility {

    fun checkSupport(
        resolution: ExportResolution,
        fps: ExportFps,
        requireAudioEncoder: Boolean,
    ): EncoderCheckResult {
        if (requireAudioEncoder && !AudioSynchronizer.isAacEncoderAvailable()) {
            return EncoderCheckResult(
                isSupported = false,
                encoderName = null,
                failureReason = "No AAC audio encoder is available on this device.",
                recommendedResolution = null,
                recommendedFps = null,
            )
        }

        val avcEncoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
                }
            }

        if (avcEncoders.isEmpty()) {
            return EncoderCheckResult(
                isSupported = false,
                encoderName = null,
                failureReason = "No H.264 (AVC) video encoder found on this device.",
                recommendedResolution = null,
                recommendedFps = null,
            )
        }

        // Prefer hardware-accelerated encoders first when available
        val sortedEncoders = avcEncoders.sortedByDescending { info ->
            !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                !info.name.startsWith("c2.android.", ignoreCase = true)
        }

        for (info in sortedEncoders) {
            val caps = runCatching {
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            }.getOrNull() ?: continue

            val supportsSurface = caps.colorFormats.any {
                it == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            }
            if (!supportsSurface) continue

            val videoCaps = caps.videoCapabilities ?: continue
            val sizeOk = videoCaps.isSizeSupported(resolution.width, resolution.height)
            val rateOk = sizeOk && videoCaps.areSizeAndRateSupported(
                resolution.width,
                resolution.height,
                fps.fps.toDouble(),
            )
            if (rateOk) {
                return EncoderCheckResult(
                    isSupported = true,
                    encoderName = info.name,
                    failureReason = null,
                    recommendedResolution = resolution,
                    recommendedFps = fps,
                )
            }
        }

        // Find highest compatible fallback suggestion without modifying user's selection
        val fallback = findBestSupportedOption(sortedEncoders)
        val reason = buildString {
            append("${resolution.label} (${resolution.width}×${resolution.height}) at ${fps.fps} FPS is not supported by this device's H.264 encoder.")
            if (fallback != null) {
                append(" Recommended compatible option: ${fallback.first.label} at ${fallback.second.fps} FPS.")
            }
        }

        return EncoderCheckResult(
            isSupported = false,
            encoderName = null,
            failureReason = reason,
            recommendedResolution = fallback?.first,
            recommendedFps = fallback?.second,
        )
    }

    private fun findBestSupportedOption(
        encoders: List<MediaCodecInfo>,
    ): Pair<ExportResolution, ExportFps>? {
        val resolutionsDesc = ExportResolution.entries.sortedByDescending { it.width }
        val fpsDesc = ExportFps.entries.sortedByDescending { it.fps }

        for (res in resolutionsDesc) {
            for (fps in fpsDesc) {
                for (info in encoders) {
                    val caps = runCatching {
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    }.getOrNull() ?: continue
                    val supportsSurface = caps.colorFormats.any {
                        it == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    }
                    if (!supportsSurface) continue
                    val vCaps = caps.videoCapabilities ?: continue
                    if (vCaps.areSizeAndRateSupported(res.width, res.height, fps.fps.toDouble())) {
                        return res to fps
                    }
                }
            }
        }
        return null
    }
}
