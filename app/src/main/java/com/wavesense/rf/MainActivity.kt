package com.wavesense.rf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wavesense.rf.ui.WaveSenseViewModel
import com.wavesense.rf.ui.screens.EmittersScreen
import com.wavesense.rf.ui.screens.MotionStudyScreen
import com.wavesense.rf.ui.screens.SpectrumPhysicsScreen
import com.wavesense.rf.ui.screens.WaveRadarScreen
import com.wavesense.rf.ui.theme.WaveColors
import com.wavesense.rf.ui.theme.WaveSenseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WaveSenseTheme {
                WaveSenseApp()
            }
        }
    }
}

private enum class NavTab(val label: String, val icon: ImageVector) {
    RADAR("Wave Radar", Icons.Default.Radar),
    MOTION("Motion & Waves", Icons.Default.GraphicEq),
    EMITTERS("Emitters", Icons.Default.Router),
    SPECTRUM("Spectrum & Physics", Icons.Default.Tune)
}

@Composable
private fun WaveSenseApp(vm: WaveSenseViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.refreshPermissionsAndStart()
    }

    LaunchedEffect(Unit) {
        if (!state.permissions.canScanWifi || !state.permissions.canScanBle) {
            permissionLauncher.launch(vm.requiredRuntimePermissions())
        }
    }

    Scaffold(
        containerColor = WaveColors.Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaveColors.Surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "WaveSense RF",
                        style = MaterialTheme.typography.titleMedium,
                        color = WaveColors.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "On-Device Wi-Fi · BLE · Fresnel Analyzer",
                        fontSize = 11.sp,
                        color = WaveColors.TextSecondary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(WaveColors.SurfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.isScanningActive) WaveColors.CalmGreen else WaveColors.SubtleAmber)
                    )
                    Text(
                        text = if (state.isScanningActive) "LIVE" else "LIMITED",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = WaveColors.TextPrimary
                    )
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = WaveColors.Surface) {
                NavTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 10.sp, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = WaveColors.CyanWave,
                            selectedTextColor = WaveColors.CyanWave,
                            indicatorColor = WaveColors.CyanWave.copy(alpha = 0.16f),
                            unselectedIconColor = WaveColors.TextSecondary,
                            unselectedTextColor = WaveColors.TextSecondary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (NavTab.entries[selectedTab]) {
                NavTab.RADAR -> WaveRadarScreen(
                    state = state,
                    onRequestPermissions = { permissionLauncher.launch(vm.requiredRuntimePermissions()) },
                    onModeChange = vm::setMode,
                    onToggleBaseline = vm::toggleBaselineLock,
                    onResetWalkMap = vm::resetWalkMap,
                    onTriggerWifiRescan = vm::triggerWifiRescan,
                    onUpdateLayers = vm::updateLayerOptions
                )

                NavTab.MOTION -> MotionStudyScreen(
                    state = state,
                    onToggleBaseline = vm::toggleBaselineLock
                )

                NavTab.EMITTERS -> EmittersScreen(
                    state = state,
                    onSelectEmitter = vm::selectEmitter
                )

                NavTab.SPECTRUM -> SpectrumPhysicsScreen(
                    state = state,
                    onExportTelemetry = vm::exportTelemetry
                )
            }
        }
    }
}
