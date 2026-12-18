package com.example.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.R
import com.example.model.SavedMp3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

object Mp3StorageManager {

    private const val RELATIVE_MUSIC_DIR = "Music/MP3Converter"

    suspend fun saveMp3ToDevice(
        context: Context,
        tempMp3File: File,
        desiredBaseName: String,
        durationMs: Long,
    ): SavedMp3 = withContext(Dispatchers.IO) {
        val cleanBase = VideoToMp3Converter.sanitizeFilename(desiredBaseName)
            .ifBlank { "audio_${System.currentTimeMillis()}" }
        val fileName = "$cleanBase.mp3"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, cleanBase)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, RELATIVE_MUSIC_DIR)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                if (durationMs > 0L) {
                    put(MediaStore.Audio.Media.DURATION, durationMs)
                }
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }

            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val insertedUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore insert failed")

            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    FileInputStream(tempMp3File).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Unable to open MediaStore output stream")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, publishValues, null, null)

                val id = ContentUris.parseId(insertedUri)
                SavedMp3(
                    id = id,
                    uri = insertedUri,
                    file = null,
                    name = fileName,
                    durationMs = durationMs,
                    sizeBytes = tempMp3File.length(),
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                    locationLabel = context.getString(R.string.saved_location_music),
                )
            } catch (e: Exception) {
                try {
                    resolver.delete(insertedUri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
        } else {
            val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(context.filesDir, "Music")
            if (!musicDir.exists()) {
                musicDir.mkdirs()
            }
            var targetFile = File(musicDir, fileName)
            var counter = 1
            while (targetFile.exists()) {
                targetFile = File(musicDir, "${cleanBase}_$counter.mp3")
                counter++
            }
            tempMp3File.copyTo(targetFile, overwrite = true)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile,
            )
            SavedMp3(
                id = targetFile.absolutePath.hashCode().toLong(),
                uri = uri,
                file = targetFile,
                name = targetFile.name,
                durationMs = durationMs,
                sizeBytes = targetFile.length(),
                dateAddedSec = targetFile.lastModified() / 1000L,
                locationLabel = context.getString(R.string.saved_location_app),
            )
        }
    }

    suspend fun loadSavedMp3s(context: Context): List<SavedMp3> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val result = mutableListOf<SavedMp3>()
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.RELATIVE_PATH,
            )
            val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("$RELATIVE_MUSIC_DIR%")
            val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

            try {
                context.contentResolver.query(
                    collection,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: "audio.mp3"
                        val duration = cursor.getLong(durCol)
                        val size = cursor.getLong(sizeCol)
                        val dateAdded = cursor.getLong(dateCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        if (size > 0L) {
                            result.add(
                                SavedMp3(
                                    id = id,
                                    uri = uri,
                                    file = null,
                                    name = name,
                                    durationMs = duration,
                                    sizeBytes = size,
                                    dateAddedSec = dateAdded,
                                    locationLabel = context.getString(R.string.saved_location_music),
                                ),
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
            result
        } else {
            val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(context.filesDir, "Music")
            if (!musicDir.exists()) return@withContext emptyList()
            val files = musicDir.listFiles { f ->
                f.isFile && f.extension.equals("mp3", ignoreCase = true) && f.length() > 0L
            } ?: return@withContext emptyList()

            files.sortedByDescending { it.lastModified() }.map { file ->
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
                SavedMp3(
                    id = file.absolutePath.hashCode().toLong(),
                    uri = uri,
                    file = file,
                    name = file.name,
                    durationMs = readDuration(file),
                    sizeBytes = file.length(),
                    dateAddedSec = file.lastModified() / 1000L,
                    locationLabel = context.getString(R.string.saved_location_app),
                )
            }
        }
    }

    suspend fun copyToCustomUri(
        context: Context,
        sourceUri: Uri,
        destinationUri: Uri,
    ) = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                input.copyTo(output)
            } ?: throw IllegalStateException("Cannot write to destination URI")
        } ?: throw IllegalStateException("Cannot read source MP3")
    }

    suspend fun renameMp3(
        context: Context,
        mp3: SavedMp3,
        newBaseName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanBase = VideoToMp3Converter.sanitizeFilename(newBaseName)
        if (cleanBase.isBlank()) return@withContext false
        val newName = "$cleanBase.mp3"

        try {
            if (mp3.file != null) {
                val target = File(mp3.file.parentFile, newName)
                if (target.exists()) return@withContext false
                mp3.file.renameTo(target)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, newName)
                    put(MediaStore.Audio.Media.TITLE, cleanBase)
                }
                context.contentResolver.update(mp3.uri, values, null, null) > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteMp3(context: Context, mp3: SavedMp3): Boolean = withContext(Dispatchers.IO) {
        try {
            if (mp3.file != null) {
                mp3.file.delete()
            } else {
                context.contentResolver.delete(mp3.uri, null, null) > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    fun createShareIntent(context: Context, mp3: SavedMp3): Intent {
        val shareUri = if (mp3.file != null) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mp3.file)
        } else {
            mp3.uri
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/mpeg"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun readDuration(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}
