package com.zentora.drop.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.media.AudioPlaybackState
import com.zentora.drop.media.AudioPreviewPlayer
import com.zentora.drop.media.MediaThumbnailLoader
import com.zentora.drop.model.ActiveTransferProgress
import com.zentora.drop.model.DeviceSettings
import com.zentora.drop.model.FavoriteFileItem
import com.zentora.drop.model.HotspotInfo
import com.zentora.drop.model.IncomingTransferOffer
import com.zentora.drop.model.InstalledAppItem
import com.zentora.drop.model.LocalMediaItem
import com.zentora.drop.model.LocalMediaKind
import com.zentora.drop.model.PairingPayload
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.ThemeMode
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.model.WifiDirectConnectionState
import com.zentora.drop.model.WifiDirectPeer
import com.zentora.drop.network.LocalHotspotManager
import com.zentora.drop.network.PermissionStatusItem
import com.zentora.drop.network.PermissionsHelper
import com.zentora.drop.network.WifiDirectManager
import com.zentora.drop.protocol.ReceiverPullClient
import com.zentora.drop.protocol.SenderHostingServer
import com.zentora.drop.protocol.TcpTransferClient
import com.zentora.drop.protocol.TcpTransferServer
import com.zentora.drop.service.TransferForegroundService
import com.zentora.drop.storage.DeviceSettingsStore
import com.zentora.drop.storage.FavoritesStore
import com.zentora.drop.storage.LinkedSourcesStore
import com.zentora.drop.storage.LocalHistoryStore
import com.zentora.drop.storage.LocalLibrarySnapshot
import com.zentora.drop.storage.LocalMediaRepository
import com.zentora.drop.storage.ResumeRegistryStore
import com.zentora.drop.storage.SafeFileStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.SecureRandom

class ZentoraDropViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsStore = DeviceSettingsStore(appContext)
    private val fileStorage = SafeFileStorage(appContext)
    private val historyStore = LocalHistoryStore(File(appContext.filesDir, "transfer_history.json"))
    private val resumeStore = ResumeRegistryStore(File(appContext.filesDir, "resume_registry.json"))
    private val favoritesStore = FavoritesStore(File(appContext.filesDir, "favorites.json"))
    private val linkedSourcesStore = LinkedSourcesStore(File(appContext.filesDir, "linked_sources.json"))
    private val mediaRepository = LocalMediaRepository(appContext, fileStorage)

    val thumbnailLoader = MediaThumbnailLoader(appContext)
    val audioPlayer = AudioPreviewPlayer(appContext)
    val wifiDirectManager = WifiDirectManager(appContext)
    val hotspotManager = LocalHotspotManager(appContext)

    private val streamOpener: (SelectedFileItem) -> InputStream? = { item ->
        val uri = Uri.parse(item.uriString)
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            runCatching { FileInputStream(File(uri.path!!)) }.getOrNull()
        } else {
            runCatching { appContext.contentResolver.openInputStream(uri) }.getOrNull()
        }
    }

    private val transferClient = TcpTransferClient(streamOpener)
    private val transferServer = TcpTransferServer(fileStorage, resumeStore)
    private val senderHostingServer = SenderHostingServer(streamOpener)
    private val receiverPullClient = ReceiverPullClient(fileStorage, resumeStore)

    val settings: StateFlow<DeviceSettings> = settingsStore.settings
    val history: StateFlow<List<TransferHistoryEntry>> = historyStore.entries
    val favorites: StateFlow<List<FavoriteFileItem>> = favoritesStore.favorites
    val linkedFolders: StateFlow<List<String>> = linkedSourcesStore.linkedFolders
    val audioPlayback: StateFlow<AudioPlaybackState> = audioPlayer.state

    val wifiDirectSupported: StateFlow<Boolean> = wifiDirectManager.isSupported
    val wifiDirectEnabled: StateFlow<Boolean> = wifiDirectManager.isP2pEnabled
    val wifiDirectDiscovering: StateFlow<Boolean> = wifiDirectManager.isDiscovering
    val wifiDirectPeers: StateFlow<List<WifiDirectPeer>> = wifiDirectManager.peers
    val wifiDirectConnection: StateFlow<WifiDirectConnectionState> = wifiDirectManager.connectionState
    val wifiDirectStatus: StateFlow<String> = wifiDirectManager.statusMessage
    val hotspotInfo: StateFlow<HotspotInfo> = hotspotManager.hotspotInfo

    private val _library = MutableStateFlow(LocalLibrarySnapshot())
    val library: StateFlow<LocalLibrarySnapshot> = _library.asStateFlow()

    private val _isLoadingLibrary = MutableStateFlow(true)
    val isLoadingLibrary: StateFlow<Boolean> = _isLoadingLibrary.asStateFlow()

    // Persistent cross-tab selection state keyed by unique URI/item id
    private val _selectedMap = MutableStateFlow<Map<String, SelectedFileItem>>(emptyMap())
    val selectedMap: StateFlow<Map<String, SelectedFileItem>> = _selectedMap.asStateFlow()

    private val _activeTransfer = MutableStateFlow(ActiveTransferProgress())
    val activeTransfer: StateFlow<ActiveTransferProgress> = _activeTransfer.asStateFlow()

    private val _isReceivingServerRunning = MutableStateFlow(false)
    val isReceivingServerRunning: StateFlow<Boolean> = _isReceivingServerRunning.asStateFlow()

    private val _receivePairingPayload = MutableStateFlow<PairingPayload?>(null)
    val receivePairingPayload: StateFlow<PairingPayload?> = _receivePairingPayload.asStateFlow()

    private val _isSenderHosting = MutableStateFlow(false)
    val isSenderHosting: StateFlow<Boolean> = _isSenderHosting.asStateFlow()

    private val _senderPairingPayload = MutableStateFlow<PairingPayload?>(null)
    val senderPairingPayload: StateFlow<PairingPayload?> = _senderPairingPayload.asStateFlow()

    private val _senderStatusMessage = MutableStateFlow("Waiting for receiver")
    val senderStatusMessage: StateFlow<String> = _senderStatusMessage.asStateFlow()

    private val _highSpeedModeEnabled = MutableStateFlow(hotspotManager.is5GhzSupported)
    val highSpeedModeEnabled: StateFlow<Boolean> = _highSpeedModeEnabled.asStateFlow()

    private val _pairedTarget = MutableStateFlow<PairingPayload?>(null)
    val pairedTarget: StateFlow<PairingPayload?> = _pairedTarget.asStateFlow()

    private val _pendingOffer = MutableStateFlow<IncomingTransferOffer?>(null)
    val pendingOffer: StateFlow<IncomingTransferOffer?> = _pendingOffer.asStateFlow()

    private val _permissionItems = MutableStateFlow<List<PermissionStatusItem>>(emptyList())
    val permissionItems: StateFlow<List<PermissionStatusItem>> = _permissionItems.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private var sendJob: Job? = null
    private var pullJob: Job? = null
    private var pendingApprovalDeferred: CompletableDeferred<Boolean>? = null
    private var currentSessionToken: String = generateSessionToken()

    init {
        wifiDirectManager.register()
        refreshPermissions()
        refreshLibrary()
        TransferForegroundService.onCancelRequested = { cancelActiveTransfer() }

        viewModelScope.launch {
            wifiDirectConnection.collect { conn ->
                if (_isReceivingServerRunning.value) refreshReceivePairingPayload()
                if (_isSenderHosting.value) refreshSenderPairingPayload()
                if (conn.groupFormed && !conn.isGroupOwner && !conn.groupOwnerAddress.isNullOrBlank()) {
                    val existing = _pairedTarget.value
                    if (existing == null || existing.hostIp != conn.groupOwnerAddress) {
                        _pairedTarget.value = PairingPayload(
                            deviceName = existing?.deviceName ?: "Wi-Fi Direct Peer",
                            hostIp = conn.groupOwnerAddress,
                            port = existing?.port ?: settings.value.transferPort,
                            sessionToken = existing?.sessionToken.orEmpty(),
                            transportMode = "wifi_direct"
                        )
                    }
                }
            }
        }
    }

    // --- Library & Device Media ---

    fun refreshLibrary() {
        viewModelScope.launch {
            _isLoadingLibrary.value = true
            val snap = mediaRepository.loadFullSnapshot(
                linkedTreeUris = linkedSourcesStore.linkedFolders.value,
                importedMediaUris = linkedSourcesStore.importedMedia.value
            )
            _library.value = snap
            _isLoadingLibrary.value = false
        }
    }

    fun linkSafLibraryFolder(treeUri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        linkedSourcesStore.addFolder(treeUri.toString())
        refreshPermissions()
        refreshLibrary()
        postMessage("Folder linked to Zentora Drop library.")
    }

    fun importPickerUris(uris: List<Uri>, autoSelect: Boolean = true) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val addedItems = mutableListOf<SelectedFileItem>()
            for (uri in uris) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                mediaRepository.resolveSingleUri(uri)?.let { media ->
                    addedItems.add(media.toSelectedFileItem())
                }
            }
            linkedSourcesStore.addImportedMedia(uris.map { it.toString() })
            if (autoSelect && addedItems.isNotEmpty()) {
                val updated = _selectedMap.value.toMutableMap()
                addedItems.forEach { updated[it.id] = it }
                _selectedMap.value = updated
            }
            refreshLibrary()
            if (addedItems.isNotEmpty()) {
                postMessage("Added ${addedItems.size} item(s) from device.")
            }
        }
    }

    // --- Multi-Selection State ---

    fun toggleSelectItem(item: SelectedFileItem) {
        val current = _selectedMap.value.toMutableMap()
        if (current.containsKey(item.id)) {
            current.remove(item.id)
        } else {
            current[item.id] = item
        }
        _selectedMap.value = current
    }

    fun toggleSelectApp(app: InstalledAppItem) = toggleSelectItem(app.toSelectedFileItem())

    fun toggleSelectMedia(media: LocalMediaItem) = toggleSelectItem(media.toSelectedFileItem())

    fun toggleSelectGroup(items: List<SelectedFileItem>) {
        if (items.isEmpty()) return
        val current = _selectedMap.value.toMutableMap()
        val allSelected = items.all { current.containsKey(it.id) }
        if (allSelected) {
            items.forEach { current.remove(it.id) }
        } else {
            items.forEach { current[it.id] = it }
        }
        _selectedMap.value = current
    }

    fun clearSelection() {
        _selectedMap.value = emptyMap()
    }

    // --- Favorites (JSON, no database) ---

    fun toggleFavorite(media: LocalMediaItem) {
        val added = favoritesStore.toggleFavorite(
            FavoriteFileItem(
                id = media.id,
                uriString = media.uriString,
                displayName = media.displayName,
                sizeBytes = media.sizeBytes,
                mimeType = media.mimeType,
                kind = media.kind,
                addedAtMs = System.currentTimeMillis()
            )
        )
        postMessage(if (added) "Saved to Favorites" else "Removed from Favorites")
    }

    fun removeFavorite(uriString: String) {
        favoritesStore.removeFavorite(uriString)
    }

    // --- Audio Preview ---

    fun toggleAudioPreview(media: LocalMediaItem) {
        audioPlayer.togglePlay(media.uriString, media.displayName) { err ->
            postMessage(err)
        }
    }

    fun stopAudioPreview() {
        audioPlayer.stop()
    }

    // --- Permissions & Messages ---

    fun refreshPermissions() {
        _permissionItems.value = PermissionsHelper.inspectPermissions(
            context = appContext,
            linkedFoldersCount = linkedSourcesStore.linkedFolders.value.size
        )
    }

    fun clearBannerMessage() {
        _bannerMessage.value = null
    }

    fun postMessage(message: String) {
        _bannerMessage.value = message
    }

    fun setHighSpeedMode(enabled: Boolean) {
        if (!hotspotManager.is5GhzSupported) {
            postMessage("5 GHz band is not supported by this device's Wi-Fi hardware.")
            _highSpeedModeEnabled.value = false
            return
        }
        _highSpeedModeEnabled.value = enabled
        if (_isSenderHosting.value) refreshSenderPairingPayload()
    }

    // --- Screen 3: Sender QR Connection Hosting ("Waiting for receiver") ---

    fun startSenderQrSession(): Boolean {
        val files = _selectedMap.value.values.toList()
        if (files.isEmpty()) {
            postMessage("Select at least one file before starting a send session.")
            return false
        }
        stopReceivingServer()
        currentSessionToken = generateSessionToken()
        _senderStatusMessage.value = "Waiting for receiver"

        val currentSettings = settings.value
        val started = senderHostingServer.startHosting(
            scope = viewModelScope,
            port = currentSettings.transferPort,
            sessionToken = currentSessionToken,
            senderDeviceName = currentSettings.deviceName,
            files = files,
            enableValidatedResume = currentSettings.enableValidatedResume,
            onReceiverConnected = { peerIp ->
                _senderStatusMessage.value = "Receiver connected ($peerIp) — handshaking..."
            },
            onProgress = { progress ->
                _activeTransfer.value = progress
                updateForegroundNotification(progress)
            },
            onFinished = { entry ->
                TransferForegroundService.stop(appContext)
                historyStore.addEntry(entry)
                _isSenderHosting.value = false
                _senderPairingPayload.value = null
                if (entry.status == TransferStatus.COMPLETED) {
                    postMessage("Sent and SHA-256 verified ${entry.fileCount} file(s) to ${entry.peerName}.")
                }
            },
            onError = { err ->
                _isSenderHosting.value = false
                _senderPairingPayload.value = null
                _senderStatusMessage.value = err
                postMessage(err)
            }
        )

        if (started) {
            _isSenderHosting.value = true
            if (PermissionsHelper.hasWifiTransferPermissions(appContext)) {
                wifiDirectManager.createReceiverGroup()
            }
            refreshSenderPairingPayload()
            TransferForegroundService.startOrUpdate(
                context = appContext,
                title = "Zentora Drop Ready to Send",
                subtitle = "Waiting for receiver on port ${senderHostingServer.boundPort}",
                progressPercent = -1,
                showCancel = true
            )
        }
        return started
    }

    fun stopSenderQrSession() {
        senderHostingServer.stop()
        _isSenderHosting.value = false
        _senderPairingPayload.value = null
        _senderStatusMessage.value = "Session cancelled"
        TransferForegroundService.stop(appContext)
    }

    private fun refreshSenderPairingPayload(overrideIp: String? = null) {
        val s = settings.value
        val hotspot = hotspotInfo.value
        val p2p = wifiDirectConnection.value
        val resolvedIp = overrideIp
            ?: hotspot.hostIp.takeIf { hotspot.isActive && it.isNotBlank() }
            ?: p2p.groupOwnerAddress?.takeIf { p2p.groupFormed && it.isNotBlank() }
            ?: LocalHotspotManager.resolvePreferredLocalIp()

        val bandTag = if (_highSpeedModeEnabled.value && hotspotManager.is5GhzSupported) "5G" else "2G"
        val cid = "ZENTORA-$bandTag-$currentSessionToken"
        val mode = when {
            hotspot.isActive -> "local_hotspot"
            p2p.groupFormed -> "wifi_direct"
            else -> "local_wifi"
        }

        _senderPairingPayload.value = PairingPayload(
            deviceName = s.deviceName,
            hostIp = resolvedIp,
            port = senderHostingServer.boundPort.takeIf { it > 0 } ?: s.transferPort,
            sessionToken = currentSessionToken,
            transportMode = mode,
            hotspotSsid = hotspot.ssid.takeIf { hotspot.isActive && it.isNotBlank() },
            hotspotPassphrase = hotspot.passphrase.takeIf { hotspot.isActive && it.isNotBlank() },
            role = PairingPayload.ROLE_SENDER,
            connectionId = cid
        )
    }

    // --- Direct Push Send (when paired to a Receiver QR / Wi-Fi Direct Receiver) ---

    fun startDirectPushTransfer() {
        val files = _selectedMap.value.values.toList()
        val target = _pairedTarget.value
        if (files.isEmpty()) {
            postMessage("Select at least one file first.")
            return
        }
        if (target == null) {
            postMessage("Pair with a receiver first.")
            return
        }
        if (_activeTransfer.value.isActive) return

        stopSenderQrSession()
        val currentSettings = settings.value
        sendJob = viewModelScope.launch {
            val entry = transferClient.sendFiles(
                hostIp = target.hostIp,
                port = target.port,
                sessionToken = target.sessionToken,
                senderDeviceName = currentSettings.deviceName,
                peerDisplayName = target.deviceName,
                files = files,
                enableValidatedResume = currentSettings.enableValidatedResume,
                onProgress = { progress ->
                    _activeTransfer.value = progress
                    updateForegroundNotification(progress)
                }
            )
            TransferForegroundService.stop(appContext)
            historyStore.addEntry(entry)
            if (entry.status == TransferStatus.COMPLETED) {
                postMessage("Transfer verified (${entry.fileCount} file(s)).")
            }
        }
    }

    // --- Screen 4: Receive Server & Sender-QR Pull Connection ---

    fun startReceivingServer(createWifiDirectGroup: Boolean = false) {
        if (_isReceivingServerRunning.value) return
        stopSenderQrSession()
        val currentSettings = settings.value
        currentSessionToken = generateSessionToken()

        val started = transferServer.start(
            scope = viewModelScope,
            port = currentSettings.transferPort,
            expectedToken = currentSessionToken,
            requireSha256 = currentSettings.requireSha256Verification,
            enableValidatedResume = currentSettings.enableValidatedResume,
            customSafTreeUriProvider = { settings.value.receiveFolderUri },
            onOfferReceived = { offer -> awaitUserApproval(offer) },
            onProgress = { progress ->
                _activeTransfer.value = progress
                updateForegroundNotification(progress)
            },
            onTransferFinished = { entry ->
                historyStore.addEntry(entry)
                if (entry.status == TransferStatus.COMPLETED) {
                    refreshLibrary()
                    postMessage("Received & SHA-256 verified ${entry.fileCount} file(s) from ${entry.peerName}.")
                }
            },
            onServerError = { err ->
                _isReceivingServerRunning.value = false
                _receivePairingPayload.value = null
                TransferForegroundService.stop(appContext)
                postMessage(err)
            }
        )

        if (started) {
            _isReceivingServerRunning.value = true
            if (createWifiDirectGroup && PermissionsHelper.hasWifiTransferPermissions(appContext)) {
                wifiDirectManager.createReceiverGroup { err -> postMessage(err) }
            }
            refreshReceivePairingPayload()
            TransferForegroundService.startOrUpdate(
                context = appContext,
                title = "Zentora Drop Receiver Ready",
                subtitle = "Listening on port ${transferServer.boundPort}",
                progressPercent = -1,
                showCancel = false
            )
        }
    }

    fun stopReceivingServer() {
        pendingApprovalDeferred?.complete(false)
        pendingApprovalDeferred = null
        _pendingOffer.value = null
        transferServer.stop()
        _isReceivingServerRunning.value = false
        _receivePairingPayload.value = null
        wifiDirectManager.removeGroup()
        hotspotManager.stopHotspot()
        TransferForegroundService.stop(appContext)
    }

    fun connectToSenderFromQrOrManual(payload: PairingPayload) {
        if (_activeTransfer.value.isActive) {
            postMessage("A transfer is already active.")
            return
        }
        val s = settings.value
        pullJob = viewModelScope.launch {
            val entry = receiverPullClient.connectAndReceive(
                hostIp = payload.hostIp,
                port = payload.port,
                sessionToken = payload.sessionToken,
                receiverDeviceName = s.deviceName,
                requireSha256 = s.requireSha256Verification,
                enableValidatedResume = s.enableValidatedResume,
                customSafTreeUri = s.receiveFolderUri,
                onOfferReceived = { offer -> awaitUserApproval(offer) },
                onProgress = { progress ->
                    _activeTransfer.value = progress
                    updateForegroundNotification(progress)
                }
            )
            TransferForegroundService.stop(appContext)
            historyStore.addEntry(entry)
            if (entry.status == TransferStatus.COMPLETED) {
                refreshLibrary()
                postMessage("Received & verified ${entry.fileCount} file(s) from ${entry.peerName}.")
            }
        }
    }

    fun handleScannedQrInReceive(raw: String): Boolean {
        val parsed = PairingPayload.parse(raw) ?: return false
        if (parsed.role == PairingPayload.ROLE_SENDER) {
            connectToSenderFromQrOrManual(parsed)
        } else {
            _pairedTarget.value = parsed
            postMessage("Paired with ${parsed.deviceName} (${parsed.hostIp}:${parsed.port})")
        }
        return true
    }

    fun handleScannedQrInSend(raw: String): Boolean {
        val parsed = PairingPayload.parse(raw) ?: return false
        _pairedTarget.value = parsed
        postMessage("Paired with ${parsed.deviceName} (${parsed.hostIp}:${parsed.port})")
        return true
    }

    fun setManualTarget(hostIp: String, port: Int, sessionToken: String, peerName: String, role: String = PairingPayload.ROLE_RECEIVER) {
        val cleanIp = hostIp.trim()
        if (cleanIp.isEmpty()) {
            postMessage("Enter a valid IP address.")
            return
        }
        val payload = PairingPayload(
            deviceName = peerName.trim().ifEmpty { "Peer ($cleanIp)" },
            hostIp = cleanIp,
            port = port.coerceIn(DeviceSettings.MIN_PORT, DeviceSettings.MAX_PORT),
            sessionToken = sessionToken.trim(),
            transportMode = "manual_tcp",
            role = role
        )
        if (role == PairingPayload.ROLE_SENDER) {
            connectToSenderFromQrOrManual(payload)
        } else {
            _pairedTarget.value = payload
            postMessage("Receiver target set: $cleanIp:${payload.port}")
        }
    }

    private suspend fun awaitUserApproval(offer: IncomingTransferOffer): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingApprovalDeferred?.cancel()
        pendingApprovalDeferred = deferred
        _pendingOffer.value = offer
        return try {
            deferred.await()
        } finally {
            _pendingOffer.value = null
            pendingApprovalDeferred = null
        }
    }

    fun respondToIncomingOffer(accept: Boolean) {
        pendingApprovalDeferred?.complete(accept)
        _pendingOffer.value = null
    }

    fun refreshReceivePairingPayload(overrideHostIp: String? = null) {
        val s = settings.value
        val hotspot = hotspotInfo.value
        val p2p = wifiDirectConnection.value
        val resolvedIp = overrideHostIp
            ?: hotspot.hostIp.takeIf { hotspot.isActive && it.isNotBlank() }
            ?: p2p.groupOwnerAddress?.takeIf { p2p.groupFormed && it.isNotBlank() }
            ?: LocalHotspotManager.resolvePreferredLocalIp()
        val mode = when {
            hotspot.isActive -> "local_hotspot"
            p2p.groupFormed -> "wifi_direct"
            else -> "local_wifi"
        }
        _receivePairingPayload.value = PairingPayload(
            deviceName = s.deviceName,
            hostIp = resolvedIp,
            port = transferServer.boundPort.takeIf { it > 0 } ?: s.transferPort,
            sessionToken = currentSessionToken,
            transportMode = mode,
            hotspotSsid = hotspot.ssid.takeIf { hotspot.isActive && it.isNotBlank() },
            hotspotPassphrase = hotspot.passphrase.takeIf { hotspot.isActive && it.isNotBlank() },
            role = PairingPayload.ROLE_RECEIVER,
            connectionId = "ZENTORA-RX-$currentSessionToken"
        )
    }

    // --- Wi-Fi Direct & Local Hotspot ---

    fun startWifiDirectDiscovery() {
        if (!PermissionsHelper.hasWifiTransferPermissions(appContext)) {
            postMessage("Grant Nearby Wi-Fi / Location permission in Preparations first.")
            return
        }
        wifiDirectManager.startDiscovery()
    }

    fun stopWifiDirectDiscovery() {
        wifiDirectManager.stopDiscovery()
    }

    fun connectToWifiDirectPeer(peer: WifiDirectPeer) {
        if (!PermissionsHelper.hasWifiTransferPermissions(appContext)) {
            postMessage("Grant Nearby Wi-Fi / Location permission first.")
            return
        }
        wifiDirectManager.connectToPeer(peer.deviceAddress) { err -> postMessage(err) }
    }

    fun toggleLocalHotspot() {
        if (hotspotInfo.value.isActive) {
            hotspotManager.stopHotspot()
            if (_isReceivingServerRunning.value) refreshReceivePairingPayload()
            if (_isSenderHosting.value) refreshSenderPairingPayload()
            return
        }
        if (!PermissionsHelper.hasWifiTransferPermissions(appContext)) {
            postMessage("Grant Nearby Wi-Fi / Location permission to start Local Hotspot.")
            return
        }
        hotspotManager.startHotspot(
            onStarted = { info ->
                if (_isReceivingServerRunning.value) refreshReceivePairingPayload(info.hostIp)
                if (_isSenderHosting.value) refreshSenderPairingPayload(info.hostIp)
                postMessage("Local Hotspot started: ${info.ssid}")
            },
            onError = { err -> postMessage(err) }
        )
    }

    // --- Cancellation & Notifications ---

    fun cancelActiveTransfer() {
        transferClient.cancel()
        transferServer.cancelActiveTransfer()
        senderHostingServer.cancelActive()
        receiverPullClient.cancel()
        sendJob?.cancel()
        pullJob?.cancel()
        pendingApprovalDeferred?.complete(false)
        if (!_isReceivingServerRunning.value && !_isSenderHosting.value) {
            TransferForegroundService.stop(appContext)
        }
    }

    fun dismissCompletedTransfer() {
        if (!_activeTransfer.value.isActive) {
            _activeTransfer.value = ActiveTransferProgress()
        }
    }

    private fun updateForegroundNotification(progress: ActiveTransferProgress) {
        if (progress.isActive) {
            val pct = (progress.overallFraction * 100f).toInt().coerceIn(0, 100)
            val speed = TransferFormatters.formatSpeed(progress.speedBytesPerSecond)
            val dir = if (progress.direction.name == "SEND") "Sending" else "Receiving"
            TransferForegroundService.startOrUpdate(
                context = appContext,
                title = "$dir ${progress.currentFileIndex}/${progress.totalFiles}: ${progress.currentFileName}",
                subtitle = "$pct% • $speed • ETA ${TransferFormatters.formatEta(progress.etaSeconds)}",
                progressPercent = if (progress.status == TransferStatus.TRANSFERRING) pct else -1,
                showCancel = true
            )
        }
    }

    // --- History & Settings ---

    fun removeHistoryEntry(id: String) = historyStore.removeEntry(id)

    fun clearHistory() = historyStore.clearAll()

    fun resolveOpenFileUri(savedPath: String): Uri? = fileStorage.getContentUriForPath(savedPath)

    fun updateDeviceName(name: String) {
        settingsStore.update { it.copy(deviceName = name) }
        if (_isReceivingServerRunning.value) refreshReceivePairingPayload()
        if (_isSenderHosting.value) refreshSenderPairingPayload()
    }

    fun updateTransferPort(port: Int) {
        settingsStore.update { it.copy(transferPort = port) }
        if (_isReceivingServerRunning.value) {
            stopReceivingServer()
            startReceivingServer()
        }
    }

    fun updateThemeMode(mode: ThemeMode) = settingsStore.update { it.copy(themeMode = mode) }

    fun updateSha256Requirement(required: Boolean) = settingsStore.update { it.copy(requireSha256Verification = required) }

    fun updateValidatedResume(enabled: Boolean) = settingsStore.update { it.copy(enableValidatedResume = enabled) }

    fun setCustomReceiveFolder(treeUri: Uri?) {
        if (treeUri == null) {
            settingsStore.update { it.copy(receiveFolderUri = null, receiveFolderLabel = "App Downloads/ZentoraDrop") }
            return
        }
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val label = docId?.substringAfter(':')?.takeIf { it.isNotBlank() } ?: treeUri.lastPathSegment ?: "Custom Folder"
        settingsStore.update { it.copy(receiveFolderUri = treeUri.toString(), receiveFolderLabel = label) }
        postMessage("Receive folder updated to $label")
    }

    private fun generateSessionToken(): String = (100_000 + SecureRandom().nextInt(900_000)).toString()

    override fun onCleared() {
        TransferForegroundService.onCancelRequested = null
        audioPlayer.stop()
        cancelActiveTransfer()
        stopSenderQrSession()
        stopReceivingServer()
        wifiDirectManager.unregister()
        super.onCleared()
    }
}
