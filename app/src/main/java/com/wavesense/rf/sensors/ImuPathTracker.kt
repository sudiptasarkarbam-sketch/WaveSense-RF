package com.wavesense.rf.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class ImuPose(
    val xMeters: Float = 0f,
    val yMeters: Float = 0f,
    val headingRadians: Float = 0f,
    val stepCount: Int = 0
)

/**
 * On-device inertial dead-reckoning for Walk-to-Map mode.
 * Uses hardware rotation vector + step detector (with linear-acceleration fallback).
 */
class ImuPathTracker(context: Context) : SensorEventListener {
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val linearAccelSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    private val _pose = MutableStateFlow(ImuPose())
    val pose: StateFlow<ImuPose> = _pose.asStateFlow()

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var lastFallbackStepMs = 0L
    private var headingOffsetRad: Float? = null
    private var currentHeadingRad = 0f
    private var running = false

    fun start() {
        if (running) return
        running = true
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        val stepRegistered = stepSensor != null &&
            sensorManager.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_FASTEST)
        if (!stepRegistered) {
            linearAccelSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this)
        running = false
    }

    fun resetOrigin() {
        headingOffsetRad = null
        _pose.value = ImuPose()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                val rawAzimuth = orientation[0]
                if (headingOffsetRad == null) {
                    headingOffsetRad = rawAzimuth
                }
                currentHeadingRad = rawAzimuth - (headingOffsetRad ?: 0f)
                val prev = _pose.value
                _pose.value = prev.copy(headingRadians = currentHeadingRad)
            }

            Sensor.TYPE_STEP_DETECTOR -> {
                advanceStep(strideMeters = 0.65f)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (stepSensor == null) {
                    val mag = sqrt(
                        event.values[0] * event.values[0] +
                            event.values[1] * event.values[1] +
                            event.values[2] * event.values[2]
                    )
                    val now = System.currentTimeMillis()
                    if (mag > 2.4f && now - lastFallbackStepMs > 420L) {
                        lastFallbackStepMs = now
                        advanceStep(strideMeters = 0.62f)
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun advanceStep(strideMeters: Float) {
        val prev = _pose.value
        val dx = sin(currentHeadingRad) * strideMeters
        val dy = -cos(currentHeadingRad) * strideMeters
        _pose.value = ImuPose(
            xMeters = (prev.xMeters + dx).coerceIn(-25f, 25f),
            yMeters = (prev.yMeters + dy).coerceIn(-25f, 25f),
            headingRadians = currentHeadingRad,
            stepCount = prev.stepCount + 1
        )
    }
}
