package com.adrian.energyscore

import android.os.SystemClock
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import java.time.Instant

/** Health Services calls this in the background with batches of heart-rate samples. */
class EnergyListenerService : PassiveListenerService() {

    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        // Batches arrive late: integrate over each sample's own timestamp, oldest first.
        val samples = dataPoints.getData(DataType.HEART_RATE_BPM)
            .map { it.getTimeInstant(boot).toEpochMilli() to it.value }
            .sortedBy { it.first }
        val doses = Energy.doses(this)
        Energy.update(this) { start ->
            samples.fold(start) { s, (t, hr) -> EnergyModel.step(s, hr, t, Caffeine.activeMg(doses, t)) }
        }
    }

    override fun onUserActivityInfoReceived(info: UserActivityInfo) {
        val asleep = info.userActivityState == UserActivityState.USER_ACTIVITY_ASLEEP
        Energy.update(this) { it.copy(asleep = asleep) }
    }
}
