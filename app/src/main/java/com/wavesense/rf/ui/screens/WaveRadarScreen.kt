package com.wavesense.rf.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavesense.rf.model.AppMode
import com.wavesense.rf.model.EmitterType
import com.wavesense.rf.model.MotionState
import com.wavesense.rf.ui.RadarLayerOptions
import com.wavesense.rf.ui.WaveSenseUiState
import com.wavesense.rf.ui.theme.WaveColors
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaveRadarScreen(
    state: WaveSenseUiState,
    onRequestPermissions: () -> Unit,
    onModeChange: (AppMode) -> Unit,
    onToggleBaseline: () -> Unit,
    onResetWalkMap: () -> Unit,
    onTriggerWifiRescan: () -> Unit,
    onUpdateLayers: ((RadarLayerOptions) -> RadarLayerOptions) -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rfWavePhase")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val textMeasurer = rememberTextMeasurer()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!state.permissions.canScanWifi && !state.permissions.canScanBle) {
            PermissionWarningCard(onRequestPermissions = onRequestPermissions)
        } else if (!state.locationServicesEnabled) {
            Text(
                text = "System Location is OFF — Android requires Location enabled to return Wi-Fi/BLE scan results.",
                style = MaterialTheme.typography.labelSmall,
                color = WaveColors.SubtleAmber,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(WaveColors.SubtleAmber.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Mode switcher: Tabletop Sentinel vs Walk-to-Map
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            AppMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.mode == mode,
                    onClick = { onModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = AppMode.entries.size
                    )
                ) {
                    Text(mode.label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Live motion & wave summary strip
        MotionStatusBanner(
            state = state,
            onToggleBaseline = onToggleBaseline,
            onResetWalkMap = onResetWalkMap,
            onTriggerWifiRescan = onTriggerWifiRescan
        )

        // Main 2D RF Wave & Fresnel Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(WaveColors.Surface)
                .border(1.dp, WaveColors.Border, RoundedCornerShape(16.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadiusPx = min(size.width, size.height) * 0.45f
                val maxRangeMeters = 18f
                val pxPerMeter = maxRadiusPx / maxRangeMeters

                // 1. Background range grid rings (3m, 6m, 10m, 15m)
                val ringMeters = listOf(3f, 6f, 10f, 15f)
                for (rM in ringMeters) {
                    val rPx = rM * pxPerMeter
                    drawCircle(
                        color = WaveColors.Border.copy(alpha = 0.7f),
                        radius = rPx,
                        center = center,
                        style = Stroke(width = 1.2f)
                    )
                    drawLabel(
                        textMeasurer = textMeasurer,
                        text = "${rM.toInt()}m",
                        topLeft = Offset(center.x + 4f, center.y - rPx + 2f),
                        color = WaveColors.TextSecondary.copy(alpha = 0.65f)
                    )
                }

                // Crosshairs
                drawLine(
                    color = WaveColors.Border.copy(alpha = 0.45f),
                    start = Offset(center.x - maxRadiusPx, center.y),
                    end = Offset(center.x + maxRadiusPx, center.y),
                    strokeWidth = 1f
                )
                drawLine(
                    color = WaveColors.Border.copy(alpha = 0.45f),
                    start = Offset(center.x, center.y - maxRadiusPx),
                    end = Offset(center.x, center.y + maxRadiusPx),
                    strokeWidth = 1f
                )

                // 2. Walk-to-Map 2D RF Heatmap & Path (when in Walk-to-Map or enabled)
                if (state.layers.showWalkHeatmap && state.heatmapCells.isNotEmpty()) {
                    val userX = state.imuPose.xMeters
                    val userY = state.imuPose.yMeters
                    val cellPx = 0.5f * pxPerMeter
                    for (cell in state.heatmapCells) {
                        val dx = (cell.xMeters - userX) * pxPerMeter
                        val dy = (cell.yMeters - userY) * pxPerMeter
                        val screenPos = Offset(center.x + dx, center.y + dy)
                        val normStrength = ((cell.avgRssiDbm + 95f) / 55f).coerceIn(0f, 1f)
                        val cellColor = lerpColor(
                            WaveColors.BlueWave.copy(alpha = 0.18f),
                            WaveColors.CalmGreen.copy(alpha = 0.45f),
                            normStrength
                        )
                        drawRect(
                            color = cellColor,
                            topLeft = Offset(screenPos.x - cellPx / 2f, screenPos.y - cellPx / 2f),
                            size = Size(cellPx, cellPx)
                        )
                        if (cell.avgDisturbance > 0.35f) {
                            drawCircle(
                                color = WaveColors.MotionCrimson.copy(alpha = (cell.avgDisturbance * 0.55f).coerceIn(0.15f, 0.65f)),
                                radius = cellPx * 0.55f,
                                center = screenPos
                            )
                        }
                    }

                    if (state.walkPath.size > 1) {
                        val path = Path()
                        state.walkPath.forEachIndexed { idx, pt ->
                            val sx = center.x + (pt.xMeters - userX) * pxPerMeter
                            val sy = center.y + (pt.yMeters - userY) * pxPerMeter
                            if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                        }
                        drawPath(
                            path = path,
                            color = Color.White.copy(alpha = 0.55f),
                            style = Stroke(width = 2.5f)
                        )
                    }
                }

                // 3. Plot discovered Wi-Fi routers & BLE phones/devices
                val visibleEmitters = buildList {
                    addAll(state.wifiEmitters.take(12))
                    if (state.layers.showBleDevices) {
                        addAll(state.bleEmitters.take(16))
                    }
                }

                var connectedRouterPos: Offset? = null

                for (emitter in visibleEmitters) {
                    val clampedDist = emitter.estimatedDistanceMeters.toFloat().coerceIn(0.8f, maxRangeMeters)
                    val angle = emitter.azimuthRadians - state.imuPose.headingRadians
                    val pos = Offset(
                        x = center.x + cos(angle) * clampedDist * pxPerMeter,
                        y = center.y + sin(angle) * clampedDist * pxPerMeter
                    )
                    if (emitter.isConnected) {
                        connectedRouterPos = pos
                    }

                    val baseColor = when {
                        emitter.isConnected -> WaveColors.CyanWave
                        emitter.type == EmitterType.WIFI_ROUTER -> WaveColors.BlueWave
                        else -> WaveColors.VioletBle
                    }

                    // Animated radiation wavefronts
                    if (state.layers.showWavefronts) {
                        val ringCount = if (emitter.isConnected) 4 else 2
                        val maxWavePx = if (emitter.isConnected) 5.5f * pxPerMeter else 2.8f * pxPerMeter
                        for (i in 0 until ringCount) {
                            val t = (wavePhase + i.toFloat() / ringCount) % 1f
                            val radius = 8f + t * maxWavePx
                            val alpha = (1f - t) * if (emitter.isConnected) 0.45f else 0.24f
                            drawCircle(
                                color = baseColor.copy(alpha = alpha),
                                radius = radius,
                                center = pos,
                                style = Stroke(width = if (emitter.isConnected) 2.2f else 1.4f)
                            )
                        }
                    }

                    // Emitter node dot
                    val nodeRadius = if (emitter.isConnected) 9f else 6f
                    drawCircle(color = baseColor, radius = nodeRadius, center = pos)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = nodeRadius * 0.4f,
                        center = pos
                    )

                    // Show label for connected router or strong emitters
                    if (emitter.isConnected || emitter.rawRssiDbm >= -68) {
                        val shortName = emitter.name.take(12)
                        drawLabel(
                            textMeasurer = textMeasurer,
                            text = "$shortName ${emitter.rawRssiDbm}dBm",
                            topLeft = Offset(pos.x + 10f, pos.y - 8f),
                            color = baseColor
                        )
                    }
                }

                // 4. Fresnel-zone link corridor between phone (center) and connected router
                val routerPos = connectedRouterPos ?: run {
                    if (state.linkAnalysis.connectedSsid != null) {
                        val d = state.linkAnalysis.estimatedLinkDistanceMeters.toFloat().coerceIn(1.5f, maxRangeMeters)
                        Offset(center.x, center.y - d * pxPerMeter)
                    } else null
                }

                if (state.layers.showFresnelCorridor && routerPos != null) {
                    val disturbanceNorm = (state.linkAnalysis.disturbanceScore / 100f).coerceIn(0f, 1f)
                    val corridorColor = when (state.linkAnalysis.motionState) {
                        MotionState.CALM -> WaveColors.CalmGreen
                        MotionState.SUBTLE_PERTURBATION -> WaveColors.SubtleAmber
                        MotionState.HUMAN_MOTION_DETECTED -> WaveColors.MotionCrimson
                    }

                    val dx = routerPos.x - center.x
                    val dy = routerPos.y - center.y
                    val linkLenPx = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(20f)
                    val mid = Offset((center.x + routerPos.x) / 2f, (center.y + routerPos.y) / 2f)
                    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    val fresnelWidthPx =
                        (state.linkAnalysis.fresnelRadiusMeters.toFloat() * 2f * pxPerMeter)
                            .coerceIn(22f, 84f)

                    rotate(degrees = angleDeg, pivot = mid) {
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    corridorColor.copy(alpha = 0.28f + disturbanceNorm * 0.35f),
                                    corridorColor.copy(alpha = 0.05f)
                                ),
                                center = mid,
                                radius = linkLenPx * 0.55f
                            ),
                            topLeft = Offset(mid.x - linkLenPx / 2f, mid.y - fresnelWidthPx / 2f),
                            size = Size(linkLenPx, fresnelWidthPx)
                        )
                        drawOval(
                            color = corridorColor.copy(alpha = 0.7f),
                            topLeft = Offset(mid.x - linkLenPx / 2f, mid.y - fresnelWidthPx / 2f),
                            size = Size(linkLenPx, fresnelWidthPx),
                            style = Stroke(
                                width = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), wavePhase * 36f)
                            )
                        )
                    }

                    // Link beam line
                    drawLine(
                        color = corridorColor.copy(alpha = 0.85f),
                        start = center,
                        end = routerPos,
                        strokeWidth = 2.2f + disturbanceNorm * 2.5f
                    )

                    // Pulsing perturbation indicator at link midpoint when motion is detected
                    if (state.linkAnalysis.motionState != MotionState.CALM) {
                        val pulseR = 12f + wavePhase * 24f
                        drawCircle(
                            color = corridorColor.copy(alpha = (1f - wavePhase) * 0.75f),
                            radius = pulseR,
                            center = mid,
                            style = Stroke(width = 3f)
                        )
                        drawCircle(
                            color = corridorColor,
                            radius = 7f,
                            center = mid
                        )
                    }
                }

                // 5. Phone position & heading cone at center
                rotate(degrees = Math.toDegrees(state.imuPose.headingRadians.toDouble()).toFloat(), pivot = center) {
                    val cone = Path().apply {
                        moveTo(center.x, center.y)
                        lineTo(center.x - 16f, center.y - 34f)
                        lineTo(center.x + 16f, center.y - 34f)
                        close()
                    }
                    drawPath(
                        path = cone,
                        color = WaveColors.CyanWave.copy(alpha = 0.22f)
                    )
                }
                drawCircle(color = WaveColors.CyanWave, radius = 10f, center = center)
                drawCircle(color = Color.White, radius = 4f, center = center)
            }

            // Legend overlay
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(WaveColors.Background.copy(alpha = 0.82f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(WaveColors.CyanWave, "Link AP")
                LegendDot(WaveColors.BlueWave, "Wi-Fi (${state.wifiEmitters.size})")
                LegendDot(WaveColors.VioletBle, "BLE (${state.bleEmitters.size})")
            }

            if (state.mode == AppMode.WALK_TO_MAP) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WaveColors.Background.copy(alpha = 0.85f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Explore,
                        contentDescription = null,
                        tint = WaveColors.CyanWave,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Pos (%.1f, %.1f)m · %d steps",
                            state.imuPose.xMeters,
                            state.imuPose.yMeters,
                            state.imuPose.stepCount
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveColors.TextPrimary
                    )
                }
            }
        }

        // Layer toggles
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LayerChip("Waves", state.layers.showWavefronts) {
                onUpdateLayers { it.copy(showWavefronts = !it.showWavefronts) }
            }
            LayerChip("Fresnel Zone", state.layers.showFresnelCorridor) {
                onUpdateLayers { it.copy(showFresnelCorridor = !it.showFresnelCorridor) }
            }
            LayerChip("BLE Phones", state.layers.showBleDevices) {
                onUpdateLayers { it.copy(showBleDevices = !it.showBleDevices) }
            }
            LayerChip("Walk Heatmap", state.layers.showWalkHeatmap) {
                onUpdateLayers { it.copy(showWalkHeatmap = !it.showWalkHeatmap) }
            }
        }
    }
}

