package com.wavesense.rf.physics

import com.wavesense.rf.model.LinkMotionAnalysis
import com.wavesense.rf.model.MotionState
import com.wavesense.rf.model.RssiSample
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Analyzes high-rate connected Wi-Fi RSSI time series to detect human-induced
 * multipath & Fresnel-zone perturbations on a single stock smartphone.
 */
class FresnelMotionDetector(
    private val maxHistorySamples: Int = 240 // ~24 seconds at 10 Hz
) {
    private val filter = KalmanRssiFilter(processNoiseQ = 0.35, measurementNoiseR = 2.8)
    private val history = ArrayDeque<RssiSample>(maxHistorySamples + 8)
    private var calibratedBaselineDbm: Double? = null

    @Synchronized
    fun addSample(
        rawDbm: Double,
        timestampMs: Long,
        connectedSsid: String?,
        connectedBssid: String?,
        frequencyMhz: Int,
        linkSpeedMbps: Int,
        rttDistanceMeters: Double? = null
    ): LinkMotionAnalysis {
        val filtered = filter.update(rawDbm)
        val sample = RssiSample(timestampMs = timestampMs, rawDbm = rawDbm, filteredDbm = filtered)
        history.addLast(sample)
        while (history.size > maxHistorySamples) {
            history.removeFirst()
        }

        val allSamples = history.toList()
        val shortCutoffMs = timestampMs - 2_200L
        val longCutoffMs = timestampMs - 16_000L

        val shortWindow = allSamples.filter { it.timestampMs >= shortCutoffMs }
            .ifEmpty { allSamples.takeLast(1) }
        val longWindow = allSamples.filter { it.timestampMs >= longCutoffMs }
            .ifEmpty { allSamples }

        // Compute adaptive baseline if user has not explicitly locked a calm baseline
        val adaptiveBaseline = longWindow.map { it.filteredDbm }.average()
        val baseline = calibratedBaselineDbm ?: adaptiveBaseline

        val shortMean = shortWindow.map { it.rawDbm }.average()
        val shortVariance = if (shortWindow.size > 1) {
            shortWindow.sumOf { (it.rawDbm - shortMean) * (it.rawDbm - shortMean) } / shortWindow.size
        } else 0.0
        val shortStdDev = sqrt(shortVariance)

        val baselineDev = abs(filtered - baseline)
        val peakToPeak = if (shortWindow.size > 1) {
            shortWindow.maxOf { it.rawDbm } - shortWindow.minOf { it.rawDbm }
        } else 0.0

        val sampleRateHz = estimateSampleRateHz(allSamples)
        val motionBandEnergy = computeMotionBandEnergy(allSamples, sampleRateHz)

        // Weighted score from real signal physics:
        // - Short-term RSSI jitter (stdDev > 1.2 dB)
        // - Excursion from calm baseline (> 2.5 dB indicates shadowing/Fresnel interruption)
        // - Peak-to-peak swing
        // - 0.3 - 2.2 Hz human walking cadence Goertzel energy
        val stdComponent = (shortStdDev / 3.2).coerceIn(0.0, 1.0) * 35.0
        val devComponent = (baselineDev / 5.5).coerceIn(0.0, 1.0) * 30.0
        val p2pComponent = (peakToPeak / 9.0).coerceIn(0.0, 1.0) * 15.0
        val spectralComponent = (motionBandEnergy / 12.0).coerceIn(0.0, 1.0) * 20.0

        val score = (stdComponent + devComponent + p2pComponent + spectralComponent)
            .toInt()
            .coerceIn(0, 100)

        val motionState = when {
            score >= 48 || (shortStdDev >= 2.2 && baselineDev >= 2.5) -> MotionState.HUMAN_MOTION_DETECTED
            score >= 22 || shortStdDev >= 1.25 -> MotionState.SUBTLE_PERTURBATION
            else -> MotionState.CALM
        }

        val estimatedDist = rttDistanceMeters
            ?: PathLossModel.estimateWifiDistanceMeters(filtered, frequencyMhz)
        val halfD = estimatedDist / 2.0
        val fresnelR1 = PathLossModel.fresnelRadiusMeters(frequencyMhz, halfD, halfD)
        val wavelength = PathLossModel.wavelengthMeters(frequencyMhz)

        return LinkMotionAnalysis(
            connectedSsid = connectedSsid,
            connectedBssid = connectedBssid,
            frequencyMhz = frequencyMhz,
            linkSpeedMbps = linkSpeedMbps,
            currentRawDbm = rawDbm,
            filteredDbm = filtered,
            baselineDbm = baseline,
            shortTermStdDevDb = shortStdDev,
            baselineDeviationDb = baselineDev,
            motionBandEnergy = motionBandEnergy,
            disturbanceScore = score,
            motionState = motionState,
            fresnelRadiusMeters = fresnelR1,
            wavelengthMeters = wavelength,
            estimatedLinkDistanceMeters = estimatedDist,
            isRttMeasured = rttDistanceMeters != null,
            sampleRateHz = sampleRateHz,
            samples = allSamples.takeLast(120)
        )
    }

    @Synchronized
    fun lockCalmBaseline() {
        if (history.isEmpty()) return
        val recent = history.takeLast(30)
        calibratedBaselineDbm = recent.map { it.filteredDbm }.average()
    }

    @Synchronized
    fun clearBaseline() {
        calibratedBaselineDbm = null
    }

    @Synchronized
    fun reset() {
        history.clear()
        filter.reset()
        calibratedBaselineDbm = null
    }

    private fun estimateSampleRateHz(samples: List<RssiSample>): Double {
        if (samples.size < 2) return 0.0
        val spanMs = (samples.last().timestampMs - samples.first().timestampMs).coerceAtLeast(100L)
        return ((samples.size - 1) * 1000.0) / spanMs
    }

    /**
     * Goertzel magnitude across human motion cadence frequencies (0.35 Hz, 0.75 Hz, 1.3 Hz, 2.0 Hz)
     * on the mean-removed recent 5 seconds of RSSI readings.
     */
    private fun computeMotionBandEnergy(samples: List<RssiSample>, sampleRateHz: Double): Double {
        if (samples.size < 12 || sampleRateHz < 2.0) return 0.0
        val window = samples.takeLast(60)
        val mean = window.map { it.rawDbm }.average()
        val detrended = window.map { it.rawDbm - mean }
        val n = detrended.size
        val targetFreqs = doubleArrayOf(0.35, 0.75, 1.3, 2.0)
        var energySum = 0.0

        for (targetHz in targetFreqs) {
            if (targetHz >= sampleRateHz / 2.0) continue
            val k = (0.5 + (n * targetHz) / sampleRateHz).toInt().coerceAtLeast(1)
            val omega = (2.0 * PI * k) / n
            val coeff = 2.0 * cos(omega)
            var q0 = 0.0
            var q1 = 0.0
            var q2 = 0.0
            for (x in detrended) {
                q0 = coeff * q1 - q2 + x
                q2 = q1
                q1 = q0
            }
            val magSq = q1 * q1 + q2 * q2 - q1 * q2 * coeff
            energySum += sqrt(magSq.coerceAtLeast(0.0)) / n
        }
        return energySum
    }
}
