package com.wavesense.rf.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wavesense.rf.model.AppMode
import com.wavesense.rf.model.CellularSnapshot
import com.wavesense.rf.model.ChannelLoad
import com.wavesense.rf.model.HeatmapCell
import com.wavesense.rf.model.LinkMotionAnalysis
import com.wavesense.rf.model.PermissionSnapshot
import com.wavesense.rf.model.RfEmitter
import com.wavesense.rf.model.WalkPathPoint
import com.wavesense.rf.physics.ChannelSpectrumAnalyzer
import com.wavesense.rf.physics.SpatialHeatmapGrid
import com.wavesense.rf.sensors.BleDeviceScanner
import com.wavesense.rf.sensors.CellularMonitor
import com.wavesense.rf.sensors.ImuPathTracker
import com.wavesense.rf.sensors.ImuPose
import com.wavesense.rf.sensors.TelemetryExporter
import com.wavesense.rf.sensors.WifiEnvironmentScanner
import com.wavesense.rf.sensors.WifiLinkMonitor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RadarLayerOptions(
    val showWavefronts: Boolean = true,
    val showFresnelCorridor: Boolean = true,
    val showBleDevices: Boolean = true,
    val showWalkHeatmap: Boolean = true
)

data class WaveSenseUiState(
    val mode: AppMode = AppMode.SENTINEL_TABLETOP,
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val isScanningActive: Boolean = false,
    val linkAnalysis: LinkMotionAnalysis = LinkMotionAnalysis(),
    val wifiEmitters: List<RfEmitter> = emptyList(),
    val bleEmitters: List<RfEmitter> = emptyList(),
    val channelLoads: List<ChannelLoad> = emptyList(),
    val cellular: CellularSnapshot = CellularSnapshot(),
    val imuPose: ImuPose = ImuPose(),
    val heatmapCells: List<HeatmapCell> = emptyList(),
    val walkPath: List<WalkPathPoint> = emptyList(),
    val lastWifiScanMs: Long = 0L,
    val rttSupportedOnDevice: Boolean = false,
    val bluetoothEnabled: Boolean = true,
    val locationServicesEnabled: Boolean = true,
    val layers: RadarLayerOptions = RadarLayerOptions(),
    val selectedEmitter: RfEmitter? = null,
    val baselineLocked: Boolean = false
)

class WaveSenseViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application

    private val wifiLinkMonitor = WifiLinkMonitor(app)
    private val wifiEnvScanner = WifiEnvironmentScanner(app) { bssid, distM ->
        wifiLinkMonitor.updateRttDistance(bssid, distM)
    }
    private val bleScanner = BleDeviceScanner(app)
    private val imuTracker = ImuPathTracker(app)
    private val cellularMonitor = CellularMonitor(app)
    private val heatmapGrid = SpatialHeatmapGrid(cellSizeMeters = 0.5f)

    private val _uiState = MutableStateFlow(WaveSenseUiState())
    val uiState: StateFlow<WaveSenseUiState> = _uiState.asStateFlow()

    private var walkRecorderJob: Job? = null

    init {
        refreshPermissionsAndStart()

        viewModelScope.launch {
            combine(
                wifiLinkMonitor.analysis,
                wifiEnvScanner.emitters,
                bleScanner.emitters,
                cellularMonitor.snapshot,
                imuTracker.pose
            ) { link, wifiList, bleList, cell, pose ->
                wifiEnvScanner.updateConnectedBssid(link.connectedBssid)
                val channels = ChannelSpectrumAnalyzer.analyzeWifiChannels(wifiList)
                val currentSelected = _uiState.value.selectedEmitter
                val liveSelected = currentSelected?.let { sel ->
                    (wifiList + bleList).firstOrNull { it.id == sel.id && it.type == sel.type } ?: sel
                }
                _uiState.value.copy(
                    linkAnalysis = link,
                    wifiEmitters = wifiList,
                    bleEmitters = bleList,
                    channelLoads = channels,
                    cellular = cell,
                    imuPose = pose,
                    lastWifiScanMs = wifiEnvScanner.lastScanTimestampMs.value,
                    rttSupportedOnDevice = wifiEnvScanner.rttSupportedOnDevice.value,
                    bluetoothEnabled = bleScanner.isBluetoothEnabled.value,
                    locationServicesEnabled = isLocationEnabled(),
                    heatmapCells = heatmapGrid.cells(),
                    walkPath = heatmapGrid.walkPath(),
                    selectedEmitter = liveSelected
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    fun requiredRuntimePermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            list.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        return list.toTypedArray()
    }

    fun refreshPermissionsAndStart() {
        val perms = readPermissionSnapshot()
        _uiState.value = _uiState.value.copy(permissions = perms)

        // Start active link & IMU regardless; start Wi-Fi/BLE/Cell when permitted
        wifiLinkMonitor.start(viewModelScope)
        imuTracker.start()
        if (perms.canScanWifi) {
            wifiEnvScanner.start(viewModelScope)
        }
        if (perms.canScanBle) {
            bleScanner.start(viewModelScope)
        }
        if (perms.phoneStateGranted || perms.fineLocationGranted) {
            cellularMonitor.start(viewModelScope)
        }

        _uiState.value = _uiState.value.copy(
            isScanningActive = perms.canScanWifi || perms.canScanBle
        )
    }

    fun setMode(mode: AppMode) {
        _uiState.value = _uiState.value.copy(mode = mode)
        if (mode == AppMode.WALK_TO_MAP) {
            startWalkRecorder()
        } else {
            stopWalkRecorder()
        }
    }

    fun resetWalkMap() {
        imuTracker.resetOrigin()
        heatmapGrid.clear()
        _uiState.value = _uiState.value.copy(
            imuPose = ImuPose(),
            heatmapCells = emptyList(),
            walkPath = emptyList()
        )
    }

    fun triggerWifiRescan() {
        if (_uiState.value.permissions.canScanWifi) {
            wifiEnvScanner.triggerActiveScan()
        }
    }

    fun toggleBaselineLock() {
        val currentlyLocked = _uiState.value.baselineLocked
        if (currentlyLocked) {
            wifiLinkMonitor.clearBaseline()
        } else {
            wifiLinkMonitor.lockCalmBaseline()
        }
        _uiState.value = _uiState.value.copy(baselineLocked = !currentlyLocked)
    }

    fun updateLayerOptions(transform: (RadarLayerOptions) -> RadarLayerOptions) {
        _uiState.value = _uiState.value.copy(layers = transform(_uiState.value.layers))
    }

    fun selectEmitter(emitter: RfEmitter?) {
        _uiState.value = _uiState.value.copy(selectedEmitter = emitter)
    }

    fun exportTelemetry() {
        val s = _uiState.value
        TelemetryExporter.exportAndShare(
            context = app,
            linkAnalysis = s.linkAnalysis,
            wifiEmitters = s.wifiEmitters,
            bleEmitters = s.bleEmitters,
            heatmapCells = s.heatmapCells,
            cellular = s.cellular
        )
    }

    private fun startWalkRecorder() {
        if (walkRecorderJob?.isActive == true) return
        walkRecorderJob = viewModelScope.launch {
            while (isActive) {
                val pose = imuTracker.pose.value
                val link = wifiLinkMonitor.analysis.value
                if (link.connectedSsid != null) {
                    heatmapGrid.record(
                        xMeters = pose.xMeters,
                        yMeters = pose.yMeters,
                        rssiDbm = link.filteredDbm.toFloat(),
                        disturbance = link.disturbanceScore / 100f,
                        timestampMs = System.currentTimeMillis()
                    )
                }
                delay(350L)
            }
        }
    }

    private fun stopWalkRecorder() {
        walkRecorderJob?.cancel()
        walkRecorderJob = null
    }

    private fun readPermissionSnapshot(): PermissionSnapshot {
        fun granted(p: String) =
            ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val nearby = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else fine

        val btScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN)
        } else fine

        val btConn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else true

        val phoneState = granted(Manifest.permission.READ_PHONE_STATE)
        val activity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            granted(Manifest.permission.ACTIVITY_RECOGNITION)
        } else true

        return PermissionSnapshot(
            fineLocationGranted = fine,
            nearbyWifiGranted = nearby,
            bluetoothScanGranted = btScan,
            bluetoothConnectGranted = btConn,
            phoneStateGranted = phoneState,
            activityRecognitionGranted = activity
        )
    }

    private fun isLocationEnabled(): Boolean {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            true
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopWalkRecorder()
        wifiLinkMonitor.stop()
        wifiEnvScanner.stop()
        bleScanner.stop()
        imuTracker.stop()
        cellularMonitor.stop()
    }
}
