package com.gireesh.camviewsplit.data

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

sealed class DeleteResult {
    object Success : DeleteResult()
    data class PermissionRequiredApi29(val intentSender: IntentSender) : DeleteResult()
    data class PermissionRequiredApi30(val intentSender: IntentSender) : DeleteResult()
    object Failed : DeleteResult()
}

data class ImportDetails(
    val displayName: String,
    val isVideo: Boolean,
    val isValid: Boolean,
    val mimeType: String,
    val rejectionReason: String? = null
)

data class ImportBatchResult(
    val importedItems: List<MediaItem>,
    val failedCount: Int,
    val failureMessage: String
)

/**
 * Returns a safe canonical extension for imported media.
 *
 * A declared MIME type is authoritative: unsupported or ambiguous MIME types are rejected
 * instead of being mislabeled as JPEG/MP4. Filename extensions are consulted only when
 * the provider supplies no MIME type.
 */
internal fun canonicalImportExtension(details: ImportDetails): String? {
    val mime = details.mimeType.trim().lowercase(Locale.US).substringBefore(';')
    if (mime.isNotEmpty()) {
        return when (mime) {
            "image/jpeg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/bmp" -> ".bmp"
            "image/heic" -> ".heic"
            "image/heif" -> ".heif"
            "video/mp4" -> ".mp4"
            "video/x-matroska" -> ".mkv"
            "video/webm" -> ".webm"
            "video/3gpp" -> ".3gp"
            "video/avi", "video/x-msvideo" -> ".avi"
            "video/quicktime" -> ".mov"
            "video/mpeg" -> ".mpeg"
            "video/3gpp2" -> ".3g2"
            else -> null
        }
    }

    val extension = details.displayName.substringAfterLast('.', "").lowercase(Locale.US)
    return when {
        details.isVideo && extension in setOf("mp4", "mkv", "webm", "3gp", "3g2", "avi", "mov", "mpeg", "mpg") -> ".$extension"
        !details.isVideo && extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") ->
            if (extension == "jpeg") ".jpg" else ".$extension"
        else -> null
    }
}

class MediaRepository(private val context: Context) {

    private val _mediaItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val mediaItems: StateFlow<List<MediaItem>> = _mediaItems.asStateFlow()

    private val importedDir: File by lazy {
        File(context.filesDir, "imported_media").apply { if (!exists()) mkdirs() }
    }

    private val capturedIndexFile: File by lazy {
        File(context.filesDir, "captured_index.json")
    }

    private val localPlaylistFile: File by lazy {
        File(context.filesDir, "local_playlist.json")
    }

    suspend fun loadAllMedia() = withContext(Dispatchers.IO) {
        val captured = loadCapturedFromIndex()
        val imported = loadImportedFiles()
        val mediaStoreItems = queryCamViewMediaStoreItems()

        val map = linkedMapOf<String, MediaItem>()
        captured.forEach { map[it.uri.toString()] = it }
        mediaStoreItems.forEach { map[it.uri.toString()] = it }
        imported.forEach { map[it.uri.toString()] = it }

        val sorted = map.values.sortedByDescending { it.dateAdded }
        _mediaItems.value = sorted
    }

