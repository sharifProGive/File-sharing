package com.zentora.drop.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zentora.drop.model.PairingPayload
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.network.PermissionsHelper
import com.zentora.drop.ui.components.BottomNavTab
import com.zentora.drop.ui.components.FloatingSendReceiveBar
import com.zentora.drop.ui.components.IncomingApprovalDialog
import com.zentora.drop.ui.components.SelectionSummaryStrip
import com.zentora.drop.ui.components.ZentoraBottomNavBar
import com.zentora.drop.ui.components.ZentoraBrandMark
import com.zentora.drop.ui.screens.AppsCategoryView
import com.zentora.drop.ui.screens.DownloadsCategoryView
import com.zentora.drop.ui.screens.FavoritesScreen
import com.zentora.drop.ui.screens.FilesCategoryView
import com.zentora.drop.ui.screens.HistoryCategoryView
import com.zentora.drop.ui.screens.MusicCategoryView
import com.zentora.drop.ui.screens.NearbyScreen
import com.zentora.drop.ui.screens.PhotosCategoryView
import com.zentora.drop.ui.screens.PreparationsScreen
import com.zentora.drop.ui.screens.ProfileScreen
import com.zentora.drop.ui.screens.ReceiveFlowScreen
import com.zentora.drop.ui.screens.SendConnectionScreen
import com.zentora.drop.ui.screens.SendSelectionScreen
import com.zentora.drop.ui.screens.SplashScreen
import com.zentora.drop.ui.screens.TransferProgressScreen
import com.zentora.drop.ui.screens.VideosCategoryView
import com.zentora.drop.ui.theme.LocalZentoraColors
import com.zentora.drop.ui.theme.ZentoraDropTheme
import com.zentora.drop.viewmodel.ZentoraDropViewModel

enum class LibraryCategoryTab(val label: String) {
    HISTORY("HISTORY"),
    DOWNLOADS("DOWNLOADS"),
    APPS("APPS"),
    PHOTOS("PHOTOS"),
    MUSIC("MUSIC"),
    VIDEOS("VIDEOS"),
    FILES("FILES")
}

