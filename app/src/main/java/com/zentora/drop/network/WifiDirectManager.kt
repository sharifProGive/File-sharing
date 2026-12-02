package com.zentora.drop.network

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import com.zentora.drop.model.WifiDirectConnectionState
import com.zentora.drop.model.WifiDirectPeer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WifiDirectManager(private val context: Context) {

    private val p2pManager: WifiP2pManager? =
        context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val channel: WifiP2pManager.Channel? =
        p2pManager?.initialize(context.applicationContext, Looper.getMainLooper(), null)

    private val _isSupported = MutableStateFlow(p2pManager != null && channel != null)
    val isSupported: StateFlow<Boolean> = _isSupported.asStateFlow()

    private val _isP2pEnabled = MutableStateFlow(false)
    val isP2pEnabled: StateFlow<Boolean> = _isP2pEnabled.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _peers = MutableStateFlow<List<WifiDirectPeer>>(emptyList())
    val peers: StateFlow<List<WifiDirectPeer>> = _peers.asStateFlow()

    private val _connectionState = MutableStateFlow(WifiDirectConnectionState())
    val connectionState: StateFlow<WifiDirectConnectionState> = _connectionState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Wi-Fi Direct ready")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private var receiverRegistered = false

    private val intentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
    }

    private val peerListListener = WifiP2pManager.PeerListListener { peerList: WifiP2pDeviceList? ->
        val mapped = peerList?.deviceList?.map { device ->
            WifiDirectPeer(
                deviceName = device.deviceName?.ifBlank { device.deviceAddress } ?: "Unknown Peer",
                deviceAddress = device.deviceAddress ?: "",
                statusCode = device.status,
                isGroupOwner = device.isGroupOwner
            )
        }?.sortedBy { it.deviceName.lowercase() } ?: emptyList()
        _peers.value = mapped
        _statusMessage.value = if (mapped.isEmpty()) {
            "Scanning Wi-Fi Direct — no nearby peers found yet"
        } else {
            "Found ${mapped.size} nearby Wi-Fi Direct device(s)"
        }
    }

    private val connectionInfoListener = WifiP2pManager.ConnectionInfoListener { info: WifiP2pInfo? ->
        val address = info?.groupOwnerAddress?.hostAddress
        val formed = info?.groupFormed == true
        val isOwner = info?.isGroupOwner == true
        _connectionState.value = WifiDirectConnectionState(
            groupFormed = formed,
            isGroupOwner = isOwner,
            groupOwnerAddress = address
        )
        if (formed) {
            _statusMessage.value = if (isOwner) {
                "Wi-Fi Direct group active (Owner: ${address ?: "192.168.49.1"})"
            } else {
                "Connected to Wi-Fi Direct peer (${address ?: "unknown IP"})"
            }
        }
    }

    private val p2pReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    val enabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    _isP2pEnabled.value = enabled
                    _statusMessage.value = if (enabled) {
                        "Wi-Fi Direct enabled"
                    } else {
                        "Wi-Fi Direct is disabled — enable Wi-Fi on device"
                    }
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    val mgr = p2pManager ?: return
                    val ch = channel ?: return
                    runCatching { mgr.requestPeers(ch, peerListListener) }
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val mgr = p2pManager ?: return
                    val ch = channel ?: return
                    @Suppress("DEPRECATION")
                    val networkInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    }
                    if (networkInfo?.isConnected == true) {
                        runCatching { mgr.requestConnectionInfo(ch, connectionInfoListener) }
                    } else {
                        _connectionState.value = WifiDirectConnectionState()
                    }
                }
            }
        }
    }

    fun register() {
        if (receiverRegistered || p2pManager == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.applicationContext.registerReceiver(p2pReceiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.applicationContext.registerReceiver(p2pReceiver, intentFilter)
        }
        receiverRegistered = true
        requestConnectionInfo()
    }

    fun unregister() {
        if (!receiverRegistered) return
        runCatching { context.applicationContext.unregisterReceiver(p2pReceiver) }
        receiverRegistered = false
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        val mgr = p2pManager
        val ch = channel
        if (mgr == null || ch == null) {
            _statusMessage.value = "Wi-Fi Direct hardware not supported on this device"
            return
        }
        _isDiscovering.value = true
        _statusMessage.value = "Starting Wi-Fi Direct peer discovery..."
        try {
            mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _statusMessage.value = "Discovering nearby Wi-Fi Direct devices..."
                    runCatching { mgr.requestPeers(ch, peerListListener) }
                }

                override fun onFailure(reason: Int) {
                    _isDiscovering.value = false
                    _statusMessage.value = "Discovery failed: ${reasonToMessage(reason)}"
                }
            })
        } catch (se: SecurityException) {
            _isDiscovering.value = false
            _statusMessage.value = "Missing Wi-Fi Direct permission: ${se.message}"
        }
    }

    fun stopDiscovery() {
        val mgr = p2pManager ?: return
        val ch = channel ?: return
        _isDiscovering.value = false
        mgr.stopPeerDiscovery(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _statusMessage.value = "Wi-Fi Direct scan stopped"
            }

            override fun onFailure(reason: Int) {
                _statusMessage.value = "Stop scan returned: ${reasonToMessage(reason)}"
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String, onError: (String) -> Unit = {}) {
        val mgr = p2pManager
        val ch = channel
        if (mgr == null || ch == null) {
            onError("Wi-Fi Direct unavailable on this device.")
            return
        }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }
        _statusMessage.value = "Connecting to Wi-Fi Direct peer $deviceAddress..."
        try {
            mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _statusMessage.value = "Wi-Fi Direct invitation sent"
                }

                override fun onFailure(reason: Int) {
                    val msg = "Wi-Fi Direct connect failed: ${reasonToMessage(reason)}"
                    _statusMessage.value = msg
                    onError(msg)
                }
            })
        } catch (se: SecurityException) {
            val msg = "Grant Nearby Wi-Fi Devices / Location permission first."
            _statusMessage.value = msg
            onError(msg)
        }
    }

    @SuppressLint("MissingPermission")
    fun createReceiverGroup(onError: (String) -> Unit = {}) {
        val mgr = p2pManager
        val ch = channel
        if (mgr == null || ch == null) {
            onError("Wi-Fi Direct unavailable.")
            return
        }
        try {
            mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _statusMessage.value = "Wi-Fi Direct receiver group created"
                    requestConnectionInfo()
                }

                override fun onFailure(reason: Int) {
                    val msg = "Group creation failed: ${reasonToMessage(reason)}"
                    _statusMessage.value = msg
                    onError(msg)
                }
            })
        } catch (se: SecurityException) {
            val msg = "Permission required for Wi-Fi Direct group."
            _statusMessage.value = msg
            onError(msg)
        }
    }

    fun removeGroup() {
        val mgr = p2pManager ?: return
        val ch = channel ?: return
        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _connectionState.value = WifiDirectConnectionState()
                _statusMessage.value = "Wi-Fi Direct group closed"
            }

            override fun onFailure(reason: Int) {
                _connectionState.value = WifiDirectConnectionState()
            }
        })
    }

    fun requestConnectionInfo() {
        val mgr = p2pManager ?: return
        val ch = channel ?: return
        runCatching { mgr.requestConnectionInfo(ch, connectionInfoListener) }
    }

    private fun reasonToMessage(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct is unsupported on this device"
        WifiP2pManager.BUSY -> "Wi-Fi framework is busy, retry shortly"
        WifiP2pManager.ERROR -> "Internal Wi-Fi P2P error (ensure Wi-Fi and Location/Nearby are enabled)"
        else -> "Error code $reason"
    }
}
