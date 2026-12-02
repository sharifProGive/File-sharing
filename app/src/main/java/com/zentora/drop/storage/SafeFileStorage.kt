package com.zentora.drop.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class SafeFileStorage private constructor(
    private val context: Context?,
    private val overrideReceiveDir: File?,
    private val overrideStagingDir: File?
) {
    constructor(context: Context) : this(context.applicationContext, null, null)

    constructor(receiveDir: File, stagingDir: File) : this(null, receiveDir, stagingDir)

    fun getReceiveDirectory(): File {
        val dir = overrideReceiveDir ?: run {
            val ctx = requireNotNull(context)
            val externalDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            File(externalDir ?: ctx.filesDir, "ZentoraDrop")
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getStagingDirectory(): File {
        val dir = overrideStagingDir ?: File(requireNotNull(context).filesDir, "ZentoraDrop/.staging")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getPartFile(sha256Key: String): File {
        val safeKey = sha256Key.filter { it.isLetterOrDigit() }.take(32).ifEmpty { "part" }
        return File(getStagingDirectory(), "$safeKey.zpart")
    }

    fun promoteVerifiedFile(
        verifiedPartFile: File,
        originalName: String,
        mimeType: String,
        customSafTreeUri: String?
    ): String {
        val safeName = sanitizeFileName(originalName)

        // 1. If user picked a custom SAF receive folder, stream verified file into that tree.
        if (context != null && !customSafTreeUri.isNullOrBlank()) {
            val safResult = runCatching {
                writeToSafTree(verifiedPartFile, safeName, mimeType, Uri.parse(customSafTreeUri))
            }.getOrNull()
            if (safResult != null) {
                verifiedPartFile.delete()
                return safResult.toString()
            }
        }

        // 2. Always persist cleanly into app-scoped Downloads/ZentoraDrop (and mirror to public Downloads via MediaStore on API 29+).
        val targetFile = resolveUniqueFile(getReceiveDirectory(), safeName)
        moveOrCopyFile(verifiedPartFile, targetFile)

        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                mirrorToPublicDownloads(targetFile, safeName, mimeType)
            }
        }
        return targetFile.absolutePath
    }

    fun getContentUriForPath(savedPath: String): Uri? {
        val ctx = context ?: return null
        if (savedPath.startsWith("content://")) {
            return Uri.parse(savedPath)
        }
        val file = File(savedPath)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        }.getOrNull()
    }

    private fun writeToSafTree(
        sourceFile: File,
        safeName: String,
        mimeType: String,
        treeUri: Uri
    ): Uri? {
        val ctx = context ?: return null
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val resolvedMime = mimeType.ifBlank { "application/octet-stream" }
        val newDocUri = DocumentsContract.createDocument(
            ctx.contentResolver,
            parentDocUri,
            resolvedMime,
            safeName
        ) ?: return null

        ctx.contentResolver.openOutputStream(newDocUri, "w")?.use { output ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: return null

        return newDocUri
    }

    private fun mirrorToPublicDownloads(sourceFile: File, safeName: String, mimeType: String) {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ZentoraDrop")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        try {
            resolver.openOutputStream(itemUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(itemUri, done, null, null)
        } catch (_: Exception) {
            resolver.delete(itemUri, null, null)
        }
    }

    private fun moveOrCopyFile(source: File, destination: File) {
        if (source.renameTo(destination)) return
        FileInputStream(source).use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (!source.delete()) {
            throw IOException("Moved file to ${destination.name}, failed to clean staging part")
        }
    }

    companion object {
        private val FORBIDDEN_CHARS = Regex("""[<>:"/\\|?*\u0000-\u001F]""")

        fun sanitizeFileName(rawName: String): String {
            val leaf = rawName.substringAfterLast('/').substringAfterLast('\\')
            var cleaned = leaf
                .replace(FORBIDDEN_CHARS, "_")
                .replace("..", "_")
                .trim()
                .trimStart('.')
                .trimEnd('.')
            if (cleaned.isEmpty() || cleaned.all { it == '_' || it == '.' }) {
                cleaned = "received_file"
            }
            if (cleaned.length > 180) {
                val ext = cleaned.substringAfterLast('.', "")
                cleaned = if (ext.isNotEmpty() && ext.length <= 16) {
                    "${cleaned.take(160)}.$ext"
                } else {
                    cleaned.take(180)
                }
            }
            return cleaned
        }

        fun resolveUniqueFile(directory: File, safeName: String): File {
            var candidate = File(directory, safeName)
            if (!candidate.exists()) return candidate

            val dotIndex = safeName.lastIndexOf('.')
            val baseName = if (dotIndex > 0) safeName.substring(0, dotIndex) else safeName
            val extension = if (dotIndex > 0) safeName.substring(dotIndex) else ""

            var counter = 1
            while (candidate.exists()) {
                candidate = File(directory, "${baseName}_($counter)$extension")
                counter++
            }
            return candidate
        }
    }
}
