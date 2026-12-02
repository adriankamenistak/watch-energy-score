package com.adrian.energyscore

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.BODY_SENSORS
import android.Manifest.permission.BODY_SENSORS_BACKGROUND
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var view: TextView
    private val asked = mutableSetOf<String>() // ask each permission once per launch, no nag loop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = TextView(this).apply { gravity = Gravity.CENTER; textSize = 18f; setPadding(24, 24, 24, 24) }
        setContentView(view)
    }

    override fun onResume() {
        super.onResume()
        // Android asks for background sensor access only after the foreground one is granted.
        val missing = when {
            !granted(BODY_SENSORS) || !granted(ACTIVITY_RECOGNITION) -> arrayOf(BODY_SENSORS, ACTIVITY_RECOGNITION)
            !granted(BODY_SENSORS_BACKGROUND) -> arrayOf(BODY_SENSORS_BACKGROUND)
            else -> null
        }
        if (missing != null) {
            view.text = "Allow heart rate access\n(set it to \"All the time\")"
            if (asked.addAll(missing)) requestPermissions(missing, 1)
            return
        }
        Energy.register(this)
        val s = Energy.load(this)
        view.text = if (s.lastSampleMs == 0L) "Energy\n—\n\nwaiting for heart rate…"
        else "Energy\n${s.score.toInt()}\n\n${if (s.asleep) "charging (asleep)" else "awake"}\nresting HR ${s.restingHr.toInt()}" +
            if (s.stress >= 0) "\nstress ${s.stress.toInt()}" else "\nstress: waiting for a still minute…"
    }

    private fun granted(p: String) = checkSelfPermission(p) == PERMISSION_GRANTED
}

/** Passive listener registrations don't survive a reboot, so register again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Energy.register(ctx)
    }
}
