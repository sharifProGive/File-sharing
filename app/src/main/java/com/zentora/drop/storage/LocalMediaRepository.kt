package com.zentora.drop.storage

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.zentora.drop.model.FileCategoryFilter
import com.zentora.drop.model.InstalledAppItem
import com.zentora.drop.model.LocalMediaItem
import com.zentora.drop.model.LocalMediaKind
import com.zentora.drop.model.StorageOverview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class LocalLibrarySnapshot(
    val apps: List<InstalledAppItem> = emptyList(),
    val photos: List<LocalMediaItem> = emptyList(),
    val videos: List<LocalMediaItem> = emptyList(),
    val music: List<LocalMediaItem> = emptyList(),
    val downloads: List<LocalMediaItem> = emptyList(),
    val allFiles: List<LocalMediaItem> = emptyList(),
    val storageOverview: StorageOverview = StorageOverview()
) {
    fun filesForCategory(category: FileCategoryFilter): List<LocalMediaItem> = when (category) {
        FileCategoryFilter.DOCUMENTS -> allFiles.filter { it.kind == LocalMediaKind.DOCUMENT }
        FileCategoryFilter.EBOOKS -> allFiles.filter { it.kind == LocalMediaKind.EBOOK }
        FileCategoryFilter.APKS -> allFiles.filter { it.kind == LocalMediaKind.APK }
        FileCategoryFilter.ARCHIVES -> allFiles.filter { it.kind == LocalMediaKind.ARCHIVE }
        FileCategoryFilter.LARGE_FILES -> allFiles.filter { it.sizeBytes >= LARGE_FILE_THRESHOLD_BYTES }
    }

    companion object {
        const val LARGE_FILE_THRESHOLD_BYTES = 50L * 1024L * 1024L
    }
}

