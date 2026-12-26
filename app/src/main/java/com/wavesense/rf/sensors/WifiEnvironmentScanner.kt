package com.wavesense.rf.sensors

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.wavesense.rf.model.EmitterType
import com.wavesense.rf.model.RfEmitter
import com.wavesense.rf.model.RssiSample
import com.wavesense.rf.physics.KalmanRssiFilter
import com.wavesense.rf.physics.PathLossModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs

/**
 * Discovers surrounding Wi-Fi routers/APs using WifiManager and performs IEEE 802.11mc
 * Wi-Fi RTT ranging when supported by the device and router.
 */
class WifiEnvironmentScanner(
    context: Context,
    private val onRttUpdate: (bssid: String, distanceMeters: Double) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val rttManager: WifiRttManager? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
        ) {
            appContext.getSystemService(Context.WIFI_RTT_RANGING_SERVICE) as? WifiRttManager
        } else {
            null
        }

    private data class TrackedAp(
        val filter: KalmanRssiFilter = KalmanRssiFilter(0.25, 3.5),
        val history: ArrayDeque<RssiSample> = ArrayDeque(32),
        var rttDist: Double? = null,
        var rttStdDev: Double? = null,
        var lastScanResult: ScanResult? = null
    )

    private val trackedAps = LinkedHashMap<String, TrackedAp>()
    private val _emitters = MutableStateFlow<List<RfEmitter>>(emptyList())
    val emitters: StateFlow<List<RfEmitter>> = _emitters.asStateFlow()

    private val _lastScanTimestampMs = MutableStateFlow(0L)
    val lastScanTimestampMs: StateFlow<Long> = _lastScanTimestampMs.asStateFlow()

    private val _rttSupportedOnDevice = MutableStateFlow(rttManager != null)
    val rttSupportedOnDevice: StateFlow<Boolean> = _rttSupportedOnDevice.asStateFlow()

    private var connectedBssid: String? = null
    private var scanJob: Job? = null
    private var receiverRegistered = false

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                harvestScanResults()
            }
        }
    }

    fun updateConnectedBssid(bssid: String?) {
        connectedBssid = bssid
    }

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (scanJob?.isActive == true) return
        registerReceiverSafe()

        // Harvest cached results immediately
        harvestScanResults()

        scanJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                triggerActiveScan()
                delay(31_000L) // Respect Android 4-scans-per-2-min foreground throttle
            }
        }
    }

    fun stop() {
        scanJob?.cancel()
        scanJob = null
        unregisterReceiverSafe()
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun triggerActiveScan(): Boolean {
        return try {
            val started = wifiManager.startScan()
            harvestScanResults()
            started
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun harvestScanResults() {
        val results = try {
            wifiManager.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        if (results.isEmpty()) return
        val now = System.currentTimeMillis()
        _lastScanTimestampMs.value = now

        val rttCandidates = ArrayList<ScanResult>()

        for (sr in results) {
            val bssid = sr.BSSID ?: continue
            val state = trackedAps.getOrPut(bssid) { TrackedAp() }
            state.lastScanResult = sr
            val filtered = state.filter.update(sr.level.toDouble())
            state.history.addLast(RssiSample(now, sr.level.toDouble(), filtered))
            while (state.history.size > 30) state.history.removeFirst()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sr.is80211mcResponder) {
                rttCandidates.add(sr)
            }
        }

        // Kick off IEEE 802.11mc RTT ranging if supported by device & nearby routers
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            rttManager != null &&
            rttManager.isAvailable &&
            rttCandidates.isNotEmpty()
        ) {
            _rttSupportedOnDevice.value = true
            runRttRanging(rttCandidates.take(RangingRequest.getMaxPeers()))
        }

        publishEmitters(now)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun runRttRanging(peers: List<ScanResult>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || rttManager == null) return
        try {
            val req = RangingRequest.Builder().addAccessPoints(peers).build()
            rttManager.startRanging(
                req,
                appContext.mainExecutor,
                object : RangingResultCallback() {
                    override fun onRangingFailure(code: Int) {}

                    override fun onRangingResults(results: MutableList<RangingResult>) {
                        val now = System.currentTimeMillis()
                        synchronized(this@WifiEnvironmentScanner) {
                            for (res in results) {
                                if (res.status == RangingResult.STATUS_SUCCESS) {
                                    val mac = res.macAddress?.toString() ?: continue
                                    val distM = res.distanceMm / 1000.0
                                    val stdM = res.distanceStdDevMm / 1000.0
                                    trackedAps[mac]?.let { ap ->
                                        ap.rttDist = distM
                                        ap.rttStdDev = stdM
                                    }
                                    onRttUpdate(mac, distM)
                                }
                            }
                            publishEmitters(now)
                        }
                    }
                }
            )
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun publishEmitters(now: Long) {
        val list = trackedAps.entries.mapNotNull { (bssid, ap) ->
            val sr = ap.lastScanResult ?: return@mapNotNull null
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sr.wifiSsid?.toString()?.trim('"')?.ifBlank { "Hidden Router" } ?: "Hidden Router"
            } else {
                sr.SSID?.takeIf { it.isNotBlank() } ?: "Hidden Router"
            }
            val filtered = ap.filter.currentEstimate()
            val histList = ap.history.toList()
            val variance = if (histList.size > 1) {
                val mean = histList.map { it.rawDbm }.average()
                histList.sumOf { (it.rawDbm - mean) * (it.rawDbm - mean) } / histList.size
            } else 0.0

            val pathLossDist = PathLossModel.estimateWifiDistanceMeters(filtered, sr.frequency)
            val effectiveDist = ap.rttDist ?: pathLossDist
            val channelWidthMhz = when (sr.channelWidth) {
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
                else -> 20
            }
            val isRtt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) sr.is80211mcResponder else false
            val isConn = connectedBssid != null && bssid.equals(connectedBssid, ignoreCase = true)

            RfEmitter(
                id = bssid,
                name = ssid,
                type = EmitterType.WIFI_ROUTER,
                vendorHint = ouiPrefixHint(bssid),
                frequencyMhz = sr.frequency,
                channel = PathLossModel.frequencyToWifiChannel(sr.frequency),
                channelWidthMhz = channelWidthMhz,
                rawRssiDbm = sr.level,
                filteredRssiDbm = filtered,
                rssiVariance = variance,
                estimatedDistanceMeters = effectiveDist,
                rttDistanceMeters = ap.rttDist,
                rttStdDevMeters = ap.rttStdDev,
                supportsRtt = isRtt,
                isConnected = isConn,
                azimuthRadians = deterministicAzimuth(bssid),
                lastSeenMs = now,
                rssiHistory = histList
            )
        }.sortedWith(compareByDescending<RfEmitter> { it.isConnected }.thenByDescending { it.rawRssiDbm })

        _emitters.value = list
    }

    private fun deterministicAzimuth(id: String): Float {
        val h = abs(id.hashCode()) % 3600
        return ((h / 3600.0) * 2.0 * PI).toFloat()
    }

    private fun ouiPrefixHint(bssid: String): String {
        val secondChar = bssid.getOrNull(1)?.uppercaseChar()
        return if (secondChar in listOf('2', '6', 'A', 'E')) {
            "Locally Administered MAC"
        } else {
            "Router / AP (${bssid.take(8).uppercase()})"
        }
    }

    private fun registerReceiverSafe() {
        if (receiverRegistered) return
        try {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(scanReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
            receiverRegistered = false
        }
    }

    private fun unregisterReceiverSafe() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(scanReceiver)
        } catch (_: Exception) {
        } finally {
            receiverRegistered = false
        }
    }
}
