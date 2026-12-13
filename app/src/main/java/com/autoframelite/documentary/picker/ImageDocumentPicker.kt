package com.autoframelite.documentary.picker

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.autoframelite.documentary.domain.models.ImportedImage

data class ImagePickOutcome(
    val images: List<ImportedImage>,
    val skippedMessages: List<String>,
)

object ImageDocumentPicker {

    private val SUPPORTED_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
    )

    private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    fun createPickerIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png", "image/webp"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }

    /**
     * Extracts URIs from the system Document Picker result while strictly preserving
     * the exact order returned by ClipData / Intent.getData().
     */
    fun extractOrderedUris(resultIntent: Intent?): List<Uri> {
        if (resultIntent == null) return emptyList()

        val uris = mutableListOf<Uri>()
        val clipData: ClipData? = resultIntent.clipData
        if (clipData != null && clipData.itemCount > 0) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        } else {
            resultIntent.data?.let { uris.add(it) }
        }
        return uris
    }

    fun takePersistableReadPermission(contentResolver: ContentResolver, uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun inspectAndValidateImages(context: Context, uris: List<Uri>): ImagePickOutcome {
        val resolver = context.contentResolver
        val validImages = mutableListOf<ImportedImage>()
        val skipped = mutableListOf<String>()

        uris.forEach { uri ->
            takePersistableReadPermission(resolver, uri)

            val displayName = queryDisplayName(resolver, uri) ?: uri.lastPathSegment ?: "image"
            val mimeType = resolver.getType(uri)?.lowercase() ?: ""
            val extension = displayName.substringAfterLast('.', "").lowercase()

            val isSupportedFormat = mimeType in SUPPORTED_MIME_TYPES || extension in SUPPORTED_EXTENSIONS
            if (!isSupportedFormat) {
                skipped += "\"$displayName\" is unsupported (only JPG, JPEG, PNG, WEBP allowed)."
                return@forEach
            }

            val bounds = readImageBounds(resolver, uri)
            if (bounds == null || bounds.first <= 0 || bounds.second <= 0) {
                skipped += "\"$displayName\" could not be decoded or is inaccessible."
                return@forEach
            }

            validImages += ImportedImage(
                indexOneBased = validImages.size + 1,
                uri = uri,
                displayName = displayName,
                mimeType = mimeType.ifBlank { "image/$extension" },
                width = bounds.first,
                height = bounds.second,
            )
        }

        return ImagePickOutcome(images = validImages, skippedMessages = skipped)
    }

    fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (colIndex >= 0) cursor.getString(colIndex) else null
                } else null
            }
        }.getOrNull()
    }

    private fun readImageBounds(resolver: ContentResolver, uri: Uri): Pair<Int, Int>? {
        return runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeStream(stream, null, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    opts.outWidth to opts.outHeight
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
