package com.wavesense.rf.physics

/**
 * Lightweight 1D Kalman filter for smoothing scalar RSSI measurements (in dBm)
 * while preserving genuine 3-12 dB human-shadowing transitions.
 */
class KalmanRssiFilter(
    private val processNoiseQ: Double = 0.25,
    private val measurementNoiseR: Double = 3.5
) {
    private var initialized = false
    private var xEstimate = 0.0
    private var pError = 1.0

    fun update(measurementDbm: Double): Double {
        if (!initialized) {
            xEstimate = measurementDbm
            pError = 1.0
            initialized = true
            return xEstimate
        }

        // Prediction
        val pPredicted = pError + processNoiseQ

        // Measurement update
        val kalmanGain = pPredicted / (pPredicted + measurementNoiseR)
        xEstimate += kalmanGain * (measurementDbm - xEstimate)
        pError = (1.0 - kalmanGain) * pPredicted

        return xEstimate
    }

    fun currentEstimate(): Double = xEstimate

    fun reset() {
        initialized = false
        xEstimate = 0.0
        pError = 1.0
    }
}
