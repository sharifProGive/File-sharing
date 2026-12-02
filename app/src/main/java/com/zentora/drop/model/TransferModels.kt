package com.zentora.drop.model

import android.os.Build

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

data class DeviceSettings(
    val deviceName: String = defaultDeviceName(),
    val transferPort: Int = DEFAULT_TRANSFER_PORT,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val requireSha256Verification: Boolean = true,
    val enableValidatedResume: Boolean = true,
    val receiveFolderUri: String? = null,
    val receiveFolderLabel: String = "App Downloads/ZentoraDrop"
) {
    companion object {
        const val DEFAULT_TRANSFER_PORT = 45888
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535

        fun defaultDeviceName(): String {
            val model = Build.MODEL?.trim().orEmpty()
            return if (model.isNotEmpty()) "Zentora $model".take(32) else "Zentora Device"
        }
    }
}

data class SelectedFileItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String? = null
)

data class OfferFileDescriptor(
    val fileId: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String
)

data class IncomingTransferOffer(
    val sessionId: String,
    val senderName: String,
    val senderAddress: String,
    val files: List<OfferFileDescriptor>,
    val totalBytes: Long
)

enum class TransferDirection(val label: String) {
    SEND("Sent"),
    RECEIVE("Received")
}

enum class TransferStatus {
    IDLE,
    PREPARING,
    CONNECTING,
    AWAITING_APPROVAL,
    TRANSFERRING,
    VERIFYING,
    COMPLETED,
    CANCELLED,
    REJECTED,
    FAILED
}

data class ActiveTransferProgress(
    val sessionId: String = "",
    val direction: TransferDirection = TransferDirection.SEND,
    val peerName: String = "",
    val currentFileName: String = "",
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val fileBytesTransferred: Long = 0L,
    val fileTotalBytes: Long = 0L,
    val overallBytesTransferred: Long = 0L,
    val overallTotalBytes: Long = 0L,
    val speedBytesPerSecond: Double = 0.0,
    val etaSeconds: Long = -1L,
    val resumedBytes: Long = 0L,
    val status: TransferStatus = TransferStatus.IDLE,
    val errorMessage: String? = null,
    val verifiedSha256Count: Int = 0
) {
    val isActive: Boolean
        get() = status == TransferStatus.PREPARING ||
            status == TransferStatus.CONNECTING ||
            status == TransferStatus.AWAITING_APPROVAL ||
            status == TransferStatus.TRANSFERRING ||
            status == TransferStatus.VERIFYING

    val overallFraction: Float
        get() = if (overallTotalBytes > 0L) {
            (overallBytesTransferred.toDouble() / overallTotalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

    val currentFileFraction: Float
        get() = if (fileTotalBytes > 0L) {
            (fileBytesTransferred.toDouble() / fileTotalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class TransferHistoryEntry(
    val id: String,
    val timestampEpochMs: Long,
    val direction: TransferDirection,
    val peerName: String,
    val fileNames: List<String>,
    val fileCount: Int,
    val totalBytes: Long,
    val status: TransferStatus,
    val sha256Verified: Boolean,
    val savedPaths: List<String>,
    val averageSpeedBps: Double,
    val errorMessage: String? = null
)

data class ResumeCheckpoint(
    val expectedSha256: String,
    val expectedSize: Long,
    val originalName: String,
    val partFilePath: String,
    val bytesWritten: Long,
    val prefixSha256: String,
    val updatedAtMs: Long
)

data class WifiDirectPeer(
    val deviceName: String,
    val deviceAddress: String,
    val statusCode: Int,
    val isGroupOwner: Boolean
) {
    val statusLabel: String
        get() = when (statusCode) {
            0 -> "Connected"
            1 -> "Invited"
            2 -> "Failed"
            3 -> "Available"
            else -> "Unavailable"
        }
}

data class WifiDirectConnectionState(
    val groupFormed: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerAddress: String? = null
)

data class HotspotInfo(
    val ssid: String = "",
    val passphrase: String = "",
    val hostIp: String = "",
    val isActive: Boolean = false,
    val statusMessage: String? = null
)

data class PairingPayload(
    val version: Int = 1,
    val deviceName: String,
    val hostIp: String,
    val port: Int,
    val sessionToken: String,
    val transportMode: String,
    val hotspotSsid: String? = null,
    val hotspotPassphrase: String? = null,
    val role: String = ROLE_RECEIVER,
    val connectionId: String? = null
) {
    fun toUriString(): String {
        val params = buildList {
            add("v" to version.toString())
            add("name" to deviceName)
            add("ip" to hostIp)
            add("port" to port.toString())
            add("token" to sessionToken)
            add("mode" to transportMode)
            if (role != ROLE_RECEIVER) {
                add("role" to role)
            }
            if (!connectionId.isNullOrBlank()) {
                add("cid" to connectionId)
            }
            if (!hotspotSsid.isNullOrBlank()) {
                add("ssid" to hotspotSsid)
            }
            if (!hotspotPassphrase.isNullOrBlank()) {
                add("psk" to hotspotPassphrase)
            }
        }
        val query = params.joinToString("&") { (k, v) ->
            "${encodeComponent(k)}=${encodeComponent(v)}"
        }
        return "$SCHEME://$HOST?$query"
    }

    companion object {
        const val SCHEME = "zentoradrop"
        const val HOST = "pair"
        const val ROLE_RECEIVER = "receiver"
        const val ROLE_SENDER = "sender"

        private fun encodeComponent(value: String): String =
            java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

        private fun decodeComponent(value: String): String =
            java.net.URLDecoder.decode(value, Charsets.UTF_8.name())

        fun parse(raw: String): PairingPayload? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("$SCHEME://$HOST")) return null
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
            if (uri.scheme != SCHEME || uri.host != HOST) return null
            val rawQuery = uri.rawQuery ?: return null
            val params = rawQuery.split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null
                    else decodeComponent(pair.substring(0, idx)) to decodeComponent(pair.substring(idx + 1))
                }
                .toMap()

            val ip = params["ip"]?.trim().orEmpty()
            val port = params["port"]?.toIntOrNull() ?: return null
            val token = params["token"]?.trim().orEmpty()
            val name = params["name"]?.trim().orEmpty().ifEmpty { "Peer" }
            val mode = params["mode"]?.trim().orEmpty().ifEmpty { "wifi_direct" }
            val version = params["v"]?.toIntOrNull() ?: 1
            val role = params["role"]?.trim().orEmpty().ifEmpty { ROLE_RECEIVER }
            if (ip.isEmpty() || token.isEmpty() || port !in DeviceSettings.MIN_PORT..DeviceSettings.MAX_PORT) {
                return null
            }
            return PairingPayload(
                version = version,
                deviceName = name,
                hostIp = ip,
                port = port,
                sessionToken = token,
                transportMode = mode,
                hotspotSsid = params["ssid"]?.takeIf { it.isNotBlank() },
                hotspotPassphrase = params["psk"]?.takeIf { it.isNotBlank() },
                role = role,
                connectionId = params["cid"]?.takeIf { it.isNotBlank() }
            )
        }
    }
}
