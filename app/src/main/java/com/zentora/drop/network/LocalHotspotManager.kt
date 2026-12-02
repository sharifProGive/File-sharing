package com.zentora.drop.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.zentora.drop.model.HotspotInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

class LocalHotspotManager(private val context: Context) {

    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    private val _hotspotInfo = MutableStateFlow(HotspotInfo())
    val hotspotInfo: StateFlow<HotspotInfo> = _hotspotInfo.asStateFlow()

    val isLocalHotspotSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && wifiManager != null

    val is5GhzSupported: Boolean
        get() = runCatching { wifiManager?.is5GHzBandSupported == true }.getOrDefault(false)

    val isWifiEnabled: Boolean
        get() = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    fun startHotspot(onStarted: (HotspotInfo) -> Unit = {}, onError: (String) -> Unit = {}) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            val msg = "Local-only hotspot fallback requires Android 8.0 (API 26) or newer."
            _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = msg)
            onError(msg)
            return
        }
        val mgr = wifiManager
        if (mgr == null) {
            val msg = "Wi-Fi hardware service unavailable."
            _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = msg)
            onError(msg)
            return
        }

        stopHotspot()
        _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = "Starting local-only hotspot...")

        try {
            mgr.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation?) {
                        super.onStarted(res)
                        reservation = res
                        val (ssid, passphrase) = extractCredentials(res)
                        val ip = resolvePreferredLocalIp()
                        val info = HotspotInfo(
                            ssid = ssid,
                            passphrase = passphrase,
                            hostIp = ip,
                            isActive = true,
                            statusMessage = "Local hotspot active — peers can join $ssid"
                        )
                        _hotspotInfo.value = info
                        onStarted(info)
                    }

                    override fun onStopped() {
                        super.onStopped()
                        reservation = null
                        _hotspotInfo.value = HotspotInfo(
                            isActive = false,
                            statusMessage = "Local hotspot stopped by system"
                        )
                    }

                    override fun onFailed(reason: Int) {
                        super.onFailed(reason)
                        reservation = null
                        val reasonMsg = when (reason) {
                            ERROR_NO_CHANNEL -> "No available Wi-Fi channel for local hotspot."
                            ERROR_GENERIC -> "Local hotspot failed to start. Check Wi-Fi and permissions."
                            ERROR_INCOMPATIBLE_MODE -> "Turn off system tethering or conflicting hotspot mode first."
                            ERROR_TETHERING_DISALLOWED -> "Hotspot is restricted by device policy."
                            else -> "Local hotspot failed (code $reason)."
                        }
                        _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = reasonMsg)
                        onError(reasonMsg)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (se: SecurityException) {
            val msg = "Grant Nearby Wi-Fi Devices / Location permission to start local hotspot."
            _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = msg)
            onError(msg)
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to start local-only hotspot."
            _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = msg)
            onError(msg)
        }
    }

    fun stopHotspot() {
        runCatching { reservation?.close() }
        reservation = null
        _hotspotInfo.value = HotspotInfo(isActive = false, statusMessage = null)
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation?): Pair<String, String> {
        if (res == null) return "" to ""
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val config = res.softApConfiguration
            val ssid = config.ssid?.removeSurrounding("\"") ?: "ZentoraHotspot"
            val pass = config.passphrase ?: ""
            ssid to pass
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val config = res.wifiConfiguration
            val ssid = config?.SSID?.removeSurrounding("\"") ?: "ZentoraHotspot"
            val pass = config?.preSharedKey ?: ""
            ssid to pass
        } else {
            "" to ""
        }
    }

    companion object {
        fun resolvePreferredLocalIp(): String {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                val candidates = mutableListOf<Pair<Int, String>>()
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name.lowercase()
                    val priority = when {
                        name.startsWith("p2p") -> 1
                        name.startsWith("ap") || name.startsWith("swlan") -> 2
                        name.startsWith("wlan") -> 3
                        name.startsWith("eth") -> 4
                        else -> 5
                    }
                    for (addr in ni.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress
                            if (!host.isNullOrBlank()) {
                                candidates.add(priority to host)
                            }
                        }
                    }
                }
                candidates.minByOrNull { it.first }?.second ?: "192.168.49.1"
            }.getOrDefault("192.168.49.1")
        }
    }
}
