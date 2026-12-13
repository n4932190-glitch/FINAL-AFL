package com.autoframelite.documentary.picker

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.autoframelite.documentary.domain.models.ImportedAudio

sealed interface AudioPickOutcome {
    data class Success(val audio: ImportedAudio) : AudioPickOutcome
    data class Error(val message: String) : AudioPickOutcome
}

object AudioDocumentPicker {

    private val SUPPORTED_EXTENSIONS = setOf("mp3", "wav", "m4a", "aac")

    private val SUPPORTED_MIME_PREFIXES = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/wav",
        "audio/x-wav",
        "audio/wave",
        "audio/vnd.wave",
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/aac",
        "audio/aac-adts",
        "audio/mp4a-latm",
    )

    fun createPickerIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }

    fun inspectAndValidateAudio(context: Context, uri: Uri): AudioPickOutcome {
        val resolver = context.contentResolver
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val displayName = queryDisplayName(resolver, uri) ?: uri.lastPathSegment ?: "audio"
        val resolverMime = resolver.getType(uri)?.lowercase() ?: ""
        val extension = displayName.substringAfterLast('.', "").lowercase()

        if (resolverMime.isNotBlank() &&
            !resolverMime.startsWith("audio/") &&
            extension !in SUPPORTED_EXTENSIONS
        ) {
            return AudioPickOutcome.Error("\"$displayName\" is not a supported audio file (MP3, WAV, M4A, AAC).")
        }

        if (extension.isNotBlank() &&
            extension !in SUPPORTED_EXTENSIONS &&
            resolverMime !in SUPPORTED_MIME_PREFIXES
        ) {
            return AudioPickOutcome.Error("\"$displayName\" format is unsupported. Choose MP3, WAV, M4A, or AAC.")
        }

        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var audioFormat: MediaFormat? = null
            var trackMime = ""
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioFormat = format
                    trackMime = mime
                    extractor.selectTrack(i)
                    break
                }
            }

            if (audioFormat == null) {
                return AudioPickOutcome.Error("\"$displayName\" contains no readable audio track.")
            }

            // Verify a decoder exists on this device for this audio track
            val decoder = runCatching { MediaCodec.createDecoderByType(trackMime) }.getOrNull()
            if (decoder == null) {
                return AudioPickOutcome.Error("No audio decoder available for \"$displayName\" ($trackMime).")
            }
            decoder.release()

            var durationMs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else {
                0L
            }

            if (durationMs <= 0L) {
                durationMs = readDurationWithRetriever(context, uri)
            }

            if (durationMs <= 0L) {
                return AudioPickOutcome.Error("Could not determine audio duration for \"$displayName\".")
            }

            val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }

            val channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }

            AudioPickOutcome.Success(
                ImportedAudio(
                    uri = uri,
                    displayName = displayName,
                    mimeType = trackMime.ifBlank { resolverMime },
                    durationMs = durationMs,
                    sampleRate = sampleRate,
                    channelCount = channelCount,
                )
            )
        } catch (t: Throwable) {
            AudioPickOutcome.Error("Failed to read \"$displayName\": ${t.localizedMessage ?: "corrupted or inaccessible audio"}")
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun readDurationWithRetriever(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }
}
