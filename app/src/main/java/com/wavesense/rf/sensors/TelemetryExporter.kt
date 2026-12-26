package com.wavesense.rf.sensors

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.wavesense.rf.model.CellularSnapshot
import com.wavesense.rf.model.HeatmapCell
import com.wavesense.rf.model.LinkMotionAnalysis
import com.wavesense.rf.model.RfEmitter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TelemetryExporter {

    fun exportAndShare(
        context: Context,
        linkAnalysis: LinkMotionAnalysis,
        wifiEmitters: List<RfEmitter>,
        bleEmitters: List<RfEmitter>,
        heatmapCells: List<HeatmapCell>,
        cellular: CellularSnapshot
    ) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(exportDir, "wavesense_rf_session_$stamp.json")

        val root = JSONObject().apply {
            put("app", "WaveSense RF Analyzer")
            put("timestampUtc", stamp)
            put("note", "Measured using stock Android APIs (WifiInfo, WifiManager, WifiRttManager, BluetoothLeScanner, IMU). No raw Wi-Fi CSI available on unrooted stock hardware.")
            put("linkAnalysis", JSONObject().apply {
                put("ssid", linkAnalysis.connectedSsid)
                put("bssid", linkAnalysis.connectedBssid)
                put("frequencyMhz", linkAnalysis.frequencyMhz)
                put("currentRawDbm", linkAnalysis.currentRawDbm)
                put("filteredDbm", linkAnalysis.filteredDbm)
                put("baselineDbm", linkAnalysis.baselineDbm)
                put("shortTermStdDevDb", linkAnalysis.shortTermStdDevDb)
                put("disturbanceScore", linkAnalysis.disturbanceScore)
                put("motionState", linkAnalysis.motionState.name)
                put("fresnelRadiusMeters", linkAnalysis.fresnelRadiusMeters)
                put("estimatedLinkDistanceMeters", linkAnalysis.estimatedLinkDistanceMeters)
                put("isRttMeasured", linkAnalysis.isRttMeasured)
            })
            put("cellular", JSONObject().apply {
                put("radioType", cellular.radioType)
                put("operator", cellular.operatorName)
                put("rsrpDbm", cellular.rsrpDbm)
                put("rsrqDb", cellular.rsrqDb)
            })
            put("wifiRouters", JSONArray().apply {
                wifiEmitters.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id)
                        put("name", e.name)
                        put("freqMhz", e.frequencyMhz)
                        put("channel", e.channel)
                        put("rawDbm", e.rawRssiDbm)
                        put("filteredDbm", e.filteredRssiDbm)
                        put("variance", e.rssiVariance)
                        put("estDistanceMeters", e.estimatedDistanceMeters)
                        put("rttDistanceMeters", e.rttDistanceMeters)
                    })
                }
            })
            put("bleDevices", JSONArray().apply {
                bleEmitters.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id)
                        put("name", e.name)
                        put("vendor", e.vendorHint)
                        put("rawDbm", e.rawRssiDbm)
                        put("filteredDbm", e.filteredRssiDbm)
                        put("variance", e.rssiVariance)
                        put("estDistanceMeters", e.estimatedDistanceMeters)
                    })
                }
            })
            put("walkHeatmapCells", JSONArray().apply {
                heatmapCells.forEach { c ->
                    put(JSONObject().apply {
                        put("xMeters", c.xMeters)
                        put("yMeters", c.yMeters)
                        put("avgRssiDbm", c.avgRssiDbm)
                        put("avgDisturbance", c.avgDisturbance)
                        put("samples", c.sampleCount)
                    })
                }
            })
        }

        file.writeText(root.toString(2))

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "WaveSense RF Session $stamp")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "Export RF Telemetry").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
