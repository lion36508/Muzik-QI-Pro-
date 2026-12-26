package org.schabi.newpipe

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.database.Cursor

/**
 * Read-only scanner for media already indexed by Android MediaStore.
 *
 * Android 10+ exposes removable SD-card volumes through getExternalVolumeNames(),
 * so the scanner does not assume that all files live on external_primary.
 */
data class DeviceMediaItem(
    val uri: Uri,
    val title: String,
    val subtitle: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val isVideo: Boolean,
    val folder: String = "Device"
)

object DeviceMediaStore {
    fun readPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                android.Manifest.permission.READ_MEDIA_AUDIO,
                android.Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    /**
     * Request only the media permissions needed to browse the phone gallery.
     * Notification permission is handled separately by the playback/download features.
     */
    fun requestPermissions(): Array<String> = readPermissions()

    fun hasReadPermissions(context: Context): Boolean =
        readPermissions().all { permission ->
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, permission
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    fun scan(context: Context, video: Boolean): List<DeviceMediaItem> {
        val resolver = context.contentResolver
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context).toList().ifEmpty { listOf("external") }
        } else {
            listOf(MediaStore.VOLUME_EXTERNAL)
        }
        val output = ArrayList<DeviceMediaItem>()

        for (volume in volumes) {
            val collection = when {
                video && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    MediaStore.Video.Media.getContentUri(volume)
                video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    MediaStore.Audio.Media.getContentUri(volume)
                else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val projection = if (video) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.TITLE,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.Video.VideoColumns.DURATION,
                    MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.TITLE,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.Audio.AudioColumns.ARTIST,
                    MediaStore.Audio.AudioColumns.ALBUM,
                    MediaStore.Audio.AudioColumns.DURATION,
                    MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
                )
            }
            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.MediaColumns.IS_PENDING}=0"
            } else {
                null
            }
            val order = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

            val cursor = resolver.query(collection, projection, selection, null, order)
                ?: continue
            cursor.use { c ->
                val idColumn = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val titleColumn = c.getColumnIndex(MediaStore.MediaColumns.TITLE)
                val displayNameColumn = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeColumn = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dateColumn = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val durationColumn = c.getColumnIndex(
                    if (video) MediaStore.Video.VideoColumns.DURATION
                    else MediaStore.Audio.AudioColumns.DURATION
                )
                val artistColumn = if (video) -1 else c.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST)
                val albumColumn = if (video) -1 else c.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM)
                val mimeColumn = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val bucketColumn = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)

                while (c.moveToNext()) {
                    val id = c.getLong(idColumn)
                    val title = c.safeString(titleColumn)
                        .ifBlank { c.safeString(displayNameColumn).substringBeforeLast('.') }
                        .ifBlank { if (video) "Video" else "Audio" }
                    val artist = c.safeString(artistColumn)
                    val album = c.safeString(albumColumn)
                    val subtitle = if (video) {
                        c.safeString(mimeColumn).ifBlank { "Video file" }
                    } else {
                        listOf(artist, album).filter { it.isNotBlank() }
                            .joinToString(" · ").ifBlank { "Audio file" }
                    }
                    output += DeviceMediaItem(
                        uri = ContentUris.withAppendedId(collection, id),
                        title = title,
                        subtitle = subtitle,
                        durationMs = c.safeLong(durationColumn).coerceAtLeast(0L),
                        sizeBytes = c.safeLong(sizeColumn).coerceAtLeast(0L),
                        dateAddedSeconds = c.safeLong(dateColumn).coerceAtLeast(0L),
                        isVideo = video,
                        folder = c.safeString(bucketColumn).ifBlank { "Device" }
                    )
                }
            }
        }
        return output.sortedByDescending { it.dateAddedSeconds }
    }

    private fun Cursor.safeString(index: Int): String =
        if (index < 0 || isNull(index)) "" else getString(index).orEmpty()

    private fun Cursor.safeLong(index: Int): Long =
        if (index < 0 || isNull(index)) 0L else getLong(index)
}
