package com.zentora.drop.storage

import android.content.Context
import com.zentora.drop.model.DeviceSettings
import com.zentora.drop.model.ResumeCheckpoint
import com.zentora.drop.model.ThemeMode
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class DeviceSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<DeviceSettings> = _settings.asStateFlow()

    private fun load(): DeviceSettings {
        val defaultName = DeviceSettings.defaultDeviceName()
        return DeviceSettings(
            deviceName = prefs.getString(KEY_DEVICE_NAME, defaultName)?.ifBlank { defaultName } ?: defaultName,
            transferPort = prefs.getInt(KEY_PORT, DeviceSettings.DEFAULT_TRANSFER_PORT)
                .coerceIn(DeviceSettings.MIN_PORT, DeviceSettings.MAX_PORT),
            themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME, ThemeMode.DARK.key)),
            requireSha256Verification = prefs.getBoolean(KEY_VERIFY_SHA256, true),
            enableValidatedResume = prefs.getBoolean(KEY_AUTO_RESUME, true),
            receiveFolderUri = prefs.getString(KEY_FOLDER_URI, null),
            receiveFolderLabel = prefs.getString(KEY_FOLDER_LABEL, "App Downloads/ZentoraDrop")
                ?: "App Downloads/ZentoraDrop"
        )
    }

    fun update(transform: (DeviceSettings) -> DeviceSettings) {
        val updated = transform(_settings.value).let { s ->
            s.copy(
                deviceName = s.deviceName.trim().take(32).ifEmpty { DeviceSettings.defaultDeviceName() },
                transferPort = s.transferPort.coerceIn(DeviceSettings.MIN_PORT, DeviceSettings.MAX_PORT)
            )
        }
        prefs.edit()
            .putString(KEY_DEVICE_NAME, updated.deviceName)
            .putInt(KEY_PORT, updated.transferPort)
            .putString(KEY_THEME, updated.themeMode.key)
            .putBoolean(KEY_VERIFY_SHA256, updated.requireSha256Verification)
            .putBoolean(KEY_AUTO_RESUME, updated.enableValidatedResume)
            .putString(KEY_FOLDER_URI, updated.receiveFolderUri)
            .putString(KEY_FOLDER_LABEL, updated.receiveFolderLabel)
            .apply()
        _settings.value = updated
    }

    companion object {
        private const val PREFS_NAME = "zentora_drop_settings"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_PORT = "transfer_port"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_VERIFY_SHA256 = "verify_sha256"
        private const val KEY_AUTO_RESUME = "auto_resume"
        private const val KEY_FOLDER_URI = "folder_uri"
        private const val KEY_FOLDER_LABEL = "folder_label"
    }
}

class LocalHistoryStore(private val storageFile: File) {
    private val lock = Any()
    private val _entries = MutableStateFlow(readEntries())
    val entries: StateFlow<List<TransferHistoryEntry>> = _entries.asStateFlow()

    fun addEntry(entry: TransferHistoryEntry) {
        synchronized(lock) {
            val updated = (listOf(entry) + _entries.value).take(MAX_HISTORY_ITEMS)
            writeEntries(updated)
            _entries.value = updated
        }
    }

    fun removeEntry(id: String) {
        synchronized(lock) {
            val updated = _entries.value.filterNot { it.id == id }
            writeEntries(updated)
            _entries.value = updated
        }
    }

    fun clearAll() {
        synchronized(lock) {
            writeEntries(emptyList())
            _entries.value = emptyList()
        }
    }

