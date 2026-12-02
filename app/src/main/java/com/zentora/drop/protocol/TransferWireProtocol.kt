package com.zentora.drop.protocol

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

object TransferWireProtocol {
    const val MAGIC = 0x5A445250 // "ZDRP"
    const val PROTOCOL_VERSION = 1
    const val CHUNK_SIZE = 64 * 1024
    const val MAX_CONTROL_FRAME_BYTES = 1024 * 1024 // 1 MB safety cap

    const val TYPE_OFFER = "OFFER"
    const val TYPE_APPROVAL = "APPROVAL"
    const val TYPE_FILE_START = "FILE_START"
    const val TYPE_FILE_ACK = "FILE_ACK"
    const val TYPE_SESSION_DONE = "SESSION_DONE"
    const val TYPE_CANCEL = "CANCEL"

    fun writePreamble(output: DataOutputStream) {
        output.writeInt(MAGIC)
        output.writeInt(PROTOCOL_VERSION)
        output.flush()
    }

    fun readAndValidatePreamble(input: DataInputStream) {
        val magic = input.readInt()
        if (magic != MAGIC) {
            throw IOException("Invalid Zentora Drop protocol header")
        }
        val version = input.readInt()
        if (version != PROTOCOL_VERSION) {
            throw IOException("Unsupported protocol version: $version")
        }
    }

    fun writeControlFrame(output: DataOutputStream, payload: JSONObject) {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_CONTROL_FRAME_BYTES) {
            throw IOException("Control frame exceeds maximum size")
        }
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    fun readControlFrame(input: DataInputStream): JSONObject {
        val length = input.readInt()
        if (length <= 0 || length > MAX_CONTROL_FRAME_BYTES) {
            throw IOException("Corrupt control frame length: $length")
        }
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return JSONObject(String(bytes, Charsets.UTF_8))
    }
}

class SpeedTracker {
    private var startTimeNs: Long = System.nanoTime()
    private var lastSampleNs: Long = startTimeNs
    private var bytesSinceLastSample: Long = 0L
    private var smoothedSpeedBps: Double = 0.0
    private var totalSessionBytes: Long = 0L

    fun recordBytes(count: Int) {
        if (count <= 0) return
        bytesSinceLastSample += count
        totalSessionBytes += count
        val now = System.nanoTime()
        val elapsedNs = now - lastSampleNs
        if (elapsedNs >= 250_000_000L) {
            val instantBps = bytesSinceLastSample.toDouble() / (elapsedNs / 1_000_000_000.0)
            smoothedSpeedBps = if (smoothedSpeedBps <= 0.0) {
                instantBps
            } else {
                smoothedSpeedBps * 0.65 + instantBps * 0.35
            }
            bytesSinceLastSample = 0L
            lastSampleNs = now
        }
    }

    fun currentSpeedBps(): Double {
        if (smoothedSpeedBps > 0.0) return smoothedSpeedBps
        val elapsedSec = (System.nanoTime() - startTimeNs) / 1_000_000_000.0
        return if (elapsedSec > 0.05) totalSessionBytes.toDouble() / elapsedSec else 0.0
    }

    fun averageSpeedBps(): Double {
        val elapsedSec = (System.nanoTime() - startTimeNs) / 1_000_000_000.0
        return if (elapsedSec > 0.01) totalSessionBytes.toDouble() / elapsedSec else 0.0
    }

    fun estimateEtaSeconds(remainingBytes: Long): Long {
        val speed = currentSpeedBps()
        if (speed <= 1.0 || remainingBytes <= 0L) return -1L
        return (remainingBytes.toDouble() / speed).toLong().coerceAtLeast(1L)
    }
}
