package com.zentora.drop.protocol

import com.zentora.drop.crypto.Sha256Hasher
import com.zentora.drop.model.ActiveTransferProgress
import com.zentora.drop.model.IncomingTransferOffer
import com.zentora.drop.model.OfferFileDescriptor
import com.zentora.drop.model.ResumeCheckpoint
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.storage.ResumeRegistryStore
import com.zentora.drop.storage.SafeFileStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class TcpTransferServer(
    private val fileStorage: SafeFileStorage,
    private val resumeStore: ResumeRegistryStore
) {
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var activeClientSocket: Socket? = null
    private var acceptJob: Job? = null
    private val activeCancelled = AtomicBoolean(false)

    val isRunning: Boolean
        get() = serverSocket != null && serverSocket?.isClosed == false

    val boundPort: Int
        get() = serverSocket?.localPort ?: -1

    fun start(
        scope: CoroutineScope,
        port: Int,
        expectedToken: String,
        requireSha256: Boolean,
        enableValidatedResume: Boolean,
        customSafTreeUriProvider: () -> String?,
        onOfferReceived: suspend (IncomingTransferOffer) -> Boolean,
        onProgress: (ActiveTransferProgress) -> Unit,
        onTransferFinished: (TransferHistoryEntry) -> Unit,
        onServerError: (String) -> Unit
    ): Boolean {
        stop()
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
            serverSocket = socket

            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (e: IOException) {
                        if (!socket.isClosed) {
                            onServerError(e.message ?: "Receiver socket interrupted.")
                        }
                        break
                    }
                    activeCancelled.set(false)
                    activeClientSocket = client
                    try {
                        val history = handleClient(
                            socket = client,
                            expectedToken = expectedToken,
                            requireSha256 = requireSha256,
                            enableValidatedResume = enableValidatedResume,
                            customSafTreeUri = customSafTreeUriProvider(),
                            onOfferReceived = onOfferReceived,
                            onProgress = onProgress
                        )
                        if (history != null) {
                            onTransferFinished(history)
                        }
                    } finally {
                        runCatching { client.close() }
                        activeClientSocket = null
                    }
                }
            }
            true
        } catch (e: Exception) {
            onServerError("Failed to bind TCP port $port: ${e.message}")
            false
        }
    }

    fun cancelActiveTransfer() {
        activeCancelled.set(true)
        runCatching { activeClientSocket?.close() }
    }

    fun stop() {
        activeCancelled.set(true)
        runCatching { activeClientSocket?.close() }
        runCatching { serverSocket?.close() }
        acceptJob?.cancel()
        acceptJob = null
        activeClientSocket = null
        serverSocket = null
    }

    private suspend fun handleClient(
        socket: Socket,
        expectedToken: String,
        requireSha256: Boolean,
        enableValidatedResume: Boolean,
        customSafTreeUri: String?,
        onOfferReceived: suspend (IncomingTransferOffer) -> Boolean,
        onProgress: (ActiveTransferProgress) -> Unit
    ): TransferHistoryEntry? {
        socket.tcpNoDelay = true
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val senderAddress = socket.inetAddress?.hostAddress ?: "Peer"
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), TransferWireProtocol.CHUNK_SIZE))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), TransferWireProtocol.CHUNK_SIZE))

        var sessionId = UUID.randomUUID().toString()
        var senderName = senderAddress
        var files: List<OfferFileDescriptor> = emptyList()
        var totalBytes = 0L
        var overallReceived = 0L
        var totalResumed = 0L
        var verifiedCount = 0
        val savedPaths = mutableListOf<String>()
        val speedTracker = SpeedTracker()

        fun emit(
            status: TransferStatus,
            currentFile: String = "",
            fileIndex: Int = 0,
            fileBytes: Long = 0L,
            fileTotal: Long = 0L,
            error: String? = null
        ) {
            onProgress(
                ActiveTransferProgress(
                    sessionId = sessionId,
                    direction = TransferDirection.RECEIVE,
                    peerName = senderName,
                    currentFileName = currentFile,
                    currentFileIndex = fileIndex,
                    totalFiles = files.size,
                    fileBytesTransferred = fileBytes,
                    fileTotalBytes = fileTotal,
                    overallBytesTransferred = overallReceived,
                    overallTotalBytes = totalBytes,
                    speedBytesPerSecond = speedTracker.currentSpeedBps(),
                    etaSeconds = speedTracker.estimateEtaSeconds(totalBytes - overallReceived),
                    resumedBytes = totalResumed,
                    status = status,
                    errorMessage = error,
                    verifiedSha256Count = verifiedCount
                )
            )
        }

        try {
            TransferWireProtocol.readAndValidatePreamble(input)
            val offerFrame = TransferWireProtocol.readControlFrame(input)
            if (offerFrame.optString("type") != TransferWireProtocol.TYPE_OFFER) {
                throw IOException("Expected transfer offer header.")
            }

            val incomingToken = offerFrame.optString("token", "")
            if (expectedToken.isNotBlank() && incomingToken != expectedToken) {
                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_APPROVAL)
                        put("accepted", false)
                        put("reason", "Invalid pairing token.")
                    }
                )
                return null
            }

            sessionId = offerFrame.optString("sessionId").ifBlank { sessionId }
            senderName = offerFrame.optString("senderName").ifBlank { senderAddress }
            val filesArray = offerFrame.optJSONArray("files") ?: throw IOException("Offer contains no files.")
            files = buildList {
                for (i in 0 until filesArray.length()) {
                    val obj = filesArray.getJSONObject(i)
                    val safeName = SafeFileStorage.sanitizeFileName(obj.optString("name", "file_$i"))
                    val size = obj.optLong("size", 0L).coerceAtLeast(0L)
                    add(
                        OfferFileDescriptor(
                            fileId = obj.optString("fileId", "f_$i"),
                            name = safeName,
                            sizeBytes = size,
                            mimeType = obj.optString("mimeType", "application/octet-stream"),
                            sha256 = obj.optString("sha256", "")
                        )
                    )
                }
            }
            if (files.isEmpty()) {
                throw IOException("Transfer offer is empty.")
            }
            totalBytes = files.sumOf { it.sizeBytes }

            val offer = IncomingTransferOffer(
                sessionId = sessionId,
                senderName = senderName,
                senderAddress = senderAddress,
                files = files,
                totalBytes = totalBytes
            )

            emit(TransferStatus.AWAITING_APPROVAL, currentFile = "Incoming request from $senderName")
            val accepted = onOfferReceived(offer)

            if (!accepted) {
                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_APPROVAL)
                        put("accepted", false)
                        put("reason", "Declined by receiver.")
                    }
                )
                emit(TransferStatus.REJECTED, error = "Declined by receiver.")
                return TransferHistoryEntry(
                    id = sessionId,
                    timestampEpochMs = System.currentTimeMillis(),
                    direction = TransferDirection.RECEIVE,
                    peerName = senderName,
                    fileNames = files.map { it.name },
                    fileCount = files.size,
                    totalBytes = totalBytes,
                    status = TransferStatus.REJECTED,
                    sha256Verified = false,
                    savedPaths = emptyList(),
                    averageSpeedBps = 0.0,
                    errorMessage = "Declined by receiver"
                )
            }

            // Build validated resume metadata map for any matching partial .zpart files.
            val resumeOffsetsJson = JSONObject()
            if (enableValidatedResume) {
                for (fileDesc in files) {
                    if (fileDesc.sha256.length == 64 && fileDesc.sizeBytes > 0L) {
                        val cp = resumeStore.findValidCheckpoint(fileDesc.sha256, fileDesc.sizeBytes)
                        if (cp != null && cp.bytesWritten in 1 until fileDesc.sizeBytes) {
                            val partFile = java.io.File(cp.partFilePath)
                            val recomputedPrefix = Sha256Hasher.computePrefixSha256(partFile, cp.bytesWritten)
                            resumeOffsetsJson.put(
                                fileDesc.fileId,
                                JSONObject().apply {
                                    put("offset", cp.bytesWritten)
                                    put("prefixSha256", recomputedPrefix)
                                }
                            )
                        }
                    }
                }
            }

            TransferWireProtocol.writeControlFrame(
                output,
                JSONObject().apply {
                    put("type", TransferWireProtocol.TYPE_APPROVAL)
                    put("accepted", true)
                    put("resumeOffsets", resumeOffsetsJson)
                }
            )

            val buffer = ByteArray(TransferWireProtocol.CHUNK_SIZE)
            val descriptorById = files.associateBy { it.fileId }

            for (index in files.indices) {
                checkNotCancelled()
                val startFrame = TransferWireProtocol.readControlFrame(input)
                if (startFrame.optString("type") != TransferWireProtocol.TYPE_FILE_START) {
                    throw IOException("Expected FILE_START frame.")
                }

                val fileId = startFrame.optString("fileId")
                val descriptor = descriptorById[fileId] ?: files[index]
                val expectedSize = startFrame.optLong("size", descriptor.sizeBytes)
                val expectedSha = startFrame.optString("sha256", descriptor.sha256)
                val agreedOffset = startFrame.optLong("resumeOffset", 0L).coerceIn(0L, expectedSize)

                val partFile = fileStorage.getPartFile(expectedSha.ifBlank { "${sessionId}_$index" })
                val appendMode = agreedOffset > 0L && partFile.exists() && partFile.length() == agreedOffset
                val actualStartOffset = if (appendMode) agreedOffset else 0L
                if (!appendMode && partFile.exists()) {
                    partFile.delete()
                }
                totalResumed += actualStartOffset

                var fileWritten = actualStartOffset
                overallReceived += actualStartOffset
                var remaining = expectedSize - actualStartOffset
                var lastEmitNs = 0L
                var bytesSinceCheckpoint = 0L

                FileOutputStream(partFile, appendMode).use { fos ->
                    try {
                        while (remaining > 0L) {
                            checkNotCancelled()
                            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read <= 0) {
                                throw IOException("Connection closed before completing ${descriptor.name}")
                            }
                            fos.write(buffer, 0, read)
                            remaining -= read
                            fileWritten += read
                            overallReceived += read
                            bytesSinceCheckpoint += read
                            speedTracker.recordBytes(read)

                            if (enableValidatedResume && expectedSha.length == 64 &&
                                bytesSinceCheckpoint >= CHECKPOINT_FLUSH_BYTES
                            ) {
                                fos.flush()
                                bytesSinceCheckpoint = 0L
                                resumeStore.saveCheckpoint(
                                    ResumeCheckpoint(
                                        expectedSha256 = expectedSha,
                                        expectedSize = expectedSize,
                                        originalName = descriptor.name,
                                        partFilePath = partFile.absolutePath,
                                        bytesWritten = fileWritten,
                                        prefixSha256 = "",
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }

                            val now = System.nanoTime()
                            if (now - lastEmitNs >= PROGRESS_EMIT_INTERVAL_NS || remaining == 0L) {
                                lastEmitNs = now
                                emit(
                                    status = TransferStatus.TRANSFERRING,
                                    currentFile = descriptor.name,
                                    fileIndex = index + 1,
                                    fileBytes = fileWritten,
                                    fileTotal = expectedSize
                                )
                            }
                        }
                        fos.flush()
                    } catch (streamEx: Exception) {
                        // Persist validated resume metadata so next connection can resume cleanly.
                        fos.flush()
                        if (enableValidatedResume && expectedSha.length == 64 && fileWritten in 1 until expectedSize) {
                            runCatching {
                                val prefixHash = Sha256Hasher.computePrefixSha256(partFile, fileWritten)
                                resumeStore.saveCheckpoint(
                                    ResumeCheckpoint(
                                        expectedSha256 = expectedSha,
                                        expectedSize = expectedSize,
                                        originalName = descriptor.name,
                                        partFilePath = partFile.absolutePath,
                                        bytesWritten = fileWritten,
                                        prefixSha256 = prefixHash,
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                        throw streamEx
                    }
                }

                // Verify full SHA-256 digest before promoting out of staging!
                emit(
                    status = TransferStatus.VERIFYING,
                    currentFile = "Verifying SHA-256: ${descriptor.name}",
                    fileIndex = index + 1,
                    fileBytes = expectedSize,
                    fileTotal = expectedSize
                )

                val actualSha = Sha256Hasher.computeSha256(partFile)
                val shaValid = if (requireSha256 && expectedSha.length == 64) {
                    actualSha.equals(expectedSha, ignoreCase = true)
                } else {
                    true
                }

                if (!shaValid) {
                    partFile.delete()
                    resumeStore.removeCheckpoint(expectedSha, expectedSize)
                    val err = "SHA-256 integrity mismatch for ${descriptor.name}"
                    TransferWireProtocol.writeControlFrame(
                        output,
                        JSONObject().apply {
                            put("type", TransferWireProtocol.TYPE_FILE_ACK)
                            put("fileId", descriptor.fileId)
                            put("verified", false)
                            put("actualSha256", actualSha)
                            put("error", err)
                        }
                    )
                    throw IOException(err)
                }

                val savedPath = fileStorage.promoteVerifiedFile(
                    verifiedPartFile = partFile,
                    originalName = descriptor.name,
                    mimeType = descriptor.mimeType,
                    customSafTreeUri = customSafTreeUri
                )
                savedPaths.add(savedPath)
                if (expectedSha.length == 64) {
                    resumeStore.removeCheckpoint(expectedSha, expectedSize)
                }
                verifiedCount++

                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_FILE_ACK)
                        put("fileId", descriptor.fileId)
                        put("verified", true)
                        put("actualSha256", actualSha)
                    }
                )
            }

            // Read optional SESSION_DONE control frame cleanly.
            runCatching { TransferWireProtocol.readControlFrame(input) }

            val avgSpeed = speedTracker.averageSpeedBps()
            emit(
                status = TransferStatus.COMPLETED,
                currentFile = "Received ${files.size} verified file(s)",
                fileIndex = files.size,
                fileBytes = files.last().sizeBytes,
                fileTotal = files.last().sizeBytes
            )

            return TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.RECEIVE,
                peerName = senderName,
                fileNames = files.map { it.name },
                fileCount = files.size,
                totalBytes = totalBytes,
                status = TransferStatus.COMPLETED,
                sha256Verified = verifiedCount == files.size,
                savedPaths = savedPaths,
                averageSpeedBps = avgSpeed
            )
        } catch (ce: CancellationException) {
            emit(status = TransferStatus.CANCELLED, error = "Transfer cancelled.")
            return TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.RECEIVE,
                peerName = senderName,
                fileNames = files.map { it.name },
                fileCount = files.size,
                totalBytes = totalBytes,
                status = TransferStatus.CANCELLED,
                sha256Verified = false,
                savedPaths = savedPaths,
                averageSpeedBps = speedTracker.averageSpeedBps(),
                errorMessage = "Cancelled"
            )
        } catch (e: Exception) {
            val isCancelled = activeCancelled.get()
            val status = if (isCancelled) TransferStatus.CANCELLED else TransferStatus.FAILED
            val message = if (isCancelled) "Transfer cancelled." else (e.message ?: "Receive failed.")
            emit(status = status, error = message)
            return if (files.isNotEmpty()) {
                TransferHistoryEntry(
                    id = sessionId,
                    timestampEpochMs = System.currentTimeMillis(),
                    direction = TransferDirection.RECEIVE,
                    peerName = senderName,
                    fileNames = files.map { it.name },
                    fileCount = files.size,
                    totalBytes = totalBytes,
                    status = status,
                    sha256Verified = false,
                    savedPaths = savedPaths,
                    averageSpeedBps = speedTracker.averageSpeedBps(),
                    errorMessage = message
                )
            } else {
                null
            }
        }
    }

    private fun checkNotCancelled() {
        if (activeCancelled.get()) {
            throw CancellationException("Transfer cancelled")
        }
    }

    companion object {
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val PROGRESS_EMIT_INTERVAL_NS = 100_000_000L
        private const val CHECKPOINT_FLUSH_BYTES = 1024L * 1024L // 1 MB checkpoint cadence
    }
}
