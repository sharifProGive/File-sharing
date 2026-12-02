package com.zentora.drop.storage

import com.zentora.drop.model.FavoriteFileItem
import com.zentora.drop.model.LocalMediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class FavoritesStore(private val storageFile: File) {
    private val lock = Any()
    private val _favorites = MutableStateFlow(readAll())
    val favorites: StateFlow<List<FavoriteFileItem>> = _favorites.asStateFlow()

    fun toggleFavorite(item: FavoriteFileItem): Boolean {
        synchronized(lock) {
            val current = _favorites.value
            val exists = current.any { it.uriString == item.uriString }
            val updated = if (exists) {
                current.filterNot { it.uriString == item.uriString }
            } else {
                listOf(item) + current
            }
            writeAll(updated)
            _favorites.value = updated
            return !exists
        }
    }

    fun removeFavorite(uriString: String) {
        synchronized(lock) {
            val updated = _favorites.value.filterNot { it.uriString == uriString }
            writeAll(updated)
            _favorites.value = updated
        }
    }

    private fun readAll(): List<FavoriteFileItem> {
        if (!storageFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(storageFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FavoriteFileItem(
                            id = o.getString("id"),
                            uriString = o.getString("uriString"),
                            displayName = o.getString("displayName"),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            mimeType = o.optString("mimeType", "application/octet-stream"),
                            kind = runCatching { LocalMediaKind.valueOf(o.getString("kind")) }
                                .getOrDefault(LocalMediaKind.OTHER),
                            addedAtMs = o.optLong("addedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun writeAll(items: List<FavoriteFileItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("uriString", item.uriString)
                    put("displayName", item.displayName)
                    put("sizeBytes", item.sizeBytes)
                    put("mimeType", item.mimeType)
                    put("kind", item.kind.name)
                    put("addedAtMs", item.addedAtMs)
                }
            )
        }
        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(arr.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(arr.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }
}

class LinkedSourcesStore(private val storageFile: File) {
    private val lock = Any()
    private val _linkedFolders = MutableStateFlow(readList("folders"))
    val linkedFolders: StateFlow<List<String>> = _linkedFolders.asStateFlow()

    private val _importedMedia = MutableStateFlow(readList("media"))
    val importedMedia: StateFlow<List<String>> = _importedMedia.asStateFlow()

    fun addFolder(treeUri: String) {
        synchronized(lock) {
            if (treeUri in _linkedFolders.value) return
            val updated = _linkedFolders.value + treeUri
            _linkedFolders.value = updated
            save(updated, _importedMedia.value)
        }
    }

    fun addImportedMedia(uris: List<String>) {
        synchronized(lock) {
            val merged = (_importedMedia.value + uris).distinct().takeLast(300)
            _importedMedia.value = merged
            save(_linkedFolders.value, merged)
        }
    }

    private fun readList(key: String): List<String> {
        if (!storageFile.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(storageFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray(key) ?: return emptyList()
            List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
        }.getOrElse { emptyList() }
    }

    private fun save(folders: List<String>, media: List<String>) {
        val root = JSONObject().apply {
            put("folders", JSONArray(folders))
            put("media", JSONArray(media))
        }
        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(root.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