    private fun readEntries(): List<TransferHistoryEntry> {
        if (!storageFile.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(storageFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val names = obj.optJSONArray("fileNames")?.let { arr ->
                        List(arr.length()) { idx -> arr.optString(idx) }
                    } ?: emptyList()
                    val paths = obj.optJSONArray("savedPaths")?.let { arr ->
                        List(arr.length()) { idx -> arr.optString(idx) }
                    } ?: emptyList()
                    add(
                        TransferHistoryEntry(
                            id = obj.getString("id"),
                            timestampEpochMs = obj.getLong("timestampEpochMs"),
                            direction = runCatching {
                                TransferDirection.valueOf(obj.getString("direction"))
                            }.getOrDefault(TransferDirection.RECEIVE),
                            peerName = obj.optString("peerName", "Peer"),
                            fileNames = names,
                            fileCount = obj.optInt("fileCount", names.size),
                            totalBytes = obj.optLong("totalBytes", 0L),
                            status = runCatching {
                                TransferStatus.valueOf(obj.getString("status"))
                            }.getOrDefault(TransferStatus.COMPLETED),
                            sha256Verified = obj.optBoolean("sha256Verified", false),
                            savedPaths = paths,
                            averageSpeedBps = obj.optDouble("averageSpeedBps", 0.0),
                            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun writeEntries(entries: List<TransferHistoryEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject().apply {
                put("id", entry.id)
                put("timestampEpochMs", entry.timestampEpochMs)
                put("direction", entry.direction.name)
                put("peerName", entry.peerName)
                put("fileNames", JSONArray(entry.fileNames))
                put("fileCount", entry.fileCount)
                put("totalBytes", entry.totalBytes)
                put("status", entry.status.name)
                put("sha256Verified", entry.sha256Verified)
                put("savedPaths", JSONArray(entry.savedPaths))
                put("averageSpeedBps", entry.averageSpeedBps)
                if (!entry.errorMessage.isNullOrBlank()) {
                    put("errorMessage", entry.errorMessage)
                }
            }
            array.put(obj)
        }
        atomicWriteText(storageFile, array.toString(2))
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 200
    }
}

class ResumeRegistryStore(private val storageFile: File) {
    private val lock = Any()

    fun findValidCheckpoint(expectedSha256: String, expectedSize: Long): ResumeCheckpoint? {
        synchronized(lock) {
            val all = readMap()
            val checkpoint = all[checkpointKey(expectedSha256, expectedSize)] ?: return null
            val partFile = File(checkpoint.partFilePath)
            if (!partFile.exists() || partFile.length() <= 0L || partFile.length() > expectedSize) {
                all.remove(checkpointKey(expectedSha256, expectedSize))
                writeMap(all)
                return null
            }
            return checkpoint.copy(bytesWritten = partFile.length())
        }
    }

    fun saveCheckpoint(checkpoint: ResumeCheckpoint) {
        synchronized(lock) {
            val all = readMap()
            all[checkpointKey(checkpoint.expectedSha256, checkpoint.expectedSize)] = checkpoint
            writeMap(all)
        }
    }

    fun removeCheckpoint(expectedSha256: String, expectedSize: Long) {
        synchronized(lock) {
            val all = readMap()
            if (all.remove(checkpointKey(expectedSha256, expectedSize)) != null) {
                writeMap(all)
            }
        }
    }

    private fun checkpointKey(sha256: String, size: Long): String = "${sha256.lowercase()}_$size"

    private fun readMap(): MutableMap<String, ResumeCheckpoint> {
        if (!storageFile.exists()) return mutableMapOf()
        return runCatching {
            val root = JSONObject(storageFile.readText(Charsets.UTF_8))
            val result = mutableMapOf<String, ResumeCheckpoint>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.getJSONObject(key)
                result[key] = ResumeCheckpoint(
                    expectedSha256 = obj.getString("expectedSha256"),
                    expectedSize = obj.getLong("expectedSize"),
                    originalName = obj.getString("originalName"),
                    partFilePath = obj.getString("partFilePath"),
                    bytesWritten = obj.getLong("bytesWritten"),
                    prefixSha256 = obj.getString("prefixSha256"),
                    updatedAtMs = obj.getLong("updatedAtMs")
                )
            }
            result
        }.getOrElse { mutableMapOf() }
    }

    private fun writeMap(map: Map<String, ResumeCheckpoint>) {
        val root = JSONObject()
        for ((key, cp) in map) {
            root.put(
                key,
                JSONObject().apply {
                    put("expectedSha256", cp.expectedSha256)
                    put("expectedSize", cp.expectedSize)
                    put("originalName", cp.originalName)
                    put("partFilePath", cp.partFilePath)
                    put("bytesWritten", cp.bytesWritten)
                    put("prefixSha256", cp.prefixSha256)
                    put("updatedAtMs", cp.updatedAtMs)
                }
            )
        }
        atomicWriteText(storageFile, root.toString(2))
    }
}

private fun atomicWriteText(target: File, content: String) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, "${target.name}.tmp")
    tmp.writeText(content, Charsets.UTF_8)
    if (!tmp.renameTo(target)) {
        target.writeText(content, Charsets.UTF_8)
        tmp.delete()
    }
}
