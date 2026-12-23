package com.adrian.energyscore

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/** Saved score + Health Services registration, shared by the activity, listener and boot receiver. */
object Energy {
    private const val PREFS = "energy"

    fun load(ctx: Context): EnergyState {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return EnergyState(
            score = p.getFloat("score", 50f).toDouble(),
            lastSampleMs = p.getLong("last", 0L),
            restingHr = p.getFloat("rest", 60f).toDouble(),
            asleep = p.getBoolean("asleep", false),
            stress = p.getFloat("stress100", -1f).toDouble(),
            stressMs = p.getLong("stressMs", 0L),
            lastHrvMs = p.getLong("hrvMs", 0L),
            range = StressRange().let { d ->
                StressRange(
                    p.getFloat("loA", d.loSpectral.toFloat()).toDouble(), p.getFloat("hiA", d.hiSpectral.toFloat()).toDouble(),
                    p.getFloat("loB", d.loRmssd.toFloat()).toDouble(), p.getFloat("hiB", d.hiRmssd.toFloat()).toDouble(),
                )
            },
        )
    }

    fun save(ctx: Context, s: EnergyState) {
        val old = load(ctx).score.toInt()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("score", s.score.toFloat())
            .putLong("last", s.lastSampleMs)
            .putFloat("rest", s.restingHr.toFloat())
            .putBoolean("asleep", s.asleep)
            .putFloat("stress100", s.stress.toFloat())
            .putLong("stressMs", s.stressMs)
            .putLong("hrvMs", s.lastHrvMs)
            .putFloat("loA", s.range.loSpectral.toFloat()).putFloat("hiA", s.range.hiSpectral.toFloat())
            .putFloat("loB", s.range.loRmssd.toFloat()).putFloat("hiB", s.range.hiRmssd.toFloat())
            .remove("stress").remove("rmssd") // old 0–1 stress format, meaning changed
            .apply()
        if (s.score.toInt() != old) {
            ComplicationDataSourceUpdateRequester
                .create(ctx, ComponentName(ctx, EnergyComplicationService::class.java))
                .requestUpdateAll()
            TileService.getUpdater(ctx).requestUpdate(EnergyTileService::class.java)
            TileService.getUpdater(ctx).requestUpdate(EnergySmallTileService::class.java)
        }
    }

    /** Load, change, save as one step: the sensor service and the passive listener write from different threads. */
    @Synchronized fun update(ctx: Context, change: (EnergyState) -> EnergyState) = save(ctx, change(load(ctx)))

    fun doses(ctx: Context): List<Dose> =
        Caffeine.decode(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("caffeine", "")!!)

    fun saveDoses(ctx: Context, doses: List<Dose>) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("caffeine", Caffeine.encode(doses)).apply()

    fun register(ctx: Context) {
        ctx.startForegroundService(Intent(ctx, EnergySensorService::class.java))
        val config = PassiveListenerConfig.builder()
            .setDataTypes(setOf(DataType.HEART_RATE_BPM))
            .setShouldUserActivityInfoBeRequested(true) // gives us the asleep/awake state
            .build()
        HealthServices.getClient(ctx).passiveMonitoringClient
            .setPassiveListenerServiceAsync(EnergyListenerService::class.java, config)
            .addListener({ Log.i("Energy", "passive listener registered") }, Runnable::run)
    }
}
