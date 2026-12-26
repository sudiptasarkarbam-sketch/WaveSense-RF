package com.wavesense.rf.physics

import com.wavesense.rf.model.EmitterType
import com.wavesense.rf.model.MotionState
import com.wavesense.rf.model.RfEmitter
import com.wavesense.rf.model.WifiBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class RfPhysicsTest {

    @Test
    fun pathLossAndFresnelCalculationsArePhysicallyAccurate() {
        val lambda24 = PathLossModel.wavelengthMeters(2412)
        assertEquals(0.1243, lambda24, 0.002)

        val fspl24 = PathLossModel.fsplAtOneMeterDb(2412)
        assertEquals(40.1, fspl24, 0.5)

        val fspl5 = PathLossModel.fsplAtOneMeterDb(5180)
        assertEquals(46.7, fspl5, 0.5)

        // At 10m link (d1=5m, d2=5m) at 2412 MHz, r1 = sqrt(0.1243 * 2.5) ~ 0.557m
        val r1 = PathLossModel.fresnelRadiusMeters(2412, 5.0, 5.0)
        assertEquals(0.557, r1, 0.03)

        assertEquals(1, PathLossModel.frequencyToWifiChannel(2412))
        assertEquals(36, PathLossModel.frequencyToWifiChannel(5180))
        assertEquals(WifiBand.BAND_5_GHZ, PathLossModel.classifyBand(5180))
    }

    @Test
    fun kalmanFilterSmoothsNoiseWhileTrackingStepChange() {
        val filter = KalmanRssiFilter(processNoiseQ = 0.25, measurementNoiseR = 3.5)
        var last = 0.0
        for (i in 0 until 20) {
            val noisy = -55.0 + if (i % 2 == 0) 2.5 else -2.5
            last = filter.update(noisy)
        }
        assertEquals(-55.0, last, 1.0)

        for (i in 0 until 25) {
            last = filter.update(-68.0)
        }
        assertEquals(-68.0, last, 0.8)
    }

    @Test
    fun fresnelMotionDetectorDistinguishesCalmVsHumanMotion() {
        val detector = FresnelMotionDetector()
        var t = 1_000L

        // 4 seconds of calm link at 10 Hz
        var latest = detector.addSample(-52.0, t, "HomeWiFi", "aa:bb:cc:dd:ee:01", 5180, 866)
        for (i in 1..40) {
            t += 100L
            val jitter = if (i % 2 == 0) 0.3 else -0.3
            latest = detector.addSample(-52.0 + jitter, t, "HomeWiFi", "aa:bb:cc:dd:ee:01", 5180, 866)
        }
        assertEquals(MotionState.CALM, latest.motionState)
        assertTrue(latest.disturbanceScore < 22)

        detector.lockCalmBaseline()

        // 4 seconds of human walking across Fresnel zone (~1.0 Hz, 6 dB shadowing + jitter)
        for (i in 1..40) {
            t += 100L
            val phase = 2.0 * Math.PI * 1.0 * (i * 0.1)
            val perturbedRssi = -56.5 + 4.5 * sin(phase) + if (i % 2 == 0) 1.2 else -1.2
            latest = detector.addSample(perturbedRssi, t, "HomeWiFi", "aa:bb:cc:dd:ee:01", 5180, 866)
        }
        assertEquals(MotionState.HUMAN_MOTION_DETECTED, latest.motionState)
        assertTrue("Expected high disturbance score, got ${latest.disturbanceScore}", latest.disturbanceScore >= 48)
    }

    @Test
    fun spatialHeatmapGridAggregatesSamplesPerCell() {
        val grid = SpatialHeatmapGrid(cellSizeMeters = 0.5f)
        grid.record(0.1f, 0.1f, -50f, 0.2f, 100L)
        grid.record(0.3f, 0.4f, -60f, 0.6f, 200L)
        grid.record(1.2f, 0.1f, -72f, 0.1f, 300L)

        val cells = grid.cells()
        assertEquals(2, cells.size)
        val firstCell = cells.first { it.gx == 0 && it.gy == 0 }
        assertEquals(2, firstCell.sampleCount)
        assertEquals(-55f, firstCell.avgRssiDbm, 0.01f)
        assertEquals(0.4f, firstCell.avgDisturbance, 0.01f)
    }

    @Test
    fun channelSpectrumAnalyzerMeasuresOverlapAndCongestion() {
        val aps = listOf(
            RfEmitter("1", "AP1", EmitterType.WIFI_ROUTER, "", 2412, 1, 20, -45, -45.0, 0.0, 2.0),
            RfEmitter("2", "AP2", EmitterType.WIFI_ROUTER, "", 2417, 2, 20, -52, -52.0, 0.0, 4.0),
            RfEmitter("3", "AP3", EmitterType.WIFI_ROUTER, "", 5180, 36, 80, -65, -65.0, 0.0, 8.0)
        )
        val loads = ChannelSpectrumAnalyzer.analyzeWifiChannels(aps)
        assertEquals(3, loads.size)
        val ch1 = loads.first { it.channel == 1 }
        val ch36 = loads.first { it.channel == 36 }
        assertTrue(ch1.congestionScore > ch36.congestionScore)
    }
}
