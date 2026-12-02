package com.zentora.drop.protocol

import com.zentora.drop.crypto.Sha256Hasher
import com.zentora.drop.model.ActiveTransferProgress
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class TcpTransferClient(
    private val openInputStream: (SelectedFileItem) -> InputStream?
) {
    private val cancelled = AtomicBoolean(false)
    @Volatile
    private var activeSocket: Socket? = null

    fun cancel() {
        cancelled.set(true)
        runCatching { activeSocket?.close() }
    }

    suspend fun sendFiles(
        hostIp: String,
        port: Int,
        sessionToken: String,
        senderDeviceName: String,
        peerDisplayName: String,
        files: List<SelectedFileItem>,
        enableValidatedResume: Boolean,
        onProgress: (ActiveTransferProgress) -> Unit
    ): TransferHistoryEntry = withContext(Dispatchers.IO) {
        cancelled.set(false)
        val sessionId = UUID.randomUUID().toString()
        val totalBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val fileNames = files.map { it.displayName }

        fun emit(
            status: TransferStatus,
            currentFile: String = files.firstOrNull()?.displayName.orEmpty(),
            fileIndex: Int = 0,
            fileBytes: Long = 0L,
            fileTotal: Long = 0L,
            overallBytes: Long = 0L,
            speedBps: Double = 0.0,
            etaSec: Long = -1L,
            resumedBytes: Long = 0L,
            verifiedCount: Int = 0,
            error: String? = null
        ) {
            onProgress(
                ActiveTransferProgress(
                    sessionId = sessionId,
                    direction = TransferDirection.SEND,
                    peerName = peerDisplayName,
                    currentFileName = currentFile,
                    currentFileIndex = fileIndex,
                    totalFiles = files.size,
                    fileBytesTransferred = fileBytes,
                    fileTotalBytes = fileTotal,
                    overallBytesTransferred = overallBytes,
                    overallTotalBytes = totalBytes,
                    speedBytesPerSecond = speedBps,
                    etaSeconds = etaSec,
                    resumedBytes = resumedBytes,
                    status = status,
                    errorMessage = error,
                    verifiedSha256Count = verifiedCount
                )
            )
        }

        val speedTracker = SpeedTracker()
        var overallTransferred = 0L
        var totalResumed = 0L
        var verifiedFiles = 0

        try {
            if (files.isEmpty()) {
                throw IOException("No files selected for transfer.")
            }

            // Step 1: Compute streaming SHA-256 digests for all staged files without loading them in memory.
            emit(TransferStatus.PREPARING, currentFile = "Computing SHA-256 fingerprints...")
            val hashedFiles = files.mapIndexed { idx, item ->
                checkNotCancelled()
                emit(
                    status = TransferStatus.PREPARING,
                    currentFile = "Hashing ${item.displayName}",
                    fileIndex = idx + 1,
                    fileTotal = item.sizeBytes
                )
                val digest = item.sha256?.takeIf { it.length == 64 } ?: openInputStream(item)?.use { input ->
                    Sha256Hasher.computeSha256(input)
                } ?: throw IOException("Unable to read source file: ${item.displayName}")
                item.copy(sha256 = digest)
            }

            // Step 2: Connect TCP socket to receiver.
            checkNotCancelled()
            emit(TransferStatus.CONNECTING, currentFile = "Connecting to $hostIp:$port")
            val socket = Socket()
            activeSocket = socket
            socket.tcpNoDelay = true
            socket.soTimeout = SOCKET_TIMEOUT_MS
            socket.connect(InetSocketAddress(hostIp, port), CONNECT_TIMEOUT_MS)

            socket.use { sock ->
                val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), TransferWireProtocol.CHUNK_SIZE))
                val input = DataInputStream(BufferedInputStream(sock.getInputStream(), TransferWireProtocol.CHUNK_SIZE))

                TransferWireProtocol.writePreamble(output)

                // Step 3: Send OFFER metadata frame and await receiver approval.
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

                val offerJson = JSONObject().apply {
                    put("type", TransferWireProtocol.TYPE_OFFER)
                    put("sessionId", sessionId)
                    put("senderName", senderDeviceName)
                    put("token", sessionToken)
                    put("files", offerFilesJson)
                }
                TransferWireProtocol.writeControlFrame(output, offerJson)
                emit(TransferStatus.AWAITING_APPROVAL, currentFile = "Waiting for $peerDisplayName to approve...")

                // Wait for receiver approval (allow longer timeout for user interaction).
                sock.soTimeout = APPROVAL_TIMEOUT_MS
                val approvalFrame = TransferWireProtocol.readControlFrame(input)
                sock.soTimeout = SOCKET_TIMEOUT_MS

                if (approvalFrame.optString("type") != TransferWireProtocol.TYPE_APPROVAL) {
                    throw IOException("Unexpected response from receiver.")
                }

                val accepted = approvalFrame.optBoolean("accepted", false)
                if (!accepted) {
                    val reason = approvalFrame.optString("reason", "Receiver declined the transfer.")
                    emit(TransferStatus.REJECTED, error = reason)
                    return@withContext TransferHistoryEntry(
                        id = sessionId,
                        timestampEpochMs = System.currentTimeMillis(),
                        direction = TransferDirection.SEND,
                        peerName = peerDisplayName,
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

                // Step 4: Stream each file, validating any offered resume offset against local prefix SHA-256.
                for ((index, item) in hashedFiles.withIndex()) {
                    checkNotCancelled()
                    var validatedOffset = 0L
                    if (enableValidatedResume && resumeMapJson != null && resumeMapJson.has(item.id)) {
                        val candidate = resumeMapJson.optJSONObject(item.id)
                        val candidateOffset = candidate?.optLong("offset", 0L) ?: 0L
                        val candidatePrefixHash = candidate?.optString("prefixSha256", "").orEmpty()
                        if (candidateOffset in 1 until item.sizeBytes && candidatePrefixHash.length == 64) {
                            val localPrefixHash = openInputStream(item)?.use { stream ->
                                Sha256Hasher.computePrefixSha256(stream, candidateOffset)
                            }
                            if (localPrefixHash.equals(candidatePrefixHash, ignoreCase = true)) {
                                validatedOffset = candidateOffset
                                totalResumed += validatedOffset
                            }
                        }
                    }

                    val fileStartFrame = JSONObject().apply {
                        put("type", TransferWireProtocol.TYPE_FILE_START)
                        put("fileId", item.id)
                        put("name", item.displayName)
                        put("size", item.sizeBytes)
                        put("resumeOffset", validatedOffset)
                        put("sha256", item.sha256.orEmpty())
                    }
                    TransferWireProtocol.writeControlFrame(output, fileStartFrame)

                    var fileBytesSent = validatedOffset
                    overallTransferred += validatedOffset

                    var lastEmitNs = 0L
                    openInputStream(item)?.use { rawStream ->
                        skipFully(rawStream, validatedOffset)
                        var remaining = item.sizeBytes - validatedOffset
                        while (remaining > 0L) {
                            checkNotCancelled()
                            val chunkLen = minOf(buffer.size.toLong(), remaining).toInt()
                            val read = rawStream.read(buffer, 0, chunkLen)
                            if (read <= 0) {
                                throw IOException("Unexpected end of file while reading ${item.displayName}")
                            }
                            output.write(buffer, 0, read)
                            remaining -= read
                            fileBytesSent += read
                            overallTransferred += read
                            speedTracker.recordBytes(read)

                            val now = System.nanoTime()
                            if (now - lastEmitNs >= PROGRESS_EMIT_INTERVAL_NS || remaining == 0L) {
                                lastEmitNs = now
                                emit(
                                    status = TransferStatus.TRANSFERRING,
                                    currentFile = item.displayName,
                                    fileIndex = index + 1,
                                    fileBytes = fileBytesSent,
                                    fileTotal = item.sizeBytes,
                                    overallBytes = overallTransferred,
                                    speedBps = speedTracker.currentSpeedBps(),
                                    etaSec = speedTracker.estimateEtaSeconds(totalBytes - overallTransferred),
                                    resumedBytes = totalResumed,
                                    verifiedCount = verifiedFiles
                                )
                            }
                        }
                        output.flush()
                    } ?: throw IOException("Could not open file stream for ${item.displayName}")

                    // Wait for receiver SHA-256 verification ACK.
                    emit(
                        status = TransferStatus.VERIFYING,
                        currentFile = "Verifying SHA-256: ${item.displayName}",
                        fileIndex = index + 1,
                        fileBytes = item.sizeBytes,
                        fileTotal = item.sizeBytes,
                        overallBytes = overallTransferred,
                        speedBps = speedTracker.currentSpeedBps(),
                        etaSec = 0L,
                        resumedBytes = totalResumed,
                        verifiedCount = verifiedFiles
                    )

                    val ackFrame = TransferWireProtocol.readControlFrame(input)
                    if (ackFrame.optString("type") != TransferWireProtocol.TYPE_FILE_ACK) {
                        throw IOException("Missing receiver integrity confirmation for ${item.displayName}")
                    }
                    if (!ackFrame.optBoolean("verified", false)) {
                        val reason = ackFrame.optString("error", "SHA-256 verification mismatch on receiver.")
                        throw IOException(reason)
                    }
                    verifiedFiles++
                }

                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().put("type", TransferWireProtocol.TYPE_SESSION_DONE)
                )

                val avgSpeed = speedTracker.averageSpeedBps()
                emit(
                    status = TransferStatus.COMPLETED,
                    currentFile = "All ${hashedFiles.size} file(s) verified",
                    fileIndex = hashedFiles.size,
                    fileBytes = hashedFiles.last().sizeBytes,
                    fileTotal = hashedFiles.last().sizeBytes,
                    overallBytes = totalBytes,
                    speedBps = avgSpeed,
                    etaSec = 0L,
                    resumedBytes = totalResumed,
                    verifiedCount = verifiedFiles
                )

                TransferHistoryEntry(
                    id = sessionId,
                    timestampEpochMs = System.currentTimeMillis(),
                    direction = TransferDirection.SEND,
                    peerName = peerDisplayName,
                    fileNames = fileNames,
                    fileCount = hashedFiles.size,
                    totalBytes = totalBytes,
                    status = TransferStatus.COMPLETED,
                    sha256Verified = verifiedFiles == hashedFiles.size,
                    savedPaths = emptyList(),
                    averageSpeedBps = avgSpeed
                )
            }
        } catch (ce: CancellationException) {
            emit(
                status = TransferStatus.CANCELLED,
                overallBytes = overallTransferred,
                resumedBytes = totalResumed,
                verifiedCount = verifiedFiles,
                error = "Transfer cancelled."
            )
            TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.SEND,
                peerName = peerDisplayName,
                fileNames = fileNames,
                fileCount = files.size,
                totalBytes = totalBytes,
                status = TransferStatus.CANCELLED,
                sha256Verified = false,
                savedPaths = emptyList(),
                averageSpeedBps = speedTracker.averageSpeedBps(),
                errorMessage = "Cancelled by user"
            )
        } catch (e: Exception) {
            val isCancelled = cancelled.get()
            val status = if (isCancelled) TransferStatus.CANCELLED else TransferStatus.FAILED
            val message = if (isCancelled) "Transfer cancelled." else (e.message ?: "Connection failed.")
            emit(
                status = status,
                overallBytes = overallTransferred,
                resumedBytes = totalResumed,
                verifiedCount = verifiedFiles,
                error = message
            )
            TransferHistoryEntry(
                id = sessionId,
                timestampEpochMs = System.currentTimeMillis(),
                direction = TransferDirection.SEND,
                peerName = peerDisplayName,
                fileNames = fileNames,
                fileCount = files.size,
                totalBytes = totalBytes,
                status = status,
                sha256Verified = false,
                savedPaths = emptyList(),
                averageSpeedBps = speedTracker.averageSpeedBps(),
                errorMessage = message
            )
        } finally {
            activeSocket = null
        }
    }

    private suspend fun checkNotCancelled() {
        currentCoroutineContext().ensureActive()
        if (cancelled.get()) {
            throw CancellationException("Transfer cancelled by user")
        }
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val skipBuf = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                if (read <= 0) throw IOException("Failed to seek source stream to resume offset $bytesToSkip")
                remaining -= read
            }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val APPROVAL_TIMEOUT_MS = 120_000
        private const val PROGRESS_EMIT_INTERVAL_NS = 100_000_000L
    }
}