    suspend fun saveLocalPlaylist(playlist: List<LocalVideoItem>, currentIndex: Int) = withContext(Dispatchers.IO) {
        try {
            if (playlist.isEmpty()) {
                clearLocalPlaylist()
                return@withContext
            }
            val json = JSONObject()
            json.put("currentIndex", currentIndex)
            val array = JSONArray()
            playlist.forEach { item ->
                val obj = JSONObject()
                obj.put("uri", item.uri.toString())
                obj.put("displayName", item.displayName)
                obj.put("durationMs", item.durationMs)
                obj.put("sizeBytes", item.sizeBytes)
                array.put(obj)
            }
            json.put("playlist", array)
            localPlaylistFile.writeText(json.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun loadLocalPlaylist(): Pair<List<LocalVideoItem>, Int> = withContext(Dispatchers.IO) {
        if (!localPlaylistFile.exists()) return@withContext Pair(emptyList(), 0)
        val validItems = mutableListOf<LocalVideoItem>()
        var savedIdx = 0
        try {
            val text = localPlaylistFile.readText()
            val json = JSONObject(text)
            savedIdx = json.optInt("currentIndex", 0)
            val array = json.optJSONArray("playlist") ?: JSONArray()

            val persistedPermissions = context.contentResolver.persistedUriPermissions.map { it.uri.toString() }.toSet()

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val uriStr = obj.optString("uri")
                val name = obj.optString("displayName", "Local Video")
                val dur = obj.optLong("durationMs", 0L)
                val size = obj.optLong("sizeBytes", 0L)

                if (uriStr.isNotEmpty()) {
                    val uri = Uri.parse(uriStr)
                    val isAccessible = if (uri.scheme == "file") {
                        File(uri.path ?: "").exists()
                    } else {
                        persistedPermissions.contains(uriStr) || try {
                            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                        } catch (_: Exception) { false }
                    }

                    if (isAccessible) {
                        validItems.add(LocalVideoItem(uri, name, dur, size))
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        Pair(validItems, savedIdx.coerceIn(0, (validItems.size - 1).coerceAtLeast(0)))
    }

    suspend fun queryAllLocalDeviceVideos(): List<LocalVideoItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<LocalVideoItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE
        )

        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Local Video"
                    val duration = if (durCol != -1) cursor.getLong(durCol) else 0L
                    val size = if (sizeCol != -1) cursor.getLong(sizeCol) else 0L
                    val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

                    val isReadable = try {
                        context.contentResolver.openFileDescriptor(contentUri, "r")?.use { pfd ->
                            pfd.statSize > 0L
                        } ?: false
                    } catch (_: Exception) { false }

                    if (isReadable) {
                        list.add(LocalVideoItem(contentUri, name, duration, size))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("SplitCamRecording", "Failed to query device MediaStore videos: ${e.message}", e)
        }

        Log.d("SplitCamRecording", "MediaStore video discovery completed. Total readable videos: ${list.size}")
        list
    }

    suspend fun clearLocalPlaylist() = withContext(Dispatchers.IO) {
        try {
            if (localPlaylistFile.exists()) localPlaylistFile.delete()
        } catch (_: Exception) {}
    }

    suspend fun addCapturedMedia(uri: Uri, isVideo: Boolean, displayName: String): MediaItem =
        withContext(Dispatchers.IO) {
            var durationMs = 0L
            if (isVideo) {
                durationMs = retrieveVideoDuration(uri)
            }
            val item = MediaItem(
                id = uri.toString(),
                uri = uri,
                isVideo = isVideo,
                displayName = displayName,
                dateAdded = System.currentTimeMillis(),
                durationMs = durationMs,
                isImported = false
            )

            val existing = loadCapturedFromIndex().toMutableList()
            existing.removeAll { it.uri.toString() == uri.toString() }
            existing.add(0, item)
            saveCapturedToIndex(existing)

            val current = _mediaItems.value.toMutableList()
            current.removeAll { it.uri.toString() == uri.toString() }
            current.add(0, item)
            _mediaItems.value = current
            item
        }

    suspend fun importMediaUris(uris: List<Uri>): ImportBatchResult = withContext(Dispatchers.IO) {
        val newItems = mutableListOf<MediaItem>()
        var failedCount = 0

        for (uri in uris) {
            var targetFile: File? = null
            try {
                val details = resolveUriDetails(uri)
                if (!details.isValid) {
                    Log.w("MediaRepository", "Skipping import: ${details.rejectionReason} for URI $uri")
                    failedCount++
                    continue
                }

                val canonicalExt = canonicalImportExtension(details)
                if (canonicalExt == null) {
                    Log.w("MediaRepository", "Skipping import with unsupported or ambiguous MIME/extension: ${details.mimeType} / ${details.displayName}")
                    failedCount++
                    continue
                }

                val filename = "import_${System.currentTimeMillis()}_${(1000..9999).random()}$canonicalExt"
                targetFile = File(importedDir, filename)

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output)
                    }
                }

                if (targetFile.exists() && targetFile.length() > 0) {
                    val fileUri = Uri.fromFile(targetFile)
                    var duration = 0L
                    if (details.isVideo) {
                        duration = retrieveVideoDuration(fileUri)
                    }
                    val item = MediaItem(
                        id = fileUri.toString(),
                        uri = fileUri,
                        isVideo = details.isVideo,
                        displayName = details.displayName.ifEmpty { filename },
                        dateAdded = System.currentTimeMillis(),
                        durationMs = duration,
                        isImported = true
                    )
                    newItems.add(item)
                } else {
                    if (targetFile.exists()) targetFile.delete()
                    failedCount++
                }
            } catch (e: Exception) {
                e.printStackTrace()
                if (targetFile != null && targetFile.exists()) targetFile.delete()
                failedCount++
            }
        }

        if (newItems.isNotEmpty()) {
            val current = _mediaItems.value.toMutableList()
            current.addAll(0, newItems)
            _mediaItems.value = current
        }

        val message = when {
            newItems.isNotEmpty() && failedCount == 0 -> "Imported ${newItems.size} items successfully."
            newItems.isNotEmpty() && failedCount > 0 -> "Imported ${newItems.size} items (${failedCount} failed)."
            else -> "Failed to import media files."
        }

        ImportBatchResult(
            importedItems = newItems,
            failedCount = failedCount,
            failureMessage = message
        )
    }

    suspend fun deleteMediaItem(item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        when (deleteMediaItemWithResult(item)) {
            is DeleteResult.Success -> true
            else -> false
        }
    }

    suspend fun deleteMediaItemWithResult(item: MediaItem): DeleteResult = withContext(Dispatchers.IO) {
        val uri = item.uri
        val fileProviderAuthority = "${context.packageName}.fileprovider"

        if (uri.authority == fileProviderAuthority) {
            val rows = try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) { 0 }
            return@withContext if (rows > 0) {
                removeFromRepositoryState(item)
                DeleteResult.Success
            } else DeleteResult.Failed
        }

        if (item.isImported || uri.scheme == "file") {
            val file = File(uri.path ?: "")
            if (!file.exists()) {
                removeFromRepositoryState(item)
                return@withContext DeleteResult.Success
            }
            val dirPathWithSeparator = importedDir.canonicalPath + File.separator
            if (file.isFile && file.canonicalPath.startsWith(dirPathWithSeparator)) {
                return@withContext if (file.delete()) {
                    removeFromRepositoryState(item)
                    DeleteResult.Success
                } else DeleteResult.Failed
            }
            return@withContext DeleteResult.Failed
        }

        if (uri.scheme == "content") {
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                return@withContext if (rows > 0) {
                    removeFromRepositoryState(item)
                    DeleteResult.Success
                } else DeleteResult.Failed
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (e is RecoverableSecurityException) {
                        return@withContext DeleteResult.PermissionRequiredApi29(e.userAction.actionIntent.intentSender)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                            return@withContext DeleteResult.PermissionRequiredApi30(pi.intentSender)
                        } catch (_: Exception) {}
                    }
                }
            }
        }

        DeleteResult.Failed
    }

    suspend fun confirmApi29Deletion(item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        val rows = try {
            context.contentResolver.delete(item.uri, null, null)
        } catch (_: Exception) {
            0
        }
        if (rows > 0) {
            removeFromRepositoryState(item)
            true
        } else {
            false
        }
    }

    suspend fun confirmApi30Deletion(item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        val uri = item.uri
        if (uri.scheme != "content" || uri.authority == null) {
            return@withContext false
        }

        val projectionColumn = if (item.isVideo) {
            MediaStore.Video.Media._ID
        } else {
            MediaStore.Images.Media._ID
        }

        // Positively query MediaStore by Uri to verify whether the item still exists
        val isConfirmedDeleted = try {
            context.contentResolver.query(
                uri,
                arrayOf(projectionColumn),
                null,
                null,
                null
            )?.use { cursor ->
                cursor.count == 0
            } ?: false
        } catch (_: Exception) {
            false // SecurityException or provider query error -> NOT confirmed deleted!
        }

        if (isConfirmedDeleted) {
            removeFromRepositoryState(item)
            true
        } else {
            false
        }
    }

    fun removeFromRepositoryState(item: MediaItem) {
        val captured = loadCapturedFromIndex().toMutableList()
        captured.removeAll { it.id == item.id }
        saveCapturedToIndex(captured)

        val current = _mediaItems.value.toMutableList()
        current.removeAll { it.id == item.id }
        _mediaItems.value = current
    }

    fun parseCapturedMediaItem(obj: JSONObject): MediaItem? {
        return try {
            val uriStr = obj.optString("uri", "")
            if (uriStr.isEmpty()) return null
            val rawId = obj.optString("id", "")
            val id = if (rawId.isNotEmpty()) rawId else uriStr
            MediaItem(
                id = id,
                uri = Uri.parse(uriStr),
                isVideo = obj.optBoolean("isVideo", true),
                displayName = obj.optString("displayName", "SplitCam Video"),
                dateAdded = obj.optLong("dateAdded", System.currentTimeMillis()),
                durationMs = obj.optLong("durationMs", 0L),
                isImported = false
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun loadCapturedFromIndex(): List<MediaItem> {
        if (!capturedIndexFile.exists()) return emptyList()
        val list = mutableListOf<MediaItem>()
        try {
            val jsonText = capturedIndexFile.readText()
            val array = JSONArray(jsonText)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val item = parseCapturedMediaItem(obj)
                if (item != null) {
                    list.add(item)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    private fun saveCapturedToIndex(items: List<MediaItem>) {
        try {
            val array = JSONArray()
            items.filter { !it.isImported }.forEach { item ->
                val obj = JSONObject()
                obj.put("id", item.id)
                obj.put("uri", item.uri.toString())
                obj.put("isVideo", item.isVideo)
                obj.put("displayName", item.displayName)
                obj.put("dateAdded", item.dateAdded)
                obj.put("durationMs", item.durationMs)
                array.put(obj)
            }
            capturedIndexFile.writeText(array.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadImportedFiles(): List<MediaItem> {
        val list = mutableListOf<MediaItem>()
        val files = importedDir.listFiles() ?: return emptyList()
        for (file in files) {
            val isVideo = file.extension.lowercase(Locale.US) in listOf("mp4", "mkv", "webm", "3gp", "avi", "mov")
            val fileUri = Uri.fromFile(file)
            var duration = 0L
            if (isVideo) {
                duration = retrieveVideoDuration(fileUri)
            }
            list.add(
                MediaItem(
                    id = fileUri.toString(),
                    uri = fileUri,
                    isVideo = isVideo,
                    displayName = file.name,
                    dateAdded = file.lastModified(),
                    durationMs = duration,
                    isImported = true
                )
            )
        }
        return list
    }

    private fun queryCamViewMediaStoreItems(): List<MediaItem> {
        val list = mutableListOf<MediaItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION
        )
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("%Movies/SplitCam%")

        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn)
                    val dateAdded = cursor.getLong(dateColumn) * 1000
                    val duration = cursor.getLong(durationColumn)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

                    list.add(
                        MediaItem(
                            id = contentUri.toString(),
                            uri = contentUri,
                            isVideo = true,
                            displayName = name ?: "SplitCam Video",
                            dateAdded = dateAdded,
                            durationMs = duration,
                            isImported = false
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun resolveUriDetails(uri: Uri): ImportDetails {
        var name = "imported_${System.currentTimeMillis()}"
        var mimeType = (context.contentResolver.getType(uri) ?: "").trim().lowercase(Locale.US)

        try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    if (nameIdx != -1) {
                        val displayName = cursor.getString(nameIdx)
                        if (!displayName.isNullOrEmpty()) name = displayName
                    }
                    val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    if (mimeIdx != -1 && mimeType.isEmpty()) {
                        val queriedMime = cursor.getString(mimeIdx)
                        if (!queriedMime.isNullOrEmpty()) mimeType = queriedMime.trim().lowercase(Locale.US)
                    }
                }
            }
        } catch (_: Exception) {}

        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)

        val supportedImageMimes = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/bmp", "image/heic", "image/heif")
        val supportedVideoMimes = setOf("video/mp4", "video/x-matroska", "video/webm", "video/3gpp", "video/avi", "video/quicktime", "video/x-msvideo", "video/mpeg", "video/3gpp2")

        val supportedImageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        val supportedVideoExts = setOf("mp4", "mkv", "webm", "3gp", "avi", "mov")

        val isVideo: Boolean
        val isValid: Boolean
        var reason: String? = null

        if (mimeType.isNotEmpty()) {
            if (mimeType in supportedVideoMimes || mimeType.startsWith("video/")) {
                isVideo = true
                isValid = true
            } else if (mimeType in supportedImageMimes || mimeType.startsWith("image/")) {
                isVideo = false
                isValid = true
            } else {
                isVideo = false
                isValid = false
                reason = "Unsupported MIME type: $mimeType"
            }
        } else {
            if (ext in supportedVideoExts) {
                isVideo = true
                isValid = true
            } else if (ext in supportedImageExts) {
                isVideo = false
                isValid = true
            } else {
                isVideo = false
                isValid = false
                reason = "Unknown media type and unsupported extension: .$ext"
            }
        }

        return ImportDetails(
            displayName = name,
            isVideo = isVideo,
            isValid = isValid,
            mimeType = mimeType,
            rejectionReason = reason
        )
    }

    private fun retrieveVideoDuration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val time = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            time?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }
}
