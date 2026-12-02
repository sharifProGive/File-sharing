package com.zentora.drop.crypto

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

object Sha256Hasher {
    private const val BUFFER_SIZE = 64 * 1024

    fun computeSha256(file: File): String {
        FileInputStream(file).use { input ->
            return computeSha256(input)
        }
    }

    fun computeSha256(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = inputStream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHexString()
    }

    fun computePrefixSha256(file: File, byteCount: Long): String {
        FileInputStream(file).use { input ->
            return computePrefixSha256(input, byteCount)
        }
    }

    fun computePrefixSha256(inputStream: InputStream, byteCount: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = byteCount.coerceAtLeast(0L)
        while (remaining > 0L) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = inputStream.read(buffer, 0, toRead)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
        return digest.digest().toHexString()
    }

    fun ByteArray.toHexString(): String {
        val sb = StringBuilder(size * 2)
        for (byte in this) {
            val unsigned = byte.toInt() and 0xFF
            sb.append(HEX_CHARS[unsigned ushr 4])
            sb.append(HEX_CHARS[unsigned and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX_CHARS = "0123456789abcdef"
}

object TransferFormatters {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < units.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return if (unitIdx == 0) {
            String.format(Locale.US, "%d %s", bytes, units[unitIdx])
        } else {
            String.format(Locale.US, "%.2f %s", value, units[unitIdx])
        }
    }

    fun formatSpeed(bytesPerSecond: Double): String {
        if (bytesPerSecond <= 0.0 || bytesPerSecond.isNaN() || bytesPerSecond.isInfinite()) {
            return "0 B/s"
        }
        return "${formatBytes(bytesPerSecond.toLong())}/s"
    }

    fun formatEta(etaSeconds: Long): String {
        if (etaSeconds < 0L) return "--"
        if (etaSeconds < 60L) return "${etaSeconds}s"
        val minutes = etaSeconds / 60L
        val seconds = etaSeconds % 60L
        if (minutes < 60L) return "${minutes}m ${seconds}s"
        val hours = minutes / 60L
        val remMin = minutes % 60L
        return "${hours}h ${remMin}m"
    }
}
