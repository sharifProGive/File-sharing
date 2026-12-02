package com.zentora.drop

import com.zentora.drop.crypto.Sha256Hasher
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.model.FavoriteFileItem
import com.zentora.drop.model.LocalMediaKind
import com.zentora.drop.model.PairingPayload
import com.zentora.drop.model.ResumeCheckpoint
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.protocol.ReceiverPullClient
import com.zentora.drop.protocol.SenderHostingServer
import com.zentora.drop.protocol.TcpTransferClient
import com.zentora.drop.protocol.TcpTransferServer
import com.zentora.drop.storage.FavoritesStore
import com.zentora.drop.storage.LocalHistoryStore
import com.zentora.drop.storage.LocalMediaRepository
import com.zentora.drop.storage.ResumeRegistryStore
import com.zentora.drop.storage.SafeFileStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.util.Random

class TransferCoreUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `sanitizeFileName blocks path traversal and unsafe characters`() {
        assertEquals("passwd", SafeFileStorage.sanitizeFileName("../../etc/passwd"))
        assertEquals("secret.txt", SafeFileStorage.sanitizeFileName("C:\\Users\\test\\secret.txt"))
        assertEquals("hello_world_.pdf", SafeFileStorage.sanitizeFileName("hello:world?.pdf"))
        assertEquals("received_file", SafeFileStorage.sanitizeFileName("..."))
    }

    @Test
    fun `resolveUniqueFile prevents overwriting existing files`() {
        val dir = tempFolder.newFolder("unique_test")
        val first = File(dir, "report.pdf").apply { writeText("v1") }
        assertTrue(first.exists())
        val next = SafeFileStorage.resolveUniqueFile(dir, "report.pdf")
        assertEquals("report_(1).pdf", next.name)
    }

    @Test
    fun `pairing payload round-trips URI cleanly including sender role and connectionId`() {
        val original = PairingPayload(
            deviceName = "Zentora Pixel",
            hostIp = "192.168.49.1",
            port = 45888,
            sessionToken = "482910",
            transportMode = "local_hotspot",
            hotspotSsid = "AndroidShare_1234",
            hotspotPassphrase = "secret-password",
            role = PairingPayload.ROLE_SENDER,
            connectionId = "ZNT-5G-A7B9C1"
        )
        val encoded = original.toUriString()
        val parsed = PairingPayload.parse(encoded)
        assertNotNull(parsed)
        assertEquals(original, parsed)
        assertEquals(PairingPayload.ROLE_SENDER, parsed?.role)
        assertEquals("ZNT-5G-A7B9C1", parsed?.connectionId)
        assertNull(PairingPayload.parse("https://example.com/not-zentora"))
        assertNull(PairingPayload.parse("zentoradrop://pair?ip=192.168.1.2&port=80&token=123"))
    }

    @Test
    fun `formatters format bytes, speed, ETA, and media duration accurately`() {
        assertEquals("512 B", TransferFormatters.formatBytes(512L))
        assertEquals("1.00 MB", TransferFormatters.formatBytes(1024L * 1024L))
        assertEquals("2.00 MB/s", TransferFormatters.formatSpeed(2.0 * 1024.0 * 1024.0))
        assertEquals("1m 15s", TransferFormatters.formatEta(75L))
        assertEquals("03:45", LocalMediaRepository.formatDuration(225_000L))
        assertEquals("1:02:05", LocalMediaRepository.formatDuration(3_725_000L))
        assertEquals("", LocalMediaRepository.formatDuration(0L))
    }

    @Test
    fun `local media classifier accurately categorizes files`() {
        assertEquals(LocalMediaKind.PHOTO, LocalMediaRepository.classifyKind("IMG_001.jpg", "image/jpeg"))
        assertEquals(LocalMediaKind.VIDEO, LocalMediaRepository.classifyKind("clip.mp4", "video/mp4"))
        assertEquals(LocalMediaKind.MUSIC, LocalMediaRepository.classifyKind("track.mp3", "audio/mpeg"))
        assertEquals(LocalMediaKind.APK, LocalMediaRepository.classifyKind("release.apk", "application/vnd.android.package-archive"))
        assertEquals(LocalMediaKind.ARCHIVE, LocalMediaRepository.classifyKind("backup.zip", "application/zip"))
        assertEquals(LocalMediaKind.EBOOK, LocalMediaRepository.classifyKind("novel.epub", "application/epub+zip"))
        assertEquals(LocalMediaKind.DOCUMENT, LocalMediaRepository.classifyKind("invoice.pdf", "application/pdf"))
    }

    @Test
    fun `favorites json store toggles and persists items without database`() {
        val favFile = File(tempFolder.root, "favorites.json")
        val store = FavoritesStore(favFile)
        val item = FavoriteFileItem(
            id = "fav-1",
            uriString = "file:///tmp/photo.jpg",
            displayName = "photo.jpg",
            sizeBytes = 2048L,
            mimeType = "image/jpeg",
            kind = LocalMediaKind.PHOTO,
            addedAtMs = 1700000001000L
        )
        assertTrue(store.toggleFavorite(item))
        val reloaded = FavoritesStore(favFile)
        assertEquals(1, reloaded.favorites.value.size)
        assertEquals("photo.jpg", reloaded.favorites.value.first().displayName)

        assertFalse(reloaded.toggleFavorite(item))
        assertEquals(0, FavoritesStore(favFile).favorites.value.size)
    }

    @Test
    fun `local json history store persists without database`() {
        val historyFile = File(tempFolder.root, "transfer_history.json")
        val store = LocalHistoryStore(historyFile)
        val entry = TransferHistoryEntry(
            id = "session-1",
            timestampEpochMs = 1700000000000L,
            direction = TransferDirection.RECEIVE,
            peerName = "Sender Phone",
            fileNames = listOf("archive.zip"),
            fileCount = 1,
            totalBytes = 4096L,
            status = TransferStatus.COMPLETED,
            sha256Verified = true,
            savedPaths = listOf("/tmp/archive.zip"),
            averageSpeedBps = 12_500_000.0
        )
        store.addEntry(entry)

        val reloaded = LocalHistoryStore(historyFile)
        assertEquals(1, reloaded.entries.value.size)
        assertEquals("archive.zip", reloaded.entries.value.first().fileNames.first())
        assertTrue(reloaded.entries.value.first().sha256Verified)
    }

    @Test
    fun `real TCP transfer streams large file, resumes from validated prefix, and verifies SHA-256`() = runBlocking {
        val receiveDir = tempFolder.newFolder("receive")
        val stagingDir = tempFolder.newFolder("staging")
        val storage = SafeFileStorage(receiveDir, stagingDir)
        val resumeStore = ResumeRegistryStore(File(tempFolder.root, "resume_registry.json"))

        // Create a 320 KB deterministic binary payload spanning multiple 64 KB TCP chunks
        val payloadSize = 320 * 1024
        val sourceBytes = ByteArray(payloadSize)
        Random(42L).nextBytes(sourceBytes)
        val sourceFile = File(tempFolder.root, "sample_large_payload.bin").apply {
            writeBytes(sourceBytes)
        }
        val expectedSha = Sha256Hasher.computeSha256(sourceFile)

        // Pre-seed a valid 128 KB partial .zpart checkpoint to verify cryptographic resume support
        val partialBytes = 128 * 1024
        val partFile = storage.getPartFile(expectedSha)
        partFile.writeBytes(sourceBytes.copyOfRange(0, partialBytes))
        val prefixSha = Sha256Hasher.computePrefixSha256(partFile, partialBytes.toLong())
        resumeStore.saveCheckpoint(
            ResumeCheckpoint(
                expectedSha256 = expectedSha,
                expectedSize = payloadSize.toLong(),
                originalName = sourceFile.name,
                partFilePath = partFile.absolutePath,
                bytesWritten = partialBytes.toLong(),
                prefixSha256 = prefixSha,
                updatedAtMs = System.currentTimeMillis()
            )
        )

        val server = TcpTransferServer(storage, resumeStore)
        val serverResult = CompletableDeferred<TransferHistoryEntry>()
        val started = server.start(
            scope = this,
            port = 0, // Ephemeral free localhost port
            expectedToken = "654321",
            requireSha256 = true,
            enableValidatedResume = true,
            customSafTreeUriProvider = { null },
            onOfferReceived = { offer ->
                offer.files.size == 1 && offer.senderName == "Test Sender"
            },
            onProgress = {},
            onTransferFinished = { entry -> serverResult.complete(entry) },
            onServerError = { err -> serverResult.completeExceptionally(AssertionError(err)) }
        )
        assertTrue("TCP Server failed to start", started)
        val boundPort = server.boundPort
        assertTrue(boundPort > 0)

        var observedResumedBytes = 0L
        val client = TcpTransferClient { _ -> FileInputStream(sourceFile) }
        val clientHistory = client.sendFiles(
            hostIp = "127.0.0.1",
            port = boundPort,
            sessionToken = "654321",
            senderDeviceName = "Test Sender",
            peerDisplayName = "Test Receiver",
            files = listOf(
                SelectedFileItem(
                    id = "file-1",
                    uriString = sourceFile.toURI().toString(),
                    displayName = sourceFile.name,
                    sizeBytes = payloadSize.toLong(),
                    mimeType = "application/octet-stream"
                )
            ),
            enableValidatedResume = true,
            onProgress = { progress ->
                if (progress.resumedBytes > observedResumedBytes) {
                    observedResumedBytes = progress.resumedBytes
                }
            }
        )

        val receivedHistory = serverResult.await()
        server.stop()

        assertEquals(TransferStatus.COMPLETED, clientHistory.status)
        assertTrue(clientHistory.sha256Verified)
        assertEquals(partialBytes.toLong(), observedResumedBytes)

        assertEquals(TransferStatus.COMPLETED, receivedHistory.status)
        assertTrue(receivedHistory.sha256Verified)
        assertEquals(1, receivedHistory.savedPaths.size)

        val savedFile = File(receivedHistory.savedPaths.first())
        assertTrue(savedFile.exists())
        assertEquals(expectedSha, Sha256Hasher.computeSha256(savedFile))
    }

    @Test
    fun `sender QR hosting server and receiver pull client transfer and verify SHA-256`() = runBlocking {
        val receiveDir = tempFolder.newFolder("pull_receive")
        val stagingDir = tempFolder.newFolder("pull_staging")
        val storage = SafeFileStorage(receiveDir, stagingDir)
        val resumeStore = ResumeRegistryStore(File(tempFolder.root, "pull_resume.json"))

        val payloadSize = 192 * 1024
        val sourceBytes = ByteArray(payloadSize)
        Random(99L).nextBytes(sourceBytes)
        val sourceFile = File(tempFolder.root, "camera_video_clip.mp4").apply {
            writeBytes(sourceBytes)
        }
        val expectedSha = Sha256Hasher.computeSha256(sourceFile)

        val hostingServer = SenderHostingServer { _ -> FileInputStream(sourceFile) }
        val senderResult = CompletableDeferred<TransferHistoryEntry>()
        val started = hostingServer.startHosting(
            scope = this,
            port = 0,
            sessionToken = "778899",
            senderDeviceName = "Zentora Sender",
            files = listOf(
                SelectedFileItem(
                    id = "vid-1",
                    uriString = sourceFile.toURI().toString(),
                    displayName = sourceFile.name,
                    sizeBytes = payloadSize.toLong(),
                    mimeType = "video/mp4"
                )
            ),
            enableValidatedResume = true,
            onReceiverConnected = {},
            onProgress = {},
            onFinished = { entry -> senderResult.complete(entry) },
            onError = { err -> senderResult.completeExceptionally(AssertionError(err)) }
        )
        assertTrue("SenderHostingServer failed to start", started)
        val boundPort = hostingServer.boundPort
        assertTrue(boundPort > 0)

        val pullClient = ReceiverPullClient(storage, resumeStore)
        val receiverEntry = pullClient.connectAndReceive(
            hostIp = "127.0.0.1",
            port = boundPort,
            sessionToken = "778899",
            receiverDeviceName = "Zentora Receiver",
            requireSha256 = true,
            enableValidatedResume = true,
            customSafTreeUri = null,
            onOfferReceived = { offer ->
                offer.senderName == "Zentora Sender" && offer.files.size == 1
            },
            onProgress = {}
        )

        val senderEntry = senderResult.await()
        hostingServer.stop()

        assertEquals(TransferStatus.COMPLETED, senderEntry.status)
        assertTrue(senderEntry.sha256Verified)
        assertEquals(TransferStatus.COMPLETED, receiverEntry.status)
        assertTrue(receiverEntry.sha256Verified)
        assertEquals(1, receiverEntry.savedPaths.size)
        val saved = File(receiverEntry.savedPaths.first())
        assertTrue(saved.exists())
        assertEquals(expectedSha, Sha256Hasher.computeSha256(saved))
    }

    @Test
    fun `receiver rejection aborts transfer cleanly without saving files`() = runBlocking {
        val receiveDir = tempFolder.newFolder("receive_reject")
        val stagingDir = tempFolder.newFolder("staging_reject")
        val storage = SafeFileStorage(receiveDir, stagingDir)
        val resumeStore = ResumeRegistryStore(File(tempFolder.root, "resume_reject.json"))

        val sourceFile = File(tempFolder.root, "declined.txt").apply {
            writeText("Should not be transferred when receiver declines.")
        }

        val server = TcpTransferServer(storage, resumeStore)
        val serverResult = CompletableDeferred<TransferHistoryEntry>()
        assertTrue(
            server.start(
                scope = this,
                port = 0,
                expectedToken = "111222",
                requireSha256 = true,
                enableValidatedResume = true,
                customSafTreeUriProvider = { null },
                onOfferReceived = { false }, // Explicitly decline
                onProgress = {},
                onTransferFinished = { entry -> serverResult.complete(entry) },
                onServerError = { err -> serverResult.completeExceptionally(AssertionError(err)) }
            )
        )

        val client = TcpTransferClient { _ -> FileInputStream(sourceFile) }
        val clientHistory = client.sendFiles(
            hostIp = "127.0.0.1",
            port = server.boundPort,
            sessionToken = "111222",
            senderDeviceName = "Sender",
            peerDisplayName = "Receiver",
            files = listOf(
                SelectedFileItem(
                    id = "f1",
                    uriString = sourceFile.toURI().toString(),
                    displayName = sourceFile.name,
                    sizeBytes = sourceFile.length(),
                    mimeType = "text/plain"
                )
            ),
            enableValidatedResume = true,
            onProgress = {}
        )
        val receivedHistory = serverResult.await()
        server.stop()

        assertEquals(TransferStatus.REJECTED, clientHistory.status)
        assertEquals(TransferStatus.REJECTED, receivedHistory.status)
        assertFalse(File(receiveDir, "declined.txt").exists())
    }
}

