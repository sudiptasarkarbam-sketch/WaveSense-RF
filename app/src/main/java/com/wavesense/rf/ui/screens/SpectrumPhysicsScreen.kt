package com.wavesense.rf.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavesense.rf.model.ChannelLoad
import com.wavesense.rf.ui.WaveSenseUiState
import com.wavesense.rf.ui.theme.WaveColors

@Composable
fun SpectrumPhysicsScreen(
    state: WaveSenseUiState,
    onExportTelemetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Wi-Fi Channel Occupancy Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Wi-Fi Spectrum & Channel Congestion",
                    style = MaterialTheme.typography.titleSmall,
                    color = WaveColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )

                if (state.channelLoads.isEmpty()) {
                    Text(
                        "Waiting for Wi-Fi scan results to map channel occupancy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WaveColors.TextSecondary
                    )
                } else {
                    state.channelLoads.take(14).forEach { load ->
                        ChannelLoadRow(load)
                    }
                }
            }
        }

        // Cellular RF Telemetry Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Cellular RF Context",
                    style = MaterialTheme.typography.titleSmall,
                    color = WaveColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                InfoRow("Radio / Operator", "${state.cellular.radioType} · ${state.cellular.operatorName.ifBlank { "—" }}")
                InfoRow("RSRP", state.cellular.rsrpDbm?.let { "$it dBm" } ?: "—")
                InfoRow("RSRQ / SINR", "${state.cellular.rsrqDb ?: "—"} dB / ${state.cellular.rssnrDb ?: "—"} dB")
                InfoRow("Cell PCI / ARFCN", "${state.cellular.pci ?: "—"} / ${state.cellular.channelNumber ?: "—"}")
                InfoRow("802.11mc RTT Support", if (state.rttSupportedOnDevice) "Hardware Supported" else "Unavailable on Device")
            }
        }

        // Export Button
        Button(
            onClick = onExportTelemetry,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = WaveColors.CyanWave)
        ) {
            Icon(Icons.Default.Share, contentDescription = null, tint = Color(0xFF04131C))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                "Export Live RF & Heatmap Session (JSON)",
                color = Color(0xFF04131C),
                fontWeight = FontWeight.Bold
            )
        }

        // Scientific Transparency & Physical Limits Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.SurfaceVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "How WaveSense Works (Physics & Limits)",
                    style = MaterialTheme.typography.titleSmall,
                    color = WaveColors.CyanWave,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "• Real Measurements (No Accessories): Polls your active Wi-Fi link RSSI at ~10 Hz (unthrottled), scans nearby routers (plus 802.11mc RTT where supported), listens for active BLE advertisements from nearby phones/wearables, and fuses IMU step/heading dead-reckoning for Walk-to-Map 2D heatmaps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextPrimary
                )
                Text(
                    "• How People Motion Is Sensed: Human bodies absorb and scatter 2.4/5 GHz waves (~70% water). Crossing the 1st Fresnel zone between your phone and router creates 2–8 dB multipath dips detected via Kalman filtering, rolling variance (σ), and 0.3–2.0 Hz Goertzel spectral energy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextPrimary
                )
                Text(
                    "• Honest Hardware Boundary: Unrooted stock smartphones do not expose raw Wi-Fi Channel State Information (CSI) or passive cellular SDR data, and modern phones randomize BLE MAC addresses. Therefore, a single stock phone detects motion along its RF link and nearby advertising devices, rather than pinpointing exact 2D floorplan coordinates of passive, non-transmitting people.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun ChannelLoadRow(load: ChannelLoad) {
    val barColor = when {
        load.congestionScore > 0.7f -> WaveColors.MotionCrimson
        load.congestionScore > 0.4f -> WaveColors.SubtleAmber
        else -> WaveColors.CalmGreen
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Ch ${load.channel} (${load.band.label})",
            fontSize = 11.sp,
            color = WaveColors.TextPrimary,
            modifier = Modifier.width(108.dp)
        )
        Box(modifier = Modifier.weight(1f)) {
            LinearProgressIndicator(
                progress = { load.congestionScore.coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = barColor,
                trackColor = WaveColors.Background
            )
        }
        Text(
            text = "${load.apCount} AP · ${load.strongestDbm}dBm",
            fontSize = 10.sp,
            color = WaveColors.TextSecondary,
            modifier = Modifier.width(86.dp)
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = WaveColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = WaveColors.TextPrimary, fontWeight = FontWeight.Medium)
    }
}