@Composable
private fun MotionStatusBanner(
    state: WaveSenseUiState,
    onToggleBaseline: () -> Unit,
    onResetWalkMap: () -> Unit,
    onTriggerWifiRescan: () -> Unit
) {
    val link = state.linkAnalysis
    val statusColor = when (link.motionState) {
        MotionState.CALM -> WaveColors.CalmGreen
        MotionState.SUBTLE_PERTURBATION -> WaveColors.SubtleAmber
        MotionState.HUMAN_MOTION_DETECTED -> WaveColors.MotionCrimson
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = WaveColors.SurfaceVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (link.connectedSsid != null) {
                        "${link.motionState.label} (${link.disturbanceScore}%)"
                    } else {
                        "Connect to Wi-Fi for 10 Hz Fresnel link sensing"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (link.connectedSsid != null) {
                        String.format(
                            Locale.US,
                            "%s · %.0f dBm · σ=%.2f dB · r₁=%.2fm",
                            link.connectedSsid,
                            link.filteredDbm,
                            link.shortTermStdDevDb,
                            link.fresnelRadiusMeters
                        )
                    } else {
                        "Scanning ${state.wifiEmitters.size} routers & ${state.bleEmitters.size} BLE emitters"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextSecondary
                )
            }
            IconButton(onClick = onToggleBaseline) {
                Icon(
                    imageVector = if (state.baselineLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Lock calm baseline",
                    tint = if (state.baselineLocked) WaveColors.CyanWave else WaveColors.TextSecondary
                )
            }
            if (state.mode == AppMode.WALK_TO_MAP) {
                IconButton(onClick = onResetWalkMap) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Reset walk map",
                        tint = WaveColors.TextSecondary
                    )
                }
            } else {
                IconButton(onClick = onTriggerWifiRescan) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Rescan Wi-Fi routers",
                        tint = WaveColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionWarningCard(onRequestPermissions: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WaveColors.MotionCrimson.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, WaveColors.MotionCrimson.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "RF Sensor Permissions Needed",
                    style = MaterialTheme.typography.titleSmall,
                    color = WaveColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Grant Location, Nearby Wi-Fi, and Bluetooth Scan so the app can read live router and phone signals on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onRequestPermissions,
                colors = ButtonDefaults.buttonColors(containerColor = WaveColors.CyanWave)
            ) {
                Text("Grant", color = Color(0xFF04131C), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LayerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = WaveColors.CyanWave.copy(alpha = 0.2f),
            selectedLabelColor = WaveColors.CyanWave
        )
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(label, fontSize = 10.sp, color = WaveColors.TextSecondary)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLabel(
    textMeasurer: TextMeasurer,
    text: String,
    topLeft: Offset,
    color: Color
) {
    val result = textMeasurer.measure(
        text = text,
        style = TextStyle(color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    )
    if (topLeft.x + result.size.width < size.width && topLeft.y + result.size.height < size.height && topLeft.y >= 0f) {
        drawText(result, topLeft = topLeft)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f
    )
}
