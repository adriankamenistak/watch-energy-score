package com.adrian.energyscore

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
 * Runs Samsung's continuous heart-rate tracker (1 Hz + beat-to-beat intervals) for 4 min of every 15,
 * enough for one 3-min stress window per cycle; running it nonstop cost ~13% battery overnight.
 * The passive Health Services listener still feeds heart rate in between.
 */
class EnergySensorService : Service() {
    private var tracking: HealthTrackingService? = null
    private var tracker: HealthTracker? = null
    private val windows = BeatWindows()
    private var lastCallMs = 0L
    private var on = false
    private var onSinceMs = 0L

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
                startTracking()
            }
            override fun onConnectionEnded() {}
            override fun onConnectionFailed(e: HealthTrackerException) {
                // Usually: Health Sensor Service developer mode is off (SDK policy error).
                Log.e(TAG, "sensor SDK connection failed: code ${e.errorCode}")
                stopSelf()
            }
        }, this).also { it.connectService() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> startTracking()
            STOP -> stopTracking()
        }
        return START_STICKY
    }

    private fun startTracking() {
        val t = tracker ?: return
        if (on) return
        windows.reset() // beats from the last cycle are 11 min old: never join them
        t.setEventListener(listener)
        on = true
        onSinceMs = System.currentTimeMillis()
        // Inexact + allow-while-idle: no exact-alarm permission needed; a late stop only means a longer run.
        alarm(STOP, onSinceMs + ON_MS)
        alarm(START, onSinceMs + CYCLE_MS)
        Log.i(TAG, "tracking on")
    }

    /** Flush first so the batch held by the sensor hub arrives, then unset in onFlushCompleted. */
    private fun stopTracking() {
        if (!on) return
        on = false
        if (tracker?.flush() != true) tracker?.unsetEventListener()
        Log.i(TAG, "tracking off")
    }

    private fun alarm(action: String, atMs: Long) {
        val pi = PendingIntent.getService(this, action.hashCode(), Intent(this, EnergySensorService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
    }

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

            val doses = Energy.doses(this@EnergySensorService)
            Energy.update(this@EnergySensorService) { start ->
                var s = start
                for ((segs, end) in ready) {
                    s = EnergyModel.hrv(s, segs, end)
                    Log.i(TAG, "window ${segs.size} segments, ${segs.sumOf { it.size }} beats, stress=${s.stress.toInt()}")
                }
                for (p in sorted) {
                    val hr = p.getValue(ValueKey.HeartRateSet.HEART_RATE) ?: 0
                    val hrStatus = p.getValue(ValueKey.HeartRateSet.HEART_RATE_STATUS) ?: 0
                    if (hrStatus == 1) s = EnergyModel.step(s, hr.toDouble(), p.timestamp, Caffeine.activeMg(doses, p.timestamp)) // 1 = valid reading
                }
                s
            }
            // Backup for a stop alarm that Doze delayed: this call already woke the CPU.
            if (on && System.currentTimeMillis() - onSinceMs >= ON_MS) stopTracking()
        }
        override fun onFlushCompleted() { if (!on) tracker?.unsetEventListener() }
        override fun onError(error: HealthTracker.TrackerError) { Log.e(TAG, "tracker error: $error") }
    }

    override fun onDestroy() {
        tracker?.unsetEventListener()
        tracking?.disconnectService()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Energy"
        const val START = "start"
        const val STOP = "stop"
        const val ON_MS = 4 * 60_000L
        const val CYCLE_MS = 15 * 60_000L
    }
}
