package com.autoframelite.documentary.data.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PendingMediaStoreVideo(
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
)

object MediaStoreVideoSaver {

    const val TARGET_RELATIVE_PATH = "Movies/AutoFrameLite/"

    fun createPendingMp4Entry(context: Context): PendingMediaStoreVideo {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "AutoFrameLite_$stamp.mp4"

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, TARGET_RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }

        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create MediaStore entry in $TARGET_RELATIVE_PATH")

        return PendingMediaStoreVideo(
            uri = uri,
            displayName = displayName,
            relativePath = TARGET_RELATIVE_PATH,
        )
    }

    fun openWriteDescriptor(context: Context, uri: Uri): ParcelFileDescriptor {
        return context.contentResolver.openFileDescriptor(uri, "rw")
            ?: throw IllegalStateException("Unable to open MediaStore write descriptor.")
    }

    fun finalizePendingEntry(context: Context, uri: Uri) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        context.contentResolver.update(uri, values, null, null)
    }

    fun deleteEntryQuietly(context: Context, uri: Uri?) {
        if (uri == null) return
        runCatching {
            context.contentResolver.delete(uri, null, null)
        }
    }
}