class LocalMediaRepository(
    private val context: Context,
    private val fileStorage: SafeFileStorage
) {

    suspend fun loadFullSnapshot(
        linkedTreeUris: List<String>,
        importedMediaUris: List<String>
    ): LocalLibrarySnapshot = withContext(Dispatchers.IO) {
        val apps = loadInstalledApps()
        val storage = loadStorageOverview()

        val photosMap = LinkedHashMap<String, LocalMediaItem>()
        val videosMap = LinkedHashMap<String, LocalMediaItem>()
        val musicMap = LinkedHashMap<String, LocalMediaItem>()
        val downloadsMap = LinkedHashMap<String, LocalMediaItem>()
        val filesMap = LinkedHashMap<String, LocalMediaItem>()

        fun registerItem(item: LocalMediaItem, isDownload: Boolean = false) {
            filesMap.putIfAbsent(item.uriString, item)
            if (isDownload) {
                downloadsMap.putIfAbsent(item.uriString, item)
            }
            when (item.kind) {
                LocalMediaKind.PHOTO -> photosMap.putIfAbsent(item.uriString, item)
                LocalMediaKind.VIDEO -> videosMap.putIfAbsent(item.uriString, item)
                LocalMediaKind.MUSIC -> musicMap.putIfAbsent(item.uriString, item)
                LocalMediaKind.DOWNLOAD -> downloadsMap.putIfAbsent(item.uriString, item)
                else -> Unit
            }
        }

        // 1. Query Android MediaStore safely (returns accessible device/app media without broad storage permissions)
        queryMediaStoreImages().forEach { registerItem(it) }
        queryMediaStoreVideos().forEach { registerItem(it) }
        queryMediaStoreAudio().forEach { registerItem(it) }
        queryMediaStoreDownloads().forEach { registerItem(it, isDownload = true) }

        // 2. Scan Zentora Drop received/downloads folder
        scanDirectory(fileStorage.getReceiveDirectory(), folderLabel = "ZentoraDrop").forEach {
            registerItem(it, isDownload = true)
        }

        // 3. Scan user-linked SAF folders (persisted via OpenDocumentTree)
        for (treeStr in linkedTreeUris) {
            val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull() ?: continue
            scanSafTree(treeUri, maxDepth = 3).forEach { item ->
                val inDownloads = item.folderName.contains("download", ignoreCase = true)
                registerItem(item, isDownload = inDownloads)
            }
        }

        // 4. Include real items selected via Android Photo Picker or OpenMultipleDocuments
        for (uriStr in importedMediaUris) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            resolveSingleUri(uri)?.let { registerItem(it) }
        }

        LocalLibrarySnapshot(
            apps = apps,
            photos = photosMap.values.sortedByDescending { it.dateModifiedMs },
            videos = videosMap.values.sortedByDescending { it.dateModifiedMs },
            music = musicMap.values.sortedBy { it.displayName.lowercase(Locale.getDefault()) },
            downloads = downloadsMap.values.sortedByDescending { it.dateModifiedMs },
            allFiles = filesMap.values.sortedByDescending { it.dateModifiedMs },
            storageOverview = storage
        )
    }

    fun loadStorageOverview(): StorageOverview {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            StorageOverview(
                totalBytes = stat.totalBytes,
                availableBytes = stat.availableBytes
            )
        }.getOrDefault(StorageOverview())
    }

    fun loadInstalledApps(): List<InstalledAppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())

        val seenPackages = HashSet<String>()
        return resolved.mapNotNull { info ->
            val appInfo = info.activityInfo?.applicationInfo ?: return@mapNotNull null
            val pkg = appInfo.packageName ?: return@mapNotNull null
            if (!seenPackages.add(pkg)) return@mapNotNull null
            val sourceDir = appInfo.sourceDir ?: return@mapNotNull null
            val apkFile = File(sourceDir)
            if (!apkFile.exists() || !apkFile.canRead()) return@mapNotNull null
            val label = runCatching { info.loadLabel(pm)?.toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            val versionName = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L)).versionName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0).versionName
                }
            }.getOrNull().orEmpty()

            InstalledAppItem(
                packageName = pkg,
                appName = label,
                apkPath = sourceDir,
                sizeBytes = apkFile.length(),
                versionName = versionName
            )
        }.sortedBy { it.appName.lowercase(Locale.getDefault()) }
    }

    private fun queryMediaStoreImages(): List<LocalMediaItem> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        return runCatching {
            buildList {
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                    val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                    val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                    var count = 0
                    while (cursor.moveToNext() && count < MAX_QUERY_ITEMS) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else "image/*"
                        val modifiedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                        add(
                            LocalMediaItem(
                                id = "img:$id",
                                uriString = uri.toString(),
                                displayName = name?.takeIf { it.isNotBlank() } ?: "Photo_$id.jpg",
                                sizeBytes = size.coerceAtLeast(0L),
                                mimeType = mime ?: "image/jpeg",
                                dateModifiedMs = if (modifiedSec > 0L) modifiedSec * 1000L else System.currentTimeMillis(),
                                folderName = bucket?.takeIf { it.isNotBlank() } ?: "Camera",
                                kind = LocalMediaKind.PHOTO
                            )
                        )
                        count++
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun queryMediaStoreVideos(): List<LocalMediaItem> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )
        return runCatching {
            buildList {
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                    val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                    val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                    val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    var count = 0
                    while (cursor.moveToNext() && count < MAX_QUERY_ITEMS) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else "video/*"
                        val modifiedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        val duration = if (durCol >= 0) cursor.getLong(durCol) else 0L
                        val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                        add(
                            LocalMediaItem(
                                id = "vid:$id",
                                uriString = uri.toString(),
                                displayName = name?.takeIf { it.isNotBlank() } ?: "Video_$id.mp4",
                                sizeBytes = size.coerceAtLeast(0L),
                                mimeType = mime ?: "video/mp4",
                                dateModifiedMs = if (modifiedSec > 0L) modifiedSec * 1000L else System.currentTimeMillis(),
                                durationMs = duration.coerceAtLeast(0L),
                                folderName = bucket?.takeIf { it.isNotBlank() } ?: "Videos",
                                kind = LocalMediaKind.VIDEO
                            )
                        )
                        count++
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun queryMediaStoreAudio(): List<LocalMediaItem> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ARTIST
        )
        return runCatching {
            buildList {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Audio.Media.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                    val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                    val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    var count = 0
                    while (cursor.moveToNext() && count < MAX_QUERY_ITEMS) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else "audio/*"
                        val modifiedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        val duration = if (durCol >= 0) cursor.getLong(durCol) else 0L
                        val artist = if (artistCol >= 0) cursor.getString(artistCol) else null
                        add(
                            LocalMediaItem(
                                id = "aud:$id",
                                uriString = uri.toString(),
                                displayName = name?.takeIf { it.isNotBlank() } ?: "Audio_$id.mp3",
                                sizeBytes = size.coerceAtLeast(0L),
                                mimeType = mime ?: "audio/mpeg",
                                dateModifiedMs = if (modifiedSec > 0L) modifiedSec * 1000L else System.currentTimeMillis(),
                                durationMs = duration.coerceAtLeast(0L),
                                folderName = "Music",
                                kind = LocalMediaKind.MUSIC,
                                artist = artist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            )
                        )
                        count++
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun queryMediaStoreDownloads(): List<LocalMediaItem> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.DATE_MODIFIED
        )
        return runCatching {
            buildList {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Downloads.SIZE)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Downloads.MIME_TYPE)
                    val dateCol = cursor.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                    var count = 0
                    while (cursor.moveToNext() && count < MAX_QUERY_ITEMS) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        val name = (if (nameCol >= 0) cursor.getString(nameCol) else null) ?: "Download_$id"
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "application/octet-stream"
                        val modifiedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        add(
                            LocalMediaItem(
                                id = "dl:$id",
                                uriString = uri.toString(),
                                displayName = name,
                                sizeBytes = size.coerceAtLeast(0L),
                                mimeType = mime,
                                dateModifiedMs = if (modifiedSec > 0L) modifiedSec * 1000L else System.currentTimeMillis(),
                                folderName = "Downloads",
                                kind = classifyKind(name, mime)
                            )
                        )
                        count++
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun scanDirectory(directory: File, folderLabel: String): List<LocalMediaItem> {
        if (!directory.exists() || !directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".zpart") }
            ?.map { file ->
                val mime = guessMimeFromName(file.name)
                val kind = classifyKind(file.name, mime)
                val duration = if (kind == LocalMediaKind.VIDEO || kind == LocalMediaKind.MUSIC) {
                    extractDurationMs(Uri.fromFile(file))
                } else {
                    0L
                }
                LocalMediaItem(
                    id = "file:${file.absolutePath.hashCode()}",
                    uriString = Uri.fromFile(file).toString(),
                    displayName = file.name,
                    sizeBytes = file.length(),
                    mimeType = mime,
                    dateModifiedMs = file.lastModified(),
                    durationMs = duration,
                    folderName = folderLabel,
                    kind = kind
                )
            }.orEmpty()
    }

    private fun scanSafTree(treeUri: Uri, maxDepth: Int): List<LocalMediaItem> {
        val result = mutableListOf<LocalMediaItem>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val rootFolderLabel = rootDocId.substringAfter(':').substringAfterLast('/').ifBlank { "Folder" }

        fun walk(parentDocId: String, folderName: String, depth: Int) {
            if (depth > maxDepth || result.size >= MAX_SAF_ITEMS) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    while (cursor.moveToNext() && result.size < MAX_SAF_ITEMS) {
                        val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = (if (nameCol >= 0) cursor.getString(nameCol) else null) ?: continue
                        if (name.startsWith(".")) continue
                        val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "application/octet-stream"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, name, depth + 1)
                        } else {
                            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                            val modified = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else System.currentTimeMillis()
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val kind = classifyKind(name, mime)
                            result.add(
                                LocalMediaItem(
                                    id = "saf:${docUri.toString().hashCode()}",
                                    uriString = docUri.toString(),
                                    displayName = name,
                                    sizeBytes = size.coerceAtLeast(0L),
                                    mimeType = mime,
                                    dateModifiedMs = modified,
                                    durationMs = if (kind == LocalMediaKind.VIDEO || kind == LocalMediaKind.MUSIC) {
                                        extractDurationMs(docUri)
                                    } else 0L,
                                    folderName = folderName,
                                    kind = kind
                                )
                            )
                        }
                    }
                }
            }
        }

        walk(rootDocId, rootFolderLabel, 0)
        return result
    }

    fun resolveSingleUri(uri: Uri): LocalMediaItem? {
        return runCatching {
            var name = "file"
            var size = 0L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: name
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
            if (size <= 0L) {
                size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                    ?.coerceAtLeast(0L) ?: 0L
            }
            val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(name)
            val kind = classifyKind(name, mime)
            LocalMediaItem(
                id = "uri:${uri.toString().hashCode()}",
                uriString = uri.toString(),
                displayName = SafeFileStorage.sanitizeFileName(name),
                sizeBytes = size,
                mimeType = mime,
                dateModifiedMs = System.currentTimeMillis(),
                durationMs = if (kind == LocalMediaKind.VIDEO || kind == LocalMediaKind.MUSIC) {
                    extractDurationMs(uri)
                } else 0L,
                folderName = "Device Picker",
                kind = kind
            )
        }.getOrNull()
    }

    private fun extractDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    companion object {
        private const val MAX_QUERY_ITEMS = 250
        private const val MAX_SAF_ITEMS = 250

        fun classifyKind(fileName: String, mimeType: String): LocalMediaKind {
            val lowerMime = mimeType.lowercase(Locale.US)
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            return when {
                lowerMime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp") -> LocalMediaKind.PHOTO
                lowerMime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v") -> LocalMediaKind.VIDEO
                lowerMime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "opus", "wma") -> LocalMediaKind.MUSIC
                ext == "apk" || lowerMime == "application/vnd.android.package-archive" -> LocalMediaKind.APK
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso") -> LocalMediaKind.ARCHIVE
                ext in setOf("epub", "mobi", "azw", "azw3", "fb2", "txt", "chm", "umd", "ebk") -> LocalMediaKind.EBOOK
                ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "odt", "rtf", "wps") -> LocalMediaKind.DOCUMENT
                else -> LocalMediaKind.OTHER
            }
        }

        fun guessMimeFromName(fileName: String): String {
            return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "wav" -> "audio/wav"
                "pdf" -> "application/pdf"
                "apk" -> "application/vnd.android.package-archive"
                "zip" -> "application/zip"
                "txt" -> "text/plain"
                else -> "application/octet-stream"
            }
        }

        fun formatDuration(durationMs: Long): String {
            if (durationMs <= 0L) return ""
            val totalSeconds = durationMs / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
