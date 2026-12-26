package com.wavesense.rf.physics

import com.wavesense.rf.model.ChannelLoad
import com.wavesense.rf.model.EmitterType
import com.wavesense.rf.model.RfEmitter
import com.wavesense.rf.model.WifiBand
import kotlin.math.abs

object ChannelSpectrumAnalyzer {

    fun analyzeWifiChannels(emitters: List<RfEmitter>): List<ChannelLoad> {
        val wifiAps = emitters.filter { it.type == EmitterType.WIFI_ROUTER && it.channel > 0 }
        if (wifiAps.isEmpty()) return emptyList()

        val byChannel = wifiAps.groupBy { it.channel }
        return byChannel.entries.map { (ch, aps) ->
            val freq = aps.first().frequencyMhz
            val band = PathLossModel.classifyBand(freq)
            val strongest = aps.maxOf { it.rawRssiDbm }

            // Include adjacent overlapping interference on 2.4 GHz (channels within +-3)
            val overlappingPower = if (band == WifiBand.BAND_2_4_GHZ) {
                wifiAps.filter {
                    PathLossModel.classifyBand(it.frequencyMhz) == WifiBand.BAND_2_4_GHZ &&
                        abs(it.channel - ch) <= 3
                }.sumOf { ap ->
                    val weight = 1.0 - (abs(ap.channel - ch) * 0.25)
                    ((ap.rawRssiDbm + 100).coerceIn(0, 70) / 70.0) * weight
                }
            } else {
                aps.sumOf { ap ->
                    ((ap.rawRssiDbm + 100).coerceIn(0, 70) / 70.0)
                }
            }

            ChannelLoad(
                channel = ch,
                frequencyMhz = freq,
                band = band,
                apCount = aps.size,
                strongestDbm = strongest,
                congestionScore = (overlappingPower / 3.0).toFloat().coerceIn(0f, 1f)
            )
        }.sortedWith(compareBy({ it.band.ordinal }, { it.channel }))
    }
}
