package com.wavesense.rf.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavesense.rf.model.MotionState
import com.wavesense.rf.ui.WaveSenseUiState
import com.wavesense.rf.ui.theme.WaveColors
import java.util.Locale

@Composable
fun MotionStudyScreen(
    state: WaveSenseUiState,
    onToggleBaseline: () -> Unit
) {
    val link = state.linkAnalysis
    val stateColor = when (link.motionState) {
        MotionState.CALM -> WaveColors.CalmGreen
        MotionState.SUBTLE_PERTURBATION -> WaveColors.SubtleAmber
        MotionState.HUMAN_MOTION_DETECTED -> WaveColors.MotionCrimson
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Disturbance Gauge Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Fresnel-Zone Disturbance Index",
                            style = MaterialTheme.typography.titleSmall,
                            color = WaveColors.TextSecondary
                        )
                        Text(
                            text = link.motionState.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = stateColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${link.disturbanceScore}%",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = stateColor
                    )
                }

                LinearProgressIndicator(
                    progress = { link.disturbanceScore / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp)),
                    color = stateColor,
                    trackColor = WaveColors.SurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricChip("Short σ", String.format(Locale.US, "%.2f dB", link.shortTermStdDevDb))
                    MetricChip("Baseline Δ", String.format(Locale.US, "%.2f dB", link.baselineDeviationDb))
                    MetricChip("0.3-2Hz", String.format(Locale.US, "%.2f", link.motionBandEnergy))
                    MetricChip("Rate", String.format(Locale.US, "%.1f Hz", link.sampleRateHz))
                }

                Button(
                    onClick = onToggleBaseline,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.baselineLocked) WaveColors.CyanWave else WaveColors.SurfaceVariant
                    )
                ) {
                    Text(
                        text = if (state.baselineLocked) {
                            String.format(Locale.US, "Calm Baseline Locked (%.1f dBm) — Tap to Unlock", link.baselineDbm)
                        } else {
                            "Capture & Lock Calm Room Baseline"
                        },
                        color = if (state.baselineLocked) Color(0xFF04131C) else WaveColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Live 10 Hz RF Oscilloscope
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Live 10 Hz Link Waveform (dBm)",
                        style = MaterialTheme.typography.titleSmall,
                        color = WaveColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (link.connectedSsid != null) {
                            String.format(Locale.US, "Raw %.0f · Kalman %.1f dBm", link.currentRawDbm, link.filteredDbm)
                        } else {
                            "No Wi-Fi Link"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveColors.CyanWave
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WaveColors.Background)
                        .padding(8.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val samples = link.samples
                        if (samples.size < 2) return@Canvas

                        val minDbm = (samples.minOf { it.rawDbm } - 4.0).coerceAtLeast(-105.0)
                        val maxDbm = (samples.maxOf { it.rawDbm } + 4.0).coerceAtMost(-20.0)
                        val span = (maxDbm - minDbm).coerceAtLeast(10.0)

                        // Grid lines
                        for (i in 0..4) {
                            val y = size.height * (i / 4f)
                            drawLine(
                                color = WaveColors.Border.copy(alpha = 0.55f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f
                            )
                        }

                        // Baseline dashed line
                        val baseNorm = ((link.baselineDbm - minDbm) / span).toFloat().coerceIn(0f, 1f)
                        val baseY = size.height * (1f - baseNorm)
                        drawLine(
                            color = WaveColors.CalmGreen.copy(alpha = 0.7f),
                            start = Offset(0f, baseY),
                            end = Offset(size.width, baseY),
                            strokeWidth = 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                        )

                        val rawPath = Path()
                        val filteredPath = Path()
                        samples.forEachIndexed { idx, s ->
                            val x = (idx.toFloat() / (samples.size - 1)) * size.width
                            val rawY = size.height * (1f - ((s.rawDbm - minDbm) / span).toFloat().coerceIn(0f, 1f))
                            val filtY = size.height * (1f - ((s.filteredDbm - minDbm) / span).toFloat().coerceIn(0f, 1f))
                            if (idx == 0) {
                                rawPath.moveTo(x, rawY)
                                filteredPath.moveTo(x, filtY)
                            } else {
                                rawPath.lineTo(x, rawY)
                                filteredPath.lineTo(x, filtY)
                            }
                        }

                        drawPath(
                            path = rawPath,
                            color = WaveColors.BlueWave.copy(alpha = 0.45f),
                            style = Stroke(width = 2f)
                        )
                        drawPath(
                            path = filteredPath,
                            color = WaveColors.CyanWave,
                            style = Stroke(width = 3.5f)
                        )
                    }
                }

                Text(
                    text = "Tip: Place the phone stationary on a table across from your Wi-Fi router and lock a calm baseline. Walking through the line of sight scatters the 1st Fresnel zone, causing measurable 2–8 dB multipath fluctuations.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextSecondary
                )
            }
        }

        // Fresnel Zone Physics Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaveColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Active Wave & Fresnel Geometry",
                    style = MaterialTheme.typography.titleSmall,
                    color = WaveColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                PhysicsRow("Carrier Frequency", "${link.frequencyMhz} MHz (${link.linkSpeedMbps} Mbps link)")
                PhysicsRow("Wavelength (λ = c/f)", String.format(Locale.US, "%.2f cm", link.wavelengthMeters * 100.0))
                PhysicsRow(
                    "Link Distance",
                    String.format(
                        Locale.US,
                        "%.2f m (%s)",
                        link.estimatedLinkDistanceMeters,
                        if (link.isRttMeasured) "802.11mc RTT" else "Path-Loss Model"
                    )
                )
                PhysicsRow(
                    "1st Fresnel Radius (r₁)",
                    String.format(Locale.US, "%.2f m at midpoint", link.fresnelRadiusMeters)
                )
            }
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(WaveColors.SurfaceVariant)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, fontSize = 10.sp, color = WaveColors.TextSecondary)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WaveColors.TextPrimary)
    }
}

@Composable
private fun PhysicsRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = WaveColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = WaveColors.CyanWave, fontWeight = FontWeight.Medium)
    }
}