private enum class AppRoute {
    SPLASH,
    MAIN_HOME,
    SEND_SELECT,
    SEND_CONNECT,
    RECEIVE_FLOW,
    PREPARATIONS,
    TRANSFER_PROGRESS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZentoraDropApp(
    viewModel: ZentoraDropViewModel = viewModel()
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val isLoadingLibrary by viewModel.isLoadingLibrary.collectAsStateWithLifecycle()
    val selectedMap by viewModel.selectedMap.collectAsStateWithLifecycle()
    val historyEntries by viewModel.history.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val audioPlayback by viewModel.audioPlayback.collectAsStateWithLifecycle()
    val activeTransfer by viewModel.activeTransfer.collectAsStateWithLifecycle()
    val isReceivingServerRunning by viewModel.isReceivingServerRunning.collectAsStateWithLifecycle()
    val receivePairingPayload by viewModel.receivePairingPayload.collectAsStateWithLifecycle()
    val senderPairingPayload by viewModel.senderPairingPayload.collectAsStateWithLifecycle()
    val senderStatusMessage by viewModel.senderStatusMessage.collectAsStateWithLifecycle()
    val highSpeedModeEnabled by viewModel.highSpeedModeEnabled.collectAsStateWithLifecycle()
    val pendingOffer by viewModel.pendingOffer.collectAsStateWithLifecycle()
    val wifiDirectSupported by viewModel.wifiDirectSupported.collectAsStateWithLifecycle()
    val wifiDirectEnabled by viewModel.wifiDirectEnabled.collectAsStateWithLifecycle()
    val wifiDirectDiscovering by viewModel.wifiDirectDiscovering.collectAsStateWithLifecycle()
    val wifiDirectPeers by viewModel.wifiDirectPeers.collectAsStateWithLifecycle()
    val wifiDirectConnection by viewModel.wifiDirectConnection.collectAsStateWithLifecycle()
    val wifiDirectStatus by viewModel.wifiDirectStatus.collectAsStateWithLifecycle()
    val hotspotInfo by viewModel.hotspotInfo.collectAsStateWithLifecycle()
    val permissionItems by viewModel.permissionItems.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

    var currentRoute by rememberSaveable { mutableStateOf(AppRoute.SPLASH) }
    var currentBottomTab by rememberSaveable { mutableStateOf(BottomNavTab.LIBRARY) }
    var currentCategory by rememberSaveable { mutableStateOf(LibraryCategoryTab.APPS) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showTransferHubSheet by remember { mutableStateOf(false) }
    var prepReturnRoute by rememberSaveable { mutableStateOf(AppRoute.MAIN_HOME) }

    val snackbarHostState = remember { SnackbarHostState() }

    // SAF & Android Photo Picker Launchers (Zero broad storage permissions!)
    val pickSafFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importPickerUris(uris, autoSelect = true)
    }

    val linkSafFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) viewModel.linkSafLibraryFolder(treeUri)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importPickerUris(uris, autoSelect = true)
    }

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBannerMessage()
    }

    // Automatically open Transfer Progress screen when real data transfer starts
    LaunchedEffect(activeTransfer.status) {
        if (activeTransfer.status == TransferStatus.TRANSFERRING || activeTransfer.status == TransferStatus.VERIFYING) {
            if (currentRoute != AppRoute.TRANSFER_PROGRESS && currentRoute != AppRoute.SPLASH) {
                currentRoute = AppRoute.TRANSFER_PROGRESS
            }
        }
    }

    val launchSendExperience: () -> Unit = {
        if (selectedMap.isEmpty()) {
            currentRoute = AppRoute.SEND_SELECT
        } else {
            if (viewModel.startSenderQrSession()) {
                currentRoute = AppRoute.SEND_CONNECT
            }
        }
    }

    val launchReceiveExperience: () -> Unit = {
        currentRoute = AppRoute.RECEIVE_FLOW
    }

    ZentoraDropTheme(themeMode = settings.themeMode) {
        val zColors = LocalZentoraColors.current

        // Global incoming approval dialog when not already displaying inline on ReceiveFlowScreen
        val offer = pendingOffer
        if (offer != null && currentRoute != AppRoute.RECEIVE_FLOW) {
            IncomingApprovalDialog(
                offer = offer,
                onAccept = { viewModel.respondToIncomingOffer(true) },
                onDecline = { viewModel.respondToIncomingOffer(false) }
            )
        }

        // Center Transfer Pill Bottom Sheet (Quick Send / Receive / Preparations / Active Progress)
        if (showTransferHubSheet) {
            ModalBottomSheet(onDismissRequest = { showTransferHubSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Zentora Drop Transfer Hub", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (selectedMap.isEmpty()) {
                            "Choose files to send via QR / Wi-Fi Direct, or start receiving."
                        } else {
                            "${selectedMap.size} file(s) staged and ready to send."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                showTransferHubSheet = false
                                launchSendExperience()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = zColors.transferGreen,
                                contentColor = zColors.onTransferGreen
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("hub_send_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Send", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                showTransferHubSheet = false
                                launchReceiveExperience()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("hub_receive_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Receive", fontWeight = FontWeight.Bold)
                        }
                    }
                    if (activeTransfer.status != TransferStatus.IDLE) {
                        OutlinedButton(
                            onClick = {
                                showTransferHubSheet = false
                                currentRoute = AppRoute.TRANSFER_PROGRESS
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Active Transfer Progress")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showTransferHubSheet = false
                            prepReturnRoute = AppRoute.MAIN_HOME
                            currentRoute = AppRoute.PREPARATIONS
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Icon(Icons.Filled.Security, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Device Preparation & Permissions")
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }

        when (currentRoute) {
            AppRoute.SPLASH -> SplashScreen(
                onFinished = { currentRoute = AppRoute.MAIN_HOME }
            )

            AppRoute.SEND_SELECT -> SendSelectionScreen(
                library = library,
                selectedMap = selectedMap,
                thumbnailLoader = viewModel.thumbnailLoader,
                onToggleSelectApp = viewModel::toggleSelectApp,
                onToggleSelectMedia = viewModel::toggleSelectMedia,
                onPickSafFiles = { pickSafFilesLauncher.launch(arrayOf("*/*")) },
                onPickVisualMedia = {
                    photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
                onClearSelection = viewModel::clearSelection,
                onContinue = {
                    if (viewModel.startSenderQrSession()) {
                        currentRoute = AppRoute.SEND_CONNECT
                    }
                },
                onBack = { currentRoute = AppRoute.MAIN_HOME }
            )

            AppRoute.SEND_CONNECT -> SendConnectionScreen(
                deviceName = settings.deviceName,
                selectedCount = selectedMap.size,
                selectedTotalBytes = selectedMap.values.sumOf { it.sizeBytes },
                pairingPayload = senderPairingPayload,
                connectionStatus = senderStatusMessage,
                is5GhzSupported = viewModel.hotspotManager.is5GhzSupported,
                highSpeedEnabled = highSpeedModeEnabled,
                hotspotInfo = hotspotInfo,
                isHotspotSupported = viewModel.hotspotManager.isLocalHotspotSupported,
                defaultPort = settings.transferPort,
                onToggleHighSpeed = viewModel::setHighSpeedMode,
                onToggleHotspot = viewModel::toggleLocalHotspot,
                onScanReceiverQr = viewModel::handleScannedQrInSend,
                onManualReceiverSubmit = { ip, port, token, name ->
                    viewModel.setManualTarget(ip, port, token, name, PairingPayload.ROLE_RECEIVER)
                },
                onStartDirectPush = {
                    viewModel.startDirectPushTransfer()
                    currentRoute = AppRoute.TRANSFER_PROGRESS
                },
                onCopyPairingUri = viewModel::postMessage,
                onCancel = {
                    viewModel.stopSenderQrSession()
                    currentRoute = AppRoute.MAIN_HOME
                }
            )

            AppRoute.RECEIVE_FLOW -> ReceiveFlowScreen(
                settings = settings,
                isServerRunning = isReceivingServerRunning,
                pairingPayload = receivePairingPayload,
                hotspotInfo = hotspotInfo,
                isHotspotSupported = viewModel.hotspotManager.isLocalHotspotSupported,
                wifiDirectConnection = wifiDirectConnection,
                pendingOffer = pendingOffer,
                onStartReceiving = viewModel::startReceivingServer,
                onStopReceiving = viewModel::stopReceivingServer,
                onToggleHotspot = viewModel::toggleLocalHotspot,
                onScanSenderQr = viewModel::handleScannedQrInReceive,
                onManualConnectToSender = { ip, port, token, name ->
                    viewModel.setManualTarget(ip, port, token, name, PairingPayload.ROLE_SENDER)
                },
                onAcceptOffer = { viewModel.respondToIncomingOffer(true) },
                onRejectOffer = { viewModel.respondToIncomingOffer(false) },
                onOpenPreparations = {
                    prepReturnRoute = AppRoute.RECEIVE_FLOW
                    currentRoute = AppRoute.PREPARATIONS
                },
                onCopyMessage = viewModel::postMessage,
                onBack = { currentRoute = AppRoute.MAIN_HOME }
            )

            AppRoute.PREPARATIONS -> PreparationsScreen(
                permissionItems = permissionItems,
                onRefreshPermissions = viewModel::refreshPermissions,
                onLinkSafFolder = viewModel::linkSafLibraryFolder,
                onContinue = { currentRoute = prepReturnRoute },
                onBack = { currentRoute = prepReturnRoute }
            )

            AppRoute.TRANSFER_PROGRESS -> TransferProgressScreen(
                progress = activeTransfer,
                onCancel = viewModel::cancelActiveTransfer,
                onDone = {
                    viewModel.dismissCompletedTransfer()
                    currentRoute = AppRoute.MAIN_HOME
                },
                onOpenHistory = {
                    viewModel.dismissCompletedTransfer()
                    currentBottomTab = BottomNavTab.LIBRARY
                    currentCategory = LibraryCategoryTab.HISTORY
                    currentRoute = AppRoute.MAIN_HOME
                }
            )

            AppRoute.MAIN_HOME -> {
                BackHandler(enabled = currentBottomTab != BottomNavTab.LIBRARY) {
                    currentBottomTab = BottomNavTab.LIBRARY
                }

                val selectedIds = selectedMap.keys
                val selectedTotalBytes = selectedMap.values.sumOf { it.sizeBytes }
                val favoriteUris = remember(favorites) { favorites.map { it.uriString }.toSet() }

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        // Branded Zentora Sapphire-to-Violet Header + Scrollable 7 Category Tabs
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(zColors.headerStart, zColors.headerEnd)
                                    )
                                )
                                .statusBarsPadding()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ZentoraBrandMark(modifier = Modifier.size(32.dp))
                                    Column {
                                        Text(
                                            text = "Zentora Drop",
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                        Text(
                                            text = when (currentBottomTab) {
                                                BottomNavTab.LIBRARY -> "ZENTORA CLC"
                                                BottomNavTab.FAVORITES -> "FAVORITES"
                                                BottomNavTab.NEARBY -> "NEARBY RADAR"
                                                BottomNavTab.PROFILE -> "DEVICE PROFILE"
                                                BottomNavTab.TRANSFER -> "TRANSFER"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.72f)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { showTransferHubSheet = true },
                                        modifier = Modifier.testTag("top_bar_qr_shortcut")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCode2,
                                            contentDescription = "Quick connection and QR transfer",
                                            tint = Color.White
                                        )
                                    }

                                    Box {
                                        IconButton(
                                            onClick = { showOverflowMenu = true },
                                            modifier = Modifier.testTag("top_bar_menu_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Menu,
                                                contentDescription = "Menu",
                                                tint = Color.White
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showOverflowMenu,
                                            onDismissRequest = { showOverflowMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Device Preparations") },
                                                leadingIcon = { Icon(Icons.Filled.Security, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    prepReturnRoute = AppRoute.MAIN_HOME
                                                    currentRoute = AppRoute.PREPARATIONS
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Refresh Local Media") },
                                                leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    viewModel.refreshLibrary()
                                                }
                                            )
                                            if (activeTransfer.status != TransferStatus.IDLE) {
                                                DropdownMenuItem(
                                                    text = { Text("Transfer Progress") },
                                                    leadingIcon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        currentRoute = AppRoute.TRANSFER_PROGRESS
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (currentBottomTab == BottomNavTab.LIBRARY) {
                                ScrollableTabRow(
                                    selectedTabIndex = currentCategory.ordinal,
                                    containerColor = Color.Transparent,
                                    contentColor = Color.White,
                                    edgePadding = 8.dp,
                                    divider = {},
                                    indicator = { tabPositions ->
                                        if (currentCategory.ordinal < tabPositions.size) {
                                            TabRowDefaults.SecondaryIndicator(
                                                modifier = Modifier.tabIndicatorOffset(tabPositions[currentCategory.ordinal]),
                                                height = 3.dp,
                                                color = zColors.transferGreen
                                            )
                                        }
                                    }
                                ) {
                                    LibraryCategoryTab.entries.forEach { tab ->
                                        val selected = currentCategory == tab
                                        Tab(
                                            selected = selected,
                                            onClick = { currentCategory = tab },
                                            modifier = Modifier.testTag("category_tab_${tab.name.lowercase()}"),
                                            text = {
                                                Text(
                                                    text = tab.label,
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.68f)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    bottomBar = {
                        ZentoraBottomNavBar(
                            currentTab = currentBottomTab,
                            hasActiveTransfer = activeTransfer.isActive,
                            selectedCount = selectedMap.size,
                            onSelectTab = { tab ->
                                if (tab == BottomNavTab.TRANSFER) {
                                    if (activeTransfer.isActive) {
                                        currentRoute = AppRoute.TRANSFER_PROGRESS
                                    } else {
                                        showTransferHubSheet = true
                                    }
                                } else {
                                    currentBottomTab = tab
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(innerPadding)
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Live active transfer banner if user navigated away from TransferProgressScreen
                            if (activeTransfer.isActive) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(zColors.transferGreenContainer)
                                        .clickable { currentRoute = AppRoute.TRANSFER_PROGRESS }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Transfer in progress: ${(activeTransfer.overallFraction * 100).toInt()}% • Tap to view",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = zColors.transferGreen
                                    )
                                    Icon(Icons.Filled.Speed, contentDescription = null, tint = zColors.transferGreen, modifier = Modifier.size(18.dp))
                                }
                            }

                            if (selectedMap.isNotEmpty() && (currentBottomTab == BottomNavTab.LIBRARY || currentBottomTab == BottomNavTab.FAVORITES)) {
                                SelectionSummaryStrip(
                                    selectedCount = selectedMap.size,
                                    totalBytes = selectedTotalBytes,
                                    onClear = viewModel::clearSelection
                                )
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                when (currentBottomTab) {
                                    BottomNavTab.LIBRARY -> {
                                        if (isLoadingLibrary && library.apps.isEmpty()) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                            }
                                        } else {
                                            when (currentCategory) {
                                                LibraryCategoryTab.HISTORY -> HistoryCategoryView(
                                                    entries = historyEntries,
                                                    onRemoveEntry = viewModel::removeHistoryEntry,
                                                    onResolveOpenUri = viewModel::resolveOpenFileUri,
                                                    onPostMessage = viewModel::postMessage
                                                )

                                                LibraryCategoryTab.DOWNLOADS -> DownloadsCategoryView(
                                                    downloads = library.downloads,
                                                    selectedIds = selectedIds,
                                                    favoriteUris = favoriteUris,
                                                    onToggleSelect = viewModel::toggleSelectMedia,
                                                    onToggleSelectAll = viewModel::toggleSelectGroup,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onLinkFolder = { linkSafFolderLauncher.launch(null) },
                                                    onPickFiles = { pickSafFilesLauncher.launch(arrayOf("*/*")) }
                                                )

                                                LibraryCategoryTab.APPS -> AppsCategoryView(
                                                    apps = library.apps,
                                                    selectedIds = selectedIds,
                                                    thumbnailLoader = viewModel.thumbnailLoader,
                                                    onToggleSelectApp = viewModel::toggleSelectApp,
                                                    onToggleSelectAll = viewModel::toggleSelectGroup
                                                )

                                                LibraryCategoryTab.PHOTOS -> PhotosCategoryView(
                                                    photos = library.photos,
                                                    selectedIds = selectedIds,
                                                    thumbnailLoader = viewModel.thumbnailLoader,
                                                    onToggleSelect = viewModel::toggleSelectMedia,
                                                    onToggleSelectGroup = viewModel::toggleSelectGroup,
                                                    onPickPhotos = {
                                                        photoPickerLauncher.launch(
                                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                        )
                                                    },
                                                    onLinkFolder = { linkSafFolderLauncher.launch(null) }
                                                )

                                                LibraryCategoryTab.MUSIC -> MusicCategoryView(
                                                    tracks = library.music,
                                                    selectedIds = selectedIds,
                                                    favoriteUris = favoriteUris,
                                                    playbackState = audioPlayback,
                                                    onTogglePlay = viewModel::toggleAudioPreview,
                                                    onStopPlay = viewModel::stopAudioPreview,
                                                    onToggleSelect = viewModel::toggleSelectMedia,
                                                    onToggleSelectAll = viewModel::toggleSelectGroup,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onLinkFolder = { linkSafFolderLauncher.launch(null) },
                                                    onPickFiles = { pickSafFilesLauncher.launch(arrayOf("audio/*")) }
                                                )

                                                LibraryCategoryTab.VIDEOS -> VideosCategoryView(
                                                    videos = library.videos,
                                                    selectedIds = selectedIds,
                                                    favoriteUris = favoriteUris,
                                                    thumbnailLoader = viewModel.thumbnailLoader,
                                                    onToggleSelect = viewModel::toggleSelectMedia,
                                                    onToggleSelectGroup = viewModel::toggleSelectGroup,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onPickVideos = {
                                                        photoPickerLauncher.launch(
                                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                                        )
                                                    },
                                                    onLinkFolder = { linkSafFolderLauncher.launch(null) }
                                                )

                                                LibraryCategoryTab.FILES -> FilesCategoryView(
                                                    snapshot = library,
                                                    selectedIds = selectedIds,
                                                    favoriteUris = favoriteUris,
                                                    onToggleSelect = viewModel::toggleSelectMedia,
                                                    onToggleSelectAll = viewModel::toggleSelectGroup,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onLinkFolder = { linkSafFolderLauncher.launch(null) },
                                                    onPickFiles = { pickSafFilesLauncher.launch(arrayOf("*/*")) }
                                                )
                                            }
                                        }
                                    }

                                    BottomNavTab.FAVORITES -> FavoritesScreen(
                                        favorites = favorites,
                                        selectedIds = selectedIds,
                                        onToggleSelect = viewModel::toggleSelectItem,
                                        onRemoveFavorite = viewModel::removeFavorite,
                                        onOpenSendFlow = launchSendExperience
                                    )

                                    BottomNavTab.NEARBY -> NearbyScreen(
                                        wifiDirectSupported = wifiDirectSupported,
                                        wifiDirectEnabled = wifiDirectEnabled,
                                        wifiDirectDiscovering = wifiDirectDiscovering,
                                        wifiDirectPeers = wifiDirectPeers,
                                        wifiDirectConnection = wifiDirectConnection,
                                        wifiDirectStatus = wifiDirectStatus,
                                        hotspotInfo = hotspotInfo,
                                        isHotspotSupported = viewModel.hotspotManager.isLocalHotspotSupported,
                                        hasWifiPermissions = PermissionsHelper.hasWifiTransferPermissions(context),
                                        onOpenPreparations = {
                                            prepReturnRoute = AppRoute.MAIN_HOME
                                            currentRoute = AppRoute.PREPARATIONS
                                        },
                                        onStartDiscovery = viewModel::startWifiDirectDiscovery,
                                        onStopDiscovery = viewModel::stopWifiDirectDiscovery,
                                        onConnectPeer = viewModel::connectToWifiDirectPeer,
                                        onToggleHotspot = viewModel::toggleLocalHotspot,
                                        onOpenReceiveScreen = launchReceiveExperience
                                    )

                                    BottomNavTab.PROFILE -> ProfileScreen(
                                        settings = settings,
                                        storageOverview = library.storageOverview,
                                        transferCount = historyEntries.size,
                                        onUpdateDeviceName = viewModel::updateDeviceName,
                                        onUpdatePort = viewModel::updateTransferPort,
                                        onUpdateTheme = viewModel::updateThemeMode,
                                        onUpdateSha256 = viewModel::updateSha256Requirement,
                                        onUpdateResume = viewModel::updateValidatedResume,
                                        onPickReceiveFolder = viewModel::setCustomReceiveFolder,
                                        onOpenPreparations = {
                                            prepReturnRoute = AppRoute.MAIN_HOME
                                            currentRoute = AppRoute.PREPARATIONS
                                        }
                                    )

                                    BottomNavTab.TRANSFER -> Unit
                                }
                            }
                        }

                        // Floating Dual SEND & RECEIVE Transfer-Green Pills on Library & Favorites
                        if (currentBottomTab == BottomNavTab.LIBRARY || currentBottomTab == BottomNavTab.FAVORITES) {
                            FloatingSendReceiveBar(
                                selectedCount = selectedMap.size,
                                selectedTotalBytes = selectedTotalBytes,
                                onSendClick = launchSendExperience,
                                onReceiveClick = launchReceiveExperience,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }
}
