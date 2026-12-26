package com.wavesense.rf.model

enum class EmitterType {
    WIFI_ROUTER,
    BLE_PHONE_OR_WEARABLE,
    BLE_BEACON,
    CELL_TOWER
}

enum class WifiBand(val label: String) {
    BAND_2_4_GHZ("2.4 GHz"),
    BAND_5_GHZ("5 GHz"),
    BAND_6_GHZ("6 GHz"),
    UNKNOWN("Unknown")
}

enum class MotionState(val label: String) {
    CALM("Calm RF Link"),
    SUBTLE_PERTURBATION("Subtle Wave Perturbation"),
    HUMAN_MOTION_DETECTED("Human Motion in Fresnel Zone")
}

enum class AppMode(val label: String) {
    SENTINEL_TABLETOP("Tabletop Sentinel"),
    WALK_TO_MAP("Walk-to-Map")
}

data class RssiSample(
    val timestampMs: Long,
    val rawDbm: Double,
    val filteredDbm: Double
)

data class RfEmitter(
    val id: String,
    val name: String,
    val type: EmitterType,
    val vendorHint: String = "",
    val frequencyMhz: Int,
    val channel: Int = 0,
    val channelWidthMhz: Int = 20,
    val rawRssiDbm: Int,
    val filteredRssiDbm: Double,
    val rssiVariance: Double = 0.0,
    val estimatedDistanceMeters: Double,
    val rttDistanceMeters: Double? = null,
    val rttStdDevMeters: Double? = null,
    val supportsRtt: Boolean = false,
    val isConnected: Boolean = false,
    val azimuthRadians: Float = 0f,
    val worldX: Float? = null,
    val worldY: Float? = null,
    val lastSeenMs: Long = 0L,
    val rssiHistory: List<RssiSample> = emptyList()
)

data class LinkMotionAnalysis(
    val connectedSsid: String? = null,
    val connectedBssid: String? = null,
    val frequencyMhz: Int = 2412,
    val linkSpeedMbps: Int = 0,
    val currentRawDbm: Double = -100.0,
    val filteredDbm: Double = -100.0,
    val baselineDbm: Double = -100.0,
    val shortTermStdDevDb: Double = 0.0,
    val baselineDeviationDb: Double = 0.0,
    val motionBandEnergy: Double = 0.0,
    val disturbanceScore: Int = 0,
    val motionState: MotionState = MotionState.CALM,
    val fresnelRadiusMeters: Double = 0.0,
    val wavelengthMeters: Double = 0.125,
    val estimatedLinkDistanceMeters: Double = 0.0,
    val isRttMeasured: Boolean = false,
    val sampleRateHz: Double = 0.0,
    val samples: List<RssiSample> = emptyList()
)

data class WalkPathPoint(
    val xMeters: Float,
    val yMeters: Float,
    val rssiDbm: Float,
    val disturbance: Float,
    val timestampMs: Long
)

data class HeatmapCell(
    val gx: Int,
    val gy: Int,
    val xMeters: Float,
    val yMeters: Float,
    val avgRssiDbm: Float,
    val avgDisturbance: Float,
    val sampleCount: Int
)

data class CellularSnapshot(
    val radioType: String = "Unknown",
    val operatorName: String = "",
    val rsrpDbm: Int? = null,
    val rsrqDb: Int? = null,
    val rssnrDb: Int? = null,
    val pci: Int? = null,
    val channelNumber: Int? = null
)

data class ChannelLoad(
    val channel: Int,
    val frequencyMhz: Int,
    val band: WifiBand,
    val apCount: Int,
    val strongestDbm: Int,
    val congestionScore: Float
)

data class PermissionSnapshot(
    val fineLocationGranted: Boolean = false,
    val nearbyWifiGranted: Boolean = false,
    val bluetoothScanGranted: Boolean = false,
    val bluetoothConnectGranted: Boolean = false,
    val phoneStateGranted: Boolean = false,
    val activityRecognitionGranted: Boolean = false
) {
    val canScanWifi: Boolean
        get() = fineLocationGranted || nearbyWifiGranted

    val canScanBle: Boolean
        get() = bluetoothScanGranted
}
