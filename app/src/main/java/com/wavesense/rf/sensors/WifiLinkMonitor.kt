package com.wavesense.rf.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.wavesense.rf.model.LinkMotionAnalysis
import com.wavesense.rf.physics.FresnelMotionDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * High-rate (10 Hz) monitor for the active Wi-Fi connection.
 * Reading WifiInfo on the active link is unthrottled by Android's background Wi-Fi scan limits,
 * enabling real-time RSSI variance & Fresnel-zone motion perturbation analysis.
 */
class WifiLinkMonitor(
    context: Context,
    private val detector: FresnelMotionDetector = FresnelMotionDetector()
) {
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _analysis = MutableStateFlow(LinkMotionAnalysis())
    val analysis: StateFlow<LinkMotionAnalysis> = _analysis.asStateFlow()

    @Volatile
    private var latestCallbackWifiInfo: WifiInfo? = null

    @Volatile
    private var latestRttDistanceMeters: Double? = null

    private var pollingJob: Job? = null
    private var callbackRegistered = false

    private val networkCallback: ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    val info = networkCapabilities.transportInfo as? WifiInfo
                    if (info != null) {
                        latestCallbackWifiInfo = info
                    }
                }

                override fun onLost(network: Network) {
                    latestCallbackWifiInfo = null
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    latestCallbackWifiInfo = null
                }
            }
        }

    fun updateRttDistance(bssid: String?, distanceMeters: Double?) {
        val currentBssid = _analysis.value.connectedBssid
        if (bssid != null && currentBssid != null && bssid.equals(currentBssid, ignoreCase = true)) {
            latestRttDistanceMeters = distanceMeters
        }
    }

    fun lockCalmBaseline() {
        detector.lockCalmBaseline()
    }

    fun clearBaseline() {
        detector.clearBaseline()
    }

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (pollingJob?.isActive == true) return

        registerNetworkCallbackSafe()

        pollingJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val info = readCurrentWifiInfo()
                if (info != null && info.rssi in -115..-5) {
                    val rawSsid = info.ssid?.trim('"')?.takeIf {
                        it.isNotBlank() && it != "<unknown ssid>"
                    } ?: "Connected Wi-Fi"
                    val bssid = info.bssid?.takeIf { it != "02:00:00:00:00:00" }
                    val freq = if (info.frequency > 0) info.frequency else 2412
                    val speed = info.linkSpeed.coerceAtLeast(0)

                    val result = detector.addSample(
                        rawDbm = info.rssi.toDouble(),
                        timestampMs = System.currentTimeMillis(),
                        connectedSsid = rawSsid,
                        connectedBssid = bssid,
                        frequencyMhz = freq,
                        linkSpeedMbps = speed,
                        rttDistanceMeters = latestRttDistanceMeters
                    )
                    _analysis.value = result
                } else {
                    _analysis.value = LinkMotionAnalysis(
                        connectedSsid = null,
                        connectedBssid = null
                    )
                }
                delay(100L) // 10 Hz
            }
        }
    }

    fun stop() {
        pollingJob?.cancel()
        pollingJob = null
        unregisterNetworkCallbackSafe()
    }

    @Suppress("DEPRECATION")
    private fun readCurrentWifiInfo(): WifiInfo? {
        return try {
            latestCallbackWifiInfo ?: wifiManager.connectionInfo
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun registerNetworkCallbackSafe() {
        if (callbackRegistered) return
        try {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager.registerNetworkCallback(req, networkCallback)
            callbackRegistered = true
        } catch (_: Exception) {
            callbackRegistered = false
        }
    }

    private fun unregisterNetworkCallbackSafe() {
        if (!callbackRegistered) return
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        } finally {
            callbackRegistered = false
        }
    }
}
