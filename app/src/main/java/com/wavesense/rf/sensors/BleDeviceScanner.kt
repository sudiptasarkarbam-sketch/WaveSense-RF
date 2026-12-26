package com.wavesense.rf.sensors

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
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
 * Scans nearby BLE-advertising phones, wearables, laptops, and beacons in real time.
 * Note: modern smartphones randomize BLE MAC addresses and may not advertise continuously,
 * so this tracks actively advertising BLE devices rather than passive human targets.
 */
class BleDeviceScanner(context: Context) {
    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private data class TrackedBle(
        val filter: KalmanRssiFilter = KalmanRssiFilter(0.3, 4.0),
        val history: ArrayDeque<RssiSample> = ArrayDeque(32),
        var name: String = "BLE Emitter",
        var vendorHint: String = "Generic BLE",
        var type: EmitterType = EmitterType.BLE_PHONE_OR_WEARABLE,
        var rawRssi: Int = -95,
        var txPowerAt1m: Double = -59.0,
        var lastSeenMs: Long = 0L
    )

    private val devices = LinkedHashMap<String, TrackedBle>()
    private val _emitters = MutableStateFlow<List<RfEmitter>>(emptyList())
    val emitters: StateFlow<List<RfEmitter>> = _emitters.asStateFlow()

    private val _isBluetoothEnabled = MutableStateFlow(false)
    val isBluetoothEnabled: StateFlow<Boolean> = _isBluetoothEnabled.asStateFlow()

    private var scanner: BluetoothLeScanner? = null
    private var scanning = false
    private var pruneJob: Job? = null

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            processResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (r in results) processResult(r)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        val btAdapter = adapter
        _isBluetoothEnabled.value = btAdapter?.isEnabled == true
        if (btAdapter == null || !btAdapter.isEnabled) return
        if (scanning) return

        scanner = btAdapter.bluetoothLeScanner
        val leScanner = scanner ?: return

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            leScanner.startScan(null, settings, scanCallback)
            scanning = true
        } catch (_: SecurityException) {
            scanning = false
            return
        } catch (_: Exception) {
            scanning = false
            return
        }

        pruneJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(1_000L)
                _isBluetoothEnabled.value = adapter?.isEnabled == true
                publishSnapshot()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        pruneJob?.cancel()
        pruneJob = null
        if (scanning) {
            try {
                scanner?.stopScan(scanCallback)
            } catch (_: Exception) {
            }
        }
        scanning = false
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun processResult(result: ScanResult) {
        val address = result.device?.address ?: return
        val now = System.currentTimeMillis()
        val record = result.scanRecord

        val deviceName = try {
            record?.deviceName ?: result.device?.name
        } catch (_: SecurityException) {
            record?.deviceName
        }

        val (vendor, inferredType) = classifyBleVendor(record?.manufacturerSpecificData, deviceName)
        val tracked = devices.getOrPut(address) { TrackedBle() }
        tracked.name = deviceName?.takeIf { it.isNotBlank() } ?: vendor
        tracked.vendorHint = vendor
        tracked.type = inferredType
        tracked.rawRssi = result.rssi
        tracked.lastSeenMs = now

        if (result.txPower != ScanResult.TX_POWER_NOT_PRESENT) {
            // Standard BLE txPower is at 0m; ~ -41 dBm path loss at 1m for 2.4 GHz
            tracked.txPowerAt1m = (result.txPower - 41).toDouble().coerceIn(-75.0, -45.0)
        }

        val filtered = tracked.filter.update(result.rssi.toDouble())
        tracked.history.addLast(RssiSample(now, result.rssi.toDouble(), filtered))
        while (tracked.history.size > 30) tracked.history.removeFirst()
    }

    @Synchronized
    private fun publishSnapshot() {
        val now = System.currentTimeMillis()
        // Drop devices unseen for > 18 seconds (or rotated MACs)
        val iter = devices.entries.iterator()
        while (iter.hasNext()) {
            if (now - iter.next().value.lastSeenMs > 18_000L) {
                iter.remove()
            }
        }

        val list = devices.entries.map { (address, tracked) ->
            val filtered = tracked.filter.currentEstimate()
            val hist = tracked.history.toList()
            val variance = if (hist.size > 1) {
                val mean = hist.map { it.rawDbm }.average()
                hist.sumOf { (it.rawDbm - mean) * (it.rawDbm - mean) } / hist.size
            } else 0.0

            RfEmitter(
                id = address,
                name = tracked.name,
                type = tracked.type,
                vendorHint = "${tracked.vendorHint} ($address)",
                frequencyMhz = 2402,
                channel = 37,
                channelWidthMhz = 2,
                rawRssiDbm = tracked.rawRssi,
                filteredRssiDbm = filtered,
                rssiVariance = variance,
                estimatedDistanceMeters = PathLossModel.estimateBleDistanceMeters(
                    rssiDbm = filtered,
                    measuredPowerAt1mDbm = tracked.txPowerAt1m
                ),
                azimuthRadians = deterministicAzimuth(address),
                lastSeenMs = tracked.lastSeenMs,
                rssiHistory = hist
            )
        }.sortedByDescending { it.rawRssiDbm }
            .take(40)

        _emitters.value = list
    }

    private fun classifyBleVendor(
        mfgData: android.util.SparseArray<ByteArray>?,
        name: String?
    ): Pair<String, EmitterType> {
        if (mfgData != null && mfgData.size() > 0) {
            for (i in 0 until mfgData.size()) {
                when (mfgData.keyAt(i)) {
                    0x004C -> return "Apple Phone / Device" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x0075 -> return "Samsung Phone / Wearable" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x00E0 -> return "Google / Android Device" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x0006 -> return "Microsoft Device" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x038F -> return "Xiaomi / Redmi Device" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x0059 -> return "Nordic BLE Beacon" to EmitterType.BLE_BEACON
                    0x0087 -> return "Garmin Wearable" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x0157 -> return "Huami / Amazfit Wearable" to EmitterType.BLE_PHONE_OR_WEARABLE
                    0x0047 -> return "Tile / Tracker Beacon" to EmitterType.BLE_BEACON
                }
            }
        }
        val lower = name?.lowercase().orEmpty()
        return when {
            "beacon" in lower || "tile" in lower || "tag" in lower ->
                "BLE Beacon" to EmitterType.BLE_BEACON
            "phone" in lower || "pixel" in lower || "galaxy" in lower || "iphone" in lower ->
                "Nearby Phone" to EmitterType.BLE_PHONE_OR_WEARABLE
            else -> "BLE Phone / Peripheral" to EmitterType.BLE_PHONE_OR_WEARABLE
        }
    }

    private fun deterministicAzimuth(id: String): Float {
        val h = abs(id.hashCode()) % 3600
        return ((h / 3600.0) * 2.0 * PI).toFloat()
    }
}
