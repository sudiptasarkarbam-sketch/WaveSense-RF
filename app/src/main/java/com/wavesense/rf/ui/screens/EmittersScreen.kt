package com.wavesense.rf.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavesense.rf.model.EmitterType
import com.wavesense.rf.model.RfEmitter
import com.wavesense.rf.physics.PathLossModel
import com.wavesense.rf.ui.WaveSenseUiState
import com.wavesense.rf.ui.theme.WaveColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmittersScreen(
    state: WaveSenseUiState,
    onSelectEmitter: (RfEmitter?) -> Unit
) {
    var filterTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("All (${state.wifiEmitters.size + state.bleEmitters.size})", "Routers (${state.wifiEmitters.size})", "Phones & BLE (${state.bleEmitters.size})")

    val filtered = remember(filterTab, state.wifiEmitters, state.bleEmitters) {
        when (filterTab) {
            1 -> state.wifiEmitters
            2 -> state.bleEmitters
            else -> state.wifiEmitters + state.bleEmitters
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, label ->
                SegmentedButton(
                    selected = filterTab == index,
                    onClick = { filterTab = index },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size)
                ) {
                    Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No RF emitters detected yet. Ensure Wi-Fi / Bluetooth & Location are enabled.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveColors.TextSecondary
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { "${it.type}_${it.id}" }) { emitter ->
                    EmitterCard(emitter = emitter, onClick = { onSelectEmitter(emitter) })
                }
            }
        }
    }

    state.selectedEmitter?.let { emitter ->
        ModalBottomSheet(
            onDismissRequest = { onSelectEmitter(null) },
            containerColor = WaveColors.Surface
        ) {
            EmitterDetailSheet(emitter)
        }
    }
}

@Composable
private fun EmitterCard(emitter: RfEmitter, onClick: () -> Unit) {
    val accent = when {
        emitter.isConnected -> WaveColors.CyanWave
        emitter.type == EmitterType.WIFI_ROUTER -> WaveColors.BlueWave
        else -> WaveColors.VioletBle
    }
    val icon = when (emitter.type) {
        EmitterType.WIFI_ROUTER -> Icons.Default.Router
        EmitterType.BLE_PHONE_OR_WEARABLE -> Icons.Default.Smartphone
        else -> Icons.Default.Bluetooth
    }
    val movingBadge = emitter.rssiVariance >= 6.0

    Card(
        colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (emitter.isConnected) WaveColors.CyanWave.copy(alpha = 0.6f) else WaveColors.Border,
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = emitter.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = WaveColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (emitter.isConnected) {
                        TagPill("LINKED", WaveColors.CyanWave)
                    }
                    if (emitter.rttDistanceMeters != null) {
                        TagPill("RTT", WaveColors.CalmGreen)
                    }
                    if (movingBadge) {
                        TagPill("UNSTABLE", WaveColors.SubtleAmber)
                    }
                }
                Text(
                    text = if (emitter.type == EmitterType.WIFI_ROUTER) {
                        "Ch ${emitter.channel} (${emitter.frequencyMhz} MHz · ${emitter.channelWidthMhz} MHz) · ${emitter.vendorHint}"
                    } else {
                        emitter.vendorHint
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${emitter.rawRssiDbm} dBm",
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format(Locale.US, "~%.1f m", emitter.estimatedDistanceMeters),
                    style = MaterialTheme.typography.labelSmall,
                    color = WaveColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun EmitterDetailSheet(emitter: RfEmitter) {
    val lambdaCm = PathLossModel.wavelengthMeters(emitter.frequencyMhz) * 100.0
    val fspl1m = PathLossModel.fsplAtOneMeterDb(emitter.frequencyMhz)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = emitter.name,
            style = MaterialTheme.typography.titleLarge,
            color = WaveColors.TextPrimary,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "${emitter.vendorHint} · ID ${emitter.id}",
            style = MaterialTheme.typography.bodySmall,
            color = WaveColors.TextSecondary
        )

        if (emitter.rssiHistory.size >= 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(90.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(WaveColors.Background)
                    .padding(8.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pts = emitter.rssiHistory
                    val minD = pts.minOf { it.rawDbm } - 2.0
                    val maxD = pts.maxOf { it.rawDbm } + 2.0
                    val span = (maxD - minD).coerceAtLeast(6.0)
                    val path = Path()
                    pts.forEachIndexed { i, p ->
                        val x = (i.toFloat() / (pts.size - 1)) * size.width
                        val y = size.height * (1f - ((p.filteredDbm - minD) / span).toFloat())
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = WaveColors.CyanWave, style = Stroke(width = 3f))
                }
            }
        }

        DetailRow("Frequency / Channel", "${emitter.frequencyMhz} MHz (Ch ${emitter.channel})")
        DetailRow("Wavelength (λ)", String.format(Locale.US, "%.2f cm", lambdaCm))
        DetailRow("FSPL at 1 meter", String.format(Locale.US, "%.1f dB", fspl1m))
        DetailRow("Kalman Smoothed RSSI", String.format(Locale.US, "%.1f dBm (raw %d dBm)", emitter.filteredRssiDbm, emitter.rawRssiDbm))
        DetailRow("RSSI Variance (σ²)", String.format(Locale.US, "%.2f dB²", emitter.rssiVariance))
        DetailRow(
            "Range Estimate",
            emitter.rttDistanceMeters?.let {
                String.format(Locale.US, "%.2f m (IEEE 802.11mc RTT ±%.2fm)", it, emitter.rttStdDevMeters ?: 0.0)
            } ?: String.format(Locale.US, "~%.2f m (Log-Distance Path Loss)", emitter.estimatedDistanceMeters)
        )
        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun TagPill(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = WaveColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = WaveColors.TextPrimary, fontWeight = FontWeight.Medium)
    }
}
