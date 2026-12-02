package com.adrian.energyscore

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import com.samsung.android.service.health.tracking.ConnectionListener
import com.samsung.android.service.health.tracking.HealthTracker
import com.samsung.android.service.health.tracking.HealthTrackerException
import com.samsung.android.service.health.tracking.HealthTrackingService
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import com.samsung.android.service.health.tracking.data.ValueKey

/**
 * Keeps Samsung's continuous heart-rate tracker (1 Hz + beat-to-beat intervals) running.
 * With the screen off the sensor hub batches ~10 min of data without waking the CPU.
 */
class EnergySensorService : Service() {
    private var tracking: HealthTrackingService? = null
    private var tracker: HealthTracker? = null
    private val windows = BeatWindows()
    private var lastCallMs = 0L

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("energy", "Energy tracking", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "energy")
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("Energy score is tracking")
            .setOngoing(true)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)

        tracking = HealthTrackingService(object : ConnectionListener {
            override fun onConnectionSuccess() {
                tracker = tracking?.getHealthTracker(HealthTrackerType.HEART_RATE_CONTINUOUS)
                tracker?.setEventListener(listener)
                Log.i(TAG, "continuous HR + IBI tracking started")
            }
            override fun onConnectionEnded() {}
            override fun onConnectionFailed(e: HealthTrackerException) {
                // Usually: Health Sensor Service developer mode is off (SDK policy error).
                Log.e(TAG, "sensor SDK connection failed: code ${e.errorCode}")
                stopSelf()
            }
        }, this).also { it.connectService() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    private val listener = object : HealthTracker.TrackerEventListener {
        override fun onDataReceived(points: List<DataPoint>) {
            if (points.isEmpty()) return
            val sorted = points.sortedBy { it.timestamp }
            val now = sorted.last().timestamp
            // Screen on: one point per second. Screen off: ~10 min batches, all beats in the first point.
            if (now - lastCallMs > 15 * 60_000) windows.reset() // long silence: don't join beats across the gap
            lastCallMs = now
            val beats = sorted.flatMap { p ->
                val ibi = p.getValue(ValueKey.HeartRateSet.IBI_LIST) ?: emptyList()
                val status = p.getValue(ValueKey.HeartRateSet.IBI_STATUS_LIST) ?: emptyList()
                ibi.zip(status) { b, st -> b to (st == 0) } // status 0 = valid beat
            }
            val ready = windows.add(beats, now)
            if (sorted.size > 1) Log.i(TAG, "batch: ${sorted.size} points, ${beats.size} beats, ${beats.count { it.second }} valid")

            Energy.update(this@EnergySensorService) { start ->
                var s = start
                for ((rr, end) in ready) {
                    s = EnergyModel.hrv(s, rr, end)
                    Log.i(TAG, "window ${rr.sum() / 1000}s hr=${60_000 / rr.average().toInt()} stress=${s.stress.toInt()}")
                }
                for (p in sorted) {
                    val hr = p.getValue(ValueKey.HeartRateSet.HEART_RATE) ?: 0
                    val hrStatus = p.getValue(ValueKey.HeartRateSet.HEART_RATE_STATUS) ?: 0
                    if (hrStatus == 1) s = EnergyModel.step(s, hr.toDouble(), p.timestamp) // 1 = valid reading
                }
                s
            }
        }
        override fun onFlushCompleted() {}
        override fun onError(error: HealthTracker.TrackerError) { Log.e(TAG, "tracker error: $error") }
    }

    override fun onDestroy() {
        tracker?.unsetEventListener()
        tracking?.disconnectService()
        super.onDestroy()
    }

    private companion object { const val TAG = "Energy" }
}
