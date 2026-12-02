package com.zentora.drop.model

enum class LocalMediaKind {
    APP,
    PHOTO,
    VIDEO,
    MUSIC,
    DOWNLOAD,
    DOCUMENT,
    EBOOK,
    APK,
    ARCHIVE,
    OTHER
}

enum class FileCategoryFilter(val title: String, val subtitle: String) {
    DOCUMENTS("Documents", "Word, PPT, Excel, PDF, CSV, etc."),
    EBOOKS("Ebooks", "EPUB, TXT, MOBI, AZW, FB2, etc."),
    APKS("APKs", "Android .apk installation packages"),
    ARCHIVES("Archives", "ZIP, RAR, 7Z, TAR, GZ, ISO, etc."),
    LARGE_FILES("Large Files", "Local files larger than 50 MB")
}

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val apkPath: String,
    val sizeBytes: Long,
    val versionName: String
) {
    val selectionId: String get() = "app:$packageName"

    fun toSelectedFileItem(): SelectedFileItem = SelectedFileItem(
        id = selectionId,
        uriString = "file://$apkPath",
        displayName = "${appName.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { packageName }}.apk",
        sizeBytes = sizeBytes,
        mimeType = "application/vnd.android.package-archive"
    )
}

data class LocalMediaItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val dateModifiedMs: Long,
    val durationMs: Long = 0L,
    val folderName: String = "Local",
    val kind: LocalMediaKind,
    val artist: String? = null
) {
    fun toSelectedFileItem(): SelectedFileItem = SelectedFileItem(
        id = id,
        uriString = uriString,
        displayName = displayName,
        sizeBytes = sizeBytes,
        mimeType = mimeType
    )
}

data class StorageOverview(
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

data class FavoriteFileItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val kind: LocalMediaKind,
    val addedAtMs: Long
) {
    fun toSelectedFileItem(): SelectedFileItem = SelectedFileItem(
        id = id,
        uriString = uriString,
        displayName = displayName,
        sizeBytes = sizeBytes,
        mimeType = mimeType
    )
}
