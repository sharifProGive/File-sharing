package com.zentora.drop.protocol

import com.zentora.drop.crypto.Sha256Hasher
import com.zentora.drop.model.ActiveTransferProgress
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hosts a temporary local TCP endpoint for the Send Connection QR screen ("Waiting for receiver").
 * When a receiver scans the Sender's QR code and connects, this server sends the OFFER frame,
 * awaits explicit receiver approval + validated resume offsets, streams every file in 64 KB chunks,
 * and waits for SHA-256 verification ACKs.
 */
class SenderHostingServer(
    private val openInputStream: (SelectedFileItem) -> InputStream?
) {
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var activeReceiverSocket: Socket? = null
    private var hostJob: Job? = null
    private val cancelled = AtomicBoolean(false)

    val isHosting: Boolean
        get() = serverSocket != null && serverSocket?.isClosed == false

    val boundPort: Int
        get() = serverSocket?.localPort ?: -1

    fun startHosting(
        scope: CoroutineScope,
        port: Int,
        sessionToken: String,
        senderDeviceName: String,
        files: List<SelectedFileItem>,
        enableValidatedResume: Boolean,
        onReceiverConnected: (String) -> Unit,
        onProgress: (ActiveTransferProgress) -> Unit,
        onFinished: (TransferHistoryEntry) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        stop()
        cancelled.set(false)
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
            serverSocket = socket

            hostJob = scope.launch(Dispatchers.IO) {
                try {
                    while (isActive && !socket.isClosed) {
                        val receiver = try {
                            socket.accept()
                        } catch (e: IOException) {
                            if (!socket.isClosed && !cancelled.get()) {
                                onError(e.message ?: "Hosting socket interrupted.")
                            }
                            break
                        }
                        activeReceiverSocket = receiver
                        val peerAddr = receiver.inetAddress?.hostAddress ?: "Receiver"
                        onReceiverConnected(peerAddr)
                        val entry = serveReceiver(
                            socket = receiver,
                            expectedToken = sessionToken,
                            senderDeviceName = senderDeviceName,
                            files = files,
                            enableValidatedResume = enableValidatedResume,
                            onProgress = onProgress
                        )
                        runCatching { receiver.close() }
                        activeReceiverSocket = null
                        if (entry != null) {
                            onFinished(entry)
                            if (entry.status == TransferStatus.COMPLETED || entry.status == TransferStatus.CANCELLED) {
                                break
                            }
                        }
                    }
                } finally {
                    runCatching { socket.close() }
                    serverSocket = null
                }
            }
            true
        } catch (e: Exception) {
            onError("Could not start sender QR session on port $port: ${e.message}")
            false
        }
    }

    fun cancelActive() {
        cancelled.set(true)
        runCatching { activeReceiverSocket?.close() }
    }

    fun stop() {
        cancelled.set(true)
        runCatching { activeReceiverSocket?.close() }
        runCatching { serverSocket?.close() }
        hostJob?.cancel()
        hostJob = null
        activeReceiverSocket = null
        serverSocket = null
    }

    private fun serveReceiver(
        socket: Socket,
        expectedToken: String,
        senderDeviceName: String,
        files: List<SelectedFileItem>,
        enableValidatedResume: Boolean,
        onProgress: (ActiveTransferProgress) -> Unit
    ): TransferHistoryEntry? {
        socket.tcpNoDelay = true
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val sessionId = UUID.randomUUID().toString()
        val totalBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val fileNames = files.map { it.displayName }
        var peerName = socket.inetAddress?.hostAddress ?: "Receiver"
        val speedTracker = SpeedTracker()
        var overallTransferred = 0L
        var totalResumed = 0L
        var verifiedFiles = 0

        fun emit(
            status: TransferStatus,
            currentFile: String = files.firstOrNull()?.displayName.orEmpty(),
            fileIndex: Int = 0,
            fileBytes: Long = 0L,
            fileTotal: Long = 0L,
            error: String? = null
        ) {
            onProgress(
                ActiveTransferProgress(
                    sessionId = sessionId,
                    direction = TransferDirection.SEND,
                    peerName = peerName,
                    currentFileName = currentFile,
                    currentFileIndex = fileIndex,
                    totalFiles = files.size,
                    fileBytesTransferred = fileBytes,
                    fileTotalBytes = fileTotal,
                    overallBytesTransferred = overallTransferred,
                    overallTotalBytes = totalBytes,
                    speedBytesPerSecond = speedTracker.currentSpeedBps(),
                    etaSeconds = speedTracker.estimateEtaSeconds(totalBytes - overallTransferred),
                    resumedBytes = totalResumed,
                    status = status,
                    errorMessage = error,
                    verifiedSha256Count = verifiedFiles
                )
            )
        }

        try {
            val input = DataInputStream(BufferedInputStream(socket.getInputStream(), TransferWireProtocol.CHUNK_SIZE))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), TransferWireProtocol.CHUNK_SIZE))

            TransferWireProtocol.readAndValidatePreamble(input)
            val helloFrame = TransferWireProtocol.readControlFrame(input)
            if (helloFrame.optString("type") != "PULL_HELLO") {
                throw IOException("Unexpected receiver handshake.")
            }
            val token = helloFrame.optString("token", "")
            if (expectedToken.isNotBlank() && token != expectedToken) {
                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_CANCEL)
                        put("reason", "Invalid pairing token.")
                    }
                )
                return null
            }
            peerName = helloFrame.optString("receiverName").ifBlank { peerName }

            emit(TransferStatus.PREPARING, currentFile = "Computing SHA-256 fingerprints...")
            val hashedFiles = files.mapIndexed { idx, item ->
                checkNotCancelled()
                emit(TransferStatus.PREPARING, currentFile = "Hashing ${item.displayName}", fileIndex = idx + 1, fileTotal = item.sizeBytes)
                val digest = item.sha256?.takeIf { it.length == 64 } ?: openInputStream(item)?.use { stream ->
                    Sha256Hasher.computeSha256(stream)
                } ?: throw IOException("Unable to read ${item.displayName}")
                item.copy(sha256 = digest)
            }

            val offerFilesJson = JSONArray()
            for (item in hashedFiles) {
                offerFilesJson.put(
                    JSONObject().apply {
                        put("fileId", item.id)
                        put("name", item.displayName)
                        put("size", item.sizeBytes)
                        put("mimeType", item.mimeType)
                        put("sha256", item.sha256.orEmpty())
                    }
                )
            }
            TransferWireProtocol.writeControlFrame(
                output,
                JSONObject().apply {
                    put("type", TransferWireProtocol.TYPE_OFFER)
                    put("sessionId", sessionId)
                    put("senderName", senderDeviceName)
                    put("token", expectedToken)
                    put("files", offerFilesJson)
                }
            )

            emit(TransferStatus.AWAITING_APPROVAL, currentFile = "Waiting for $peerName to accept...")
            socket.soTimeout = APPROVAL_TIMEOUT_MS
            val approvalFrame = TransferWireProtocol.readControlFrame(input)
            socket.soTimeout = SOCKET_TIMEOUT_MS

            if (approvalFrame.optString("type") != TransferWireProtocol.TYPE_APPROVAL || !approvalFrame.optBoolean("accepted", false)) {
                val reason = approvalFrame.optString("reason", "Receiver declined the transfer.")
                emit(TransferStatus.REJECTED, error = reason)
                return TransferHistoryEntry(
                    id = sessionId,
                    timestampEpochMs = System.currentTimeMillis(),
                    direction = TransferDirection.SEND,
                    peerName = peerName,
                    fileNames = fileNames,
                    fileCount = files.size,
                    totalBytes = totalBytes,
                    status = TransferStatus.REJECTED,
                    sha256Verified = false,
                    savedPaths = emptyList(),
                    averageSpeedBps = 0.0,
                    errorMessage = reason
                )
            }

            val resumeMapJson = approvalFrame.optJSONObject("resumeOffsets")
            val buffer = ByteArray(TransferWireProtocol.CHUNK_SIZE)

            for ((index, item) in hashedFiles.withIndex()) {
                checkNotCancelled()
                var validatedOffset = 0L
                if (enableValidatedResume && resumeMapJson != null && resumeMapJson.has(item.id)) {
                    val candidate = resumeMapJson.optJSONObject(item.id)
                    val offset = candidate?.optLong("offset", 0L) ?: 0L
                    val prefixSha = candidate?.optString("prefixSha256", "").orEmpty()
                    if (offset in 1 until item.sizeBytes && prefixSha.length == 64) {
                        val localPrefix = openInputStream(item)?.use { Sha256Hasher.computePrefixSha256(it, offset) }
                        if (localPrefix.equals(prefixSha, ignoreCase = true)) {
                            validatedOffset = offset
                            totalResumed += offset
                        }
                    }
                }

                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_FILE_START)
                        put("fileId", item.id)
                        put("name", item.displayName)
                        put("size", item.sizeBytes)
                        put("resumeOffset", validatedOffset)
                        put("sha256", item.sha256.orEmpty())
                    }
                )

                var fileSent = validatedOffset
                overallTransferred += validatedOffset
                var lastEmitNs = 0L
                openInputStream(item)?.use { raw ->
                    skipFully(raw, validatedOffset)
                    var remaining = item.sizeBytes - validatedOffset
                    while (remaining > 0L) {
                        checkNotCancelled()
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = raw.read(buffer, 0, toRead)
                        if (read <= 0) throw IOException("Unexpected EOF while reading ${item.displayName}")
                        output.write(buffer, 0, read)
                        remaining -= read
                        fileSent += read
                        overallTransferred += read
                        speedTracker.recordBytes(read)

                        val now = System.nanoTime()
                        if (now - lastEmitNs >= PROGRESS_EMIT_INTERVAL_NS || remaining == 0L) {
                            lastEmitNs = now
                            emit(
                                status = TransferStatus.TRANSFERRING,
                                currentFile = item.displayName,
                                fileIndex = index + 1,
                                fileBytes = fileSent,
                                fileTotal = item.sizeBytes
                            )
                        }
                    }
                    output.flush()
                } ?: throw IOException("Cannot read ${item.displayName}")

                emit(
                    status = TransferStatus.VERIFYING,
                    currentFile = "Verifying SHA-256: ${item.displayName}",
                    fileIndex = index + 1,
                    fileBytes = item.sizeBytes,
                    fileTotal = item.sizeBytes
                )
                val ack = TransferWireProtocol.readControlFrame(input)
                if (ack.optString("type") != TransferWireProtocol.TYPE_FILE_ACK || !ack.optBoolean("verified", false)) {
                    throw IOException(ack.optString("error", "SHA-256 verification failed on receiver"))
                }
                verifiedFiles++
            }

            TransferWireProtocol.writeControlFrame(output, JSONObject().put("type", TransferWireProtocol.TYPE_SESSION_DONE))
            val avgSpeed = speedTracker.averageSpeedBps()
            emit(
                status = TransferStatus.COMPLETED,
                currentFile = "Sent ${hashedFiles.size} verified file(s)",
                fileIndex = hashedFiles.size,
                fileBytes = hashedFiles.last().sizeBytes,
                fileTotal = hashedFiles.last().sizeBytes
            )
            return TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.SEND,
                peerName = peerName,
                fileNames = fileNames,
                fileCount = hashedFiles.size,
                totalBytes = totalBytes,
                status = TransferStatus.COMPLETED,
                sha256Verified = verifiedFiles == hashedFiles.size,
                savedPaths = emptyList(),
                averageSpeedBps = avgSpeed
            )
        } catch (ce: CancellationException) {
            emit(status = TransferStatus.CANCELLED, error = "Transfer cancelled.")
            return TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.SEND,
                peerName = peerName,
                fileNames = fileNames,
                fileCount = files.size,
                totalBytes = totalBytes,
                status = TransferStatus.CANCELLED,
                sha256Verified = false,
                savedPaths = emptyList(),
                averageSpeedBps = speedTracker.averageSpeedBps(),
                errorMessage = "Cancelled"
            )
        } catch (e: Exception) {
            val isCancelled = cancelled.get()
            val status = if (isCancelled) TransferStatus.CANCELLED else TransferStatus.FAILED
            val msg = if (isCancelled) "Transfer cancelled." else (e.message ?: "Transfer failed.")
            emit(status = status, error = msg)
            return TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.SEND,
                peerName = peerName,
                fileNames = fileNames,
                fileCount = files.size,
                totalBytes = totalBytes,
                status = status,
                sha256Verified = false,
                savedPaths = emptyList(),
                averageSpeedBps = speedTracker.averageSpeedBps(),
                errorMessage = msg
            )
        }
    }

    private fun checkNotCancelled() {
        if (cancelled.get()) throw CancellationException("Cancelled")
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val buf = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) remaining -= skipped
            else {
                val read = stream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) throw IOException("Failed to seek stream to offset $bytesToSkip")
                remaining -= read
            }
        }
    }

    companion object {
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val APPROVAL_TIMEOUT_MS = 120_000
        private const val PROGRESS_EMIT_INTERVAL_NS = 100_000_000L
    }
}
