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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connects to a SenderHostingServer (scanned via Sender QR on the Receive screen),
 * presents the incoming offer for explicit user approval, validates resume checkpoints,
 * streams files to staging, verifies SHA-256, and promotes to safe local storage.
 */
class ReceiverPullClient(
    private val fileStorage: SafeFileStorage,
    private val resumeStore: ResumeRegistryStore
) {
    private val cancelled = AtomicBoolean(false)
    @Volatile
    private var activeSocket: Socket? = null

    fun cancel() {
        cancelled.set(true)
        runCatching { activeSocket?.close() }
    }

    suspend fun connectAndReceive(
        hostIp: String,
        port: Int,
        sessionToken: String,
        receiverDeviceName: String,
        requireSha256: Boolean,
        enableValidatedResume: Boolean,
        customSafTreeUri: String?,
        onOfferReceived: suspend (IncomingTransferOffer) -> Boolean,
        onProgress: (ActiveTransferProgress) -> Unit
    ): TransferHistoryEntry = withContext(Dispatchers.IO) {
        cancelled.set(false)
        var sessionId = UUID.randomUUID().toString()
        var senderName = hostIp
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
            emit(TransferStatus.CONNECTING, currentFile = "Connecting to sender $hostIp:$port...")
            val socket = Socket()
            activeSocket = socket
            socket.tcpNoDelay = true
            socket.soTimeout = SOCKET_TIMEOUT_MS
            socket.connect(InetSocketAddress(hostIp, port), CONNECT_TIMEOUT_MS)

            socket.use { sock ->
                val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), TransferWireProtocol.CHUNK_SIZE))
                val input = DataInputStream(BufferedInputStream(sock.getInputStream(), TransferWireProtocol.CHUNK_SIZE))

                TransferWireProtocol.writePreamble(output)
                TransferWireProtocol.writeControlFrame(
                    output,
                    JSONObject().apply {
                        put("type", "PULL_HELLO")
                        put("token", sessionToken)
                        put("receiverName", receiverDeviceName)
                    }
                )

                val offerFrame = TransferWireProtocol.readControlFrame(input)
                if (offerFrame.optString("type") == TransferWireProtocol.TYPE_CANCEL) {
                    throw IOException(offerFrame.optString("reason", "Pairing rejected by sender."))
                }
                if (offerFrame.optString("type") != TransferWireProtocol.TYPE_OFFER) {
                    throw IOException("Expected sender file offer.")
                }

                sessionId = offerFrame.optString("sessionId").ifBlank { sessionId }
                senderName = offerFrame.optString("senderName").ifBlank { hostIp }
                val filesArray = offerFrame.optJSONArray("files") ?: throw IOException("Empty offer.")
                files = buildList {
                    for (i in 0 until filesArray.length()) {
                        val obj = filesArray.getJSONObject(i)
                        add(
                            OfferFileDescriptor(
                                fileId = obj.optString("fileId", "f_$i"),
                                name = SafeFileStorage.sanitizeFileName(obj.optString("name", "file_$i")),
                                sizeBytes = obj.optLong("size", 0L).coerceAtLeast(0L),
                                mimeType = obj.optString("mimeType", "application/octet-stream"),
                                sha256 = obj.optString("sha256", "")
                            )
                        )
                    }
                }
                totalBytes = files.sumOf { it.sizeBytes }

                emit(TransferStatus.AWAITING_APPROVAL, currentFile = "Confirm transfer from $senderName")
                val accepted = onOfferReceived(
                    IncomingTransferOffer(
                        sessionId = sessionId,
                        senderName = senderName,
                        senderAddress = hostIp,
                        files = files,
                        totalBytes = totalBytes
                    )
                )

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
                    return@withContext TransferHistoryEntry(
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

                val resumeOffsetsJson = JSONObject()
                if (enableValidatedResume) {
                    for (desc in files) {
                        if (desc.sha256.length == 64 && desc.sizeBytes > 0L) {
                            val cp = resumeStore.findValidCheckpoint(desc.sha256, desc.sizeBytes)
                            if (cp != null && cp.bytesWritten in 1 until desc.sizeBytes) {
                                val prefixHash = Sha256Hasher.computePrefixSha256(File(cp.partFilePath), cp.bytesWritten)
                                resumeOffsetsJson.put(
                                    desc.fileId,
                                    JSONObject().apply {
                                        put("offset", cp.bytesWritten)
                                        put("prefixSha256", prefixHash)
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
                val byId = files.associateBy { it.fileId }

                for (index in files.indices) {
                    checkNotCancelled()
                    val startFrame = TransferWireProtocol.readControlFrame(input)
                    if (startFrame.optString("type") != TransferWireProtocol.TYPE_FILE_START) {
                        throw IOException("Expected FILE_START header.")
                    }
                    val desc = byId[startFrame.optString("fileId")] ?: files[index]
                    val expectedSize = startFrame.optLong("size", desc.sizeBytes)
                    val expectedSha = startFrame.optString("sha256", desc.sha256)
                    val agreedOffset = startFrame.optLong("resumeOffset", 0L).coerceIn(0L, expectedSize)

                    val partFile = fileStorage.getPartFile(expectedSha.ifBlank { "${sessionId}_$index" })
                    val appendMode = agreedOffset > 0L && partFile.exists() && partFile.length() == agreedOffset
                    val startOffset = if (appendMode) agreedOffset else 0L
                    if (!appendMode && partFile.exists()) partFile.delete()
                    totalResumed += startOffset

                    var written = startOffset
                    overallReceived += startOffset
                    var remaining = expectedSize - startOffset
                    var lastEmitNs = 0L

                    FileOutputStream(partFile, appendMode).use { fos ->
                        try {
                            while (remaining > 0L) {
                                checkNotCancelled()
                                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val read = input.read(buffer, 0, toRead)
                                if (read <= 0) throw IOException("Stream closed prematurely on ${desc.name}")
                                fos.write(buffer, 0, read)
                                remaining -= read
                                written += read
                                overallReceived += read
                                speedTracker.recordBytes(read)

                                val now = System.nanoTime()
                                if (now - lastEmitNs >= PROGRESS_EMIT_INTERVAL_NS || remaining == 0L) {
                                    lastEmitNs = now
                                    emit(
                                        status = TransferStatus.TRANSFERRING,
                                        currentFile = desc.name,
                                        fileIndex = index + 1,
                                        fileBytes = written,
                                        fileTotal = expectedSize
                                    )
                                }
                            }
                            fos.flush()
                        } catch (ex: Exception) {
                            fos.flush()
                            if (enableValidatedResume && expectedSha.length == 64 && written in 1 until expectedSize) {
                                runCatching {
                                    resumeStore.saveCheckpoint(
                                        ResumeCheckpoint(
                                            expectedSha256 = expectedSha,
                                            expectedSize = expectedSize,
                                            originalName = desc.name,
                                            partFilePath = partFile.absolutePath,
                                            bytesWritten = written,
                                            prefixSha256 = Sha256Hasher.computePrefixSha256(partFile, written),
                                            updatedAtMs = System.currentTimeMillis()
                                        )
                                    )
                                }
                            }
                            throw ex
                        }
                    }

                    emit(
                        status = TransferStatus.VERIFYING,
                        currentFile = "Verifying SHA-256: ${desc.name}",
                        fileIndex = index + 1,
                        fileBytes = expectedSize,
                        fileTotal = expectedSize
                    )
                    val actualSha = Sha256Hasher.computeSha256(partFile)
                    val valid = if (requireSha256 && expectedSha.length == 64) {
                        actualSha.equals(expectedSha, ignoreCase = true)
                    } else true

                    if (!valid) {
                        partFile.delete()
                        resumeStore.removeCheckpoint(expectedSha, expectedSize)
                        val err = "SHA-256 mismatch for ${desc.name}"
                        TransferWireProtocol.writeControlFrame(
                            output,
                            JSONObject().apply {
                                put("type", TransferWireProtocol.TYPE_FILE_ACK)
                                put("fileId", desc.fileId)
                                put("verified", false)
                                put("error", err)
                            }
                        )
                        throw IOException(err)
                    }

                    val savedPath = fileStorage.promoteVerifiedFile(partFile, desc.name, desc.mimeType, customSafTreeUri)
                    savedPaths.add(savedPath)
                    if (expectedSha.length == 64) resumeStore.removeCheckpoint(expectedSha, expectedSize)
                    verifiedCount++

                    TransferWireProtocol.writeControlFrame(
                        output,
                        JSONObject().apply {
                            put("type", TransferWireProtocol.TYPE_FILE_ACK)
                            put("fileId", desc.fileId)
                            put("verified", true)
                            put("actualSha256", actualSha)
                        }
                    )
                }

                runCatching { TransferWireProtocol.readControlFrame(input) }
                emit(
                    status = TransferStatus.COMPLETED,
                    currentFile = "Received ${files.size} verified file(s)",
                    fileIndex = files.size,
                    fileBytes = files.last().sizeBytes,
                    fileTotal = files.last().sizeBytes
                )
                TransferHistoryEntry(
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
                    averageSpeedBps = speedTracker.averageSpeedBps()
                )
            }
        } catch (ce: CancellationException) {
            emit(status = TransferStatus.CANCELLED, error = "Transfer cancelled.")
            TransferHistoryEntry(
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
            val isCancelled = cancelled.get()
            val status = if (isCancelled) TransferStatus.CANCELLED else TransferStatus.FAILED
            val msg = if (isCancelled) "Transfer cancelled." else (e.message ?: "Failed to connect to sender.")
            emit(status = status, error = msg)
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
                errorMessage = msg
            )
        } finally {
            activeSocket = null
        }
    }

    private suspend fun checkNotCancelled() {
        currentCoroutineContext().ensureActive()
        if (cancelled.get()) throw CancellationException("Cancelled")
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val PROGRESS_EMIT_INTERVAL_NS = 100_000_000L
    }
}
