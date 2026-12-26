package com.wavesense.rf.physics

import com.wavesense.rf.model.HeatmapCell
import com.wavesense.rf.model.WalkPathPoint
import kotlin.math.floor

/**
 * Spatial 2D grid accumulator (0.5m resolution by default) for Walk-to-Map RF heatmap mode.
 */
class SpatialHeatmapGrid(
    private val cellSizeMeters: Float = 0.5f,
    private val maxPathPoints: Int = 600
) {
    private data class Accumulator(
        var rssiSum: Float = 0f,
        var disturbanceSum: Float = 0f,
        var count: Int = 0
    )

    private val grid = LinkedHashMap<Pair<Int, Int>, Accumulator>()
    private val path = ArrayList<WalkPathPoint>()

    @Synchronized
    fun record(xMeters: Float, yMeters: Float, rssiDbm: Float, disturbance: Float, timestampMs: Long) {
        val gx = floor(xMeters / cellSizeMeters).toInt()
        val gy = floor(yMeters / cellSizeMeters).toInt()
        val key = gx to gy
        val acc = grid.getOrPut(key) { Accumulator() }
        acc.rssiSum += rssiDbm
        acc.disturbanceSum += disturbance
        acc.count += 1

        path.add(WalkPathPoint(xMeters, yMeters, rssiDbm, disturbance, timestampMs))
        if (path.size > maxPathPoints) {
            path.removeAt(0)
        }
    }

    @Synchronized
    fun cells(): List<HeatmapCell> = grid.entries.map { (key, acc) ->
        val (gx, gy) = key
        HeatmapCell(
            gx = gx,
            gy = gy,
            xMeters = (gx + 0.5f) * cellSizeMeters,
            yMeters = (gy + 0.5f) * cellSizeMeters,
            avgRssiDbm = acc.rssiSum / acc.count,
            avgDisturbance = acc.disturbanceSum / acc.count,
            sampleCount = acc.count
        )
    }

    @Synchronized
    fun walkPath(): List<WalkPathPoint> = path.toList()

    @Synchronized
    fun clear() {
        grid.clear()
        path.clear()
    }
}
