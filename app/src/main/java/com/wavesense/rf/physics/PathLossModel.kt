package com.wavesense.rf.physics

import com.wavesense.rf.model.WifiBand
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

object PathLossModel {
    private const val SPEED_OF_LIGHT_MPS = 299_792_458.0

    fun wavelengthMeters(frequencyMhz: Int): Double {
        if (frequencyMhz <= 0) return 0.125
        val freqHz = frequencyMhz * 1_000_000.0
        return SPEED_OF_LIGHT_MPS / freqHz
    }

    /**
     * Free-space path loss at 1 meter in dB: 20*log10(4*pi*f / c).
     * ~40.0 dB at 2400 MHz, ~46.4 dB at 5000 MHz.
     */
    fun fsplAtOneMeterDb(frequencyMhz: Int): Double {
        val lambda = wavelengthMeters(frequencyMhz)
        return 20.0 * log10((4.0 * Math.PI) / lambda)
    }

    /**
     * Indoor log-distance path loss distance estimate.
     * Defaults: router EIRP ~ 18 dBm, BLE phone/beacon Tx ~ 0 dBm (at 1m ref ~ -59 dBm).
     */
    fun estimateWifiDistanceMeters(
        rssiDbm: Double,
        frequencyMhz: Int,
        txPowerDbm: Double = 18.0,
        pathLossExponent: Double = 2.8
    ): Double {
        val pl1m = fsplAtOneMeterDb(frequencyMhz)
        val pathLoss = (txPowerDbm - rssiDbm).coerceAtLeast(pl1m - 8.0)
        val exponent = (pathLoss - pl1m) / (10.0 * pathLossExponent)
        return 10.0.pow(exponent).coerceIn(0.4, 85.0)
    }

    fun estimateBleDistanceMeters(
        rssiDbm: Double,
        measuredPowerAt1mDbm: Double = -59.0,
        pathLossExponent: Double = 2.4
    ): Double {
        val ratioDb = measuredPowerAt1mDbm - rssiDbm
        val d = 10.0.pow(ratioDb / (10.0 * pathLossExponent))
        return d.coerceIn(0.25, 45.0)
    }

    /**
     * First Fresnel zone radius at midpoint (or arbitrary d1, d2 from Tx and Rx).
     * r1 = sqrt(lambda * d1 * d2 / (d1 + d2))
     */
    fun fresnelRadiusMeters(
        frequencyMhz: Int,
        d1Meters: Double,
        d2Meters: Double
    ): Double {
        if (d1Meters <= 0.0 || d2Meters <= 0.0) return 0.0
        val lambda = wavelengthMeters(frequencyMhz)
        return sqrt(lambda * (d1Meters * d2Meters) / (d1Meters + d2Meters))
    }

    fun classifyBand(frequencyMhz: Int): WifiBand = when (frequencyMhz) {
        in 2400..2500 -> WifiBand.BAND_2_4_GHZ
        in 5150..5925 -> WifiBand.BAND_5_GHZ
        in 5926..7125 -> WifiBand.BAND_6_GHZ
        else -> WifiBand.UNKNOWN
    }

    fun frequencyToWifiChannel(frequencyMhz: Int): Int = when (frequencyMhz) {
        2484 -> 14
        in 2412..2472 -> (frequencyMhz - 2407) / 5
        in 5170..5885 -> (frequencyMhz - 5000) / 5
        in 5955..7115 -> (frequencyMhz - 5950) / 5
        else -> 0
    }
}
