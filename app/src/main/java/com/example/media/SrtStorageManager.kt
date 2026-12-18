package com.example.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.R
import com.example.model.SavedSrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

object SrtStorageManager {

    private const val RELATIVE_DOWNLOAD_DIR = "Download/MP3Converter"

    suspend fun saveSrtToDownloads(
        context: Context,
        desiredBaseName: String,
        srtContent: String,
    ): SavedSrt = withContext(Dispatchers.IO) {
        val cleanBase = sanitizeSrtBaseName(desiredBaseName)
        val fileName = "${cleanBase}_bn.srt"
        val bytes = srtContent.toByteArray(StandardCharsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DOWNLOAD_DIR)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val insertedUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore Downloads insert failed")

            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: throw IllegalStateException("Unable to open Downloads output stream")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(insertedUri, publishValues, null, null)

                SavedSrt(
                    uri = insertedUri,
                    file = null,
                    name = fileName,
                    sizeBytes = bytes.size.toLong(),
                    locationLabel = context.getString(R.string.srt_saved_location_downloads),
                )
            } catch (e: Exception) {
                try {
                    resolver.delete(insertedUri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
        } else {
            val docsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                ?: File(context.filesDir, "Documents")
            if (!docsDir.exists()) {
                docsDir.mkdirs()
            }
            var targetFile = File(docsDir, fileName)
            var counter = 1
            while (targetFile.exists()) {
                targetFile = File(docsDir, "${cleanBase}_bn_$counter.srt")
                counter++
            }
            targetFile.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile,
            )
            SavedSrt(
                uri = uri,
                file = targetFile,
                name = targetFile.name,
                sizeBytes = targetFile.length(),
                locationLabel = context.getString(R.string.srt_saved_location_app),
            )
        }
    }

    suspend fun writeSrtToCustomUri(
        context: Context,
        destinationUri: Uri,
        srtContent: String,
    ) = withContext(Dispatchers.IO) {
        val bytes = srtContent.toByteArray(StandardCharsets.UTF_8)
        context.contentResolver.openOutputStream(destinationUri, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: context.contentResolver.openOutputStream(destinationUri)?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: throw IllegalStateException("Cannot write .srt to selected destination")
    }

    suspend fun updateSavedSrt(
        context: Context,
        savedSrt: SavedSrt,
        srtContent: String,
    ): SavedSrt = withContext(Dispatchers.IO) {
        val bytes = srtContent.toByteArray(StandardCharsets.UTF_8)
        if (savedSrt.file != null) {
            savedSrt.file.writeBytes(bytes)
        } else {
            context.contentResolver.openOutputStream(savedSrt.uri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            }
        }
        savedSrt.copy(sizeBytes = bytes.size.toLong())
    }

    fun createShareIntent(context: Context, savedSrt: SavedSrt?, srtContent: String, baseName: String): Intent {
        if (savedSrt != null) {
            val shareUri = if (savedSrt.file != null) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", savedSrt.file)
            } else {
                savedSrt.uri
            }
            return Intent(Intent.ACTION_SEND).apply {
                type = "application/x-subrip"
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val tempFile = File(context.cacheDir, "${sanitizeSrtBaseName(baseName)}_bn.srt")
        tempFile.writeText(srtContent, StandardCharsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/x-subrip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun sanitizeSrtBaseName(raw: String): String {
        return raw.trim()
            .removeSuffix(".srt")
            .removeSuffix(".SRT")
            .removeSuffix(".mp3")
            .removeSuffix(".MP3")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { "subtitle_${System.currentTimeMillis()}" }
            .take(80)
    }
}
