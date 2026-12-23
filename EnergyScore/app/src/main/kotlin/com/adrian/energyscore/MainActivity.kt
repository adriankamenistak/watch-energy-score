package com.adrian.energyscore

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.BODY_SENSORS
import android.Manifest.permission.BODY_SENSORS_BACKGROUND
import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date

/** Look of Adrian's portfolio site (WEB-page/public/styles.css): black, cream, one red, blobs and tilted cards. */
class MainActivity : Activity() {
    private lateinit var blob: BlobView
    private lateinit var score: TextView
    private lateinit var status: TextView
    private lateinit var stress: TextView
    private lateinit var restingHr: TextView
    private lateinit var caffeine: TextView
    private lateinit var lastDose: TextView
    private lateinit var amount: TextView
    private lateinit var time: TextView
    private lateinit var undo: Button
    private var mg = 80      // one espresso / small energy drink
    private var minutesAgo = 0
    private val asked = mutableSetOf<String>() // ask each permission once per launch, no nag loop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blob = BlobView(this)
        score = text(84f, CREAM, bold = true)
        status = text(15f, CREAM)
        stress = text(34f, INK, bold = true)
        restingHr = text(34f, CREAM, bold = true)
        caffeine = text(44f, INK, bold = true)
        lastDose = text(14f, INK)
        amount = text(20f, CREAM, bold = true)
        time = text(16f, CREAM, bold = true)
        undo = button("Undo last", Color.BLACK) { Energy.saveDoses(this, Energy.doses(this).dropLast(1)); showCaffeine() }
        undo.background = RippleDrawable(RIPPLE, rounded(Color.BLACK).apply { setStroke(dp(2), CREAM) }, null)

        val screen = resources.displayMetrics.widthPixels
        val hero = FrameLayout(this).apply {
            addView(blob, MATCH_PARENT, MATCH_PARENT)
            addView(column().apply {
                gravity = Gravity.CENTER
                setPadding(dp(28), 0, dp(28), 0)
                addView(text(16f, CREAM).apply { text = "Energy" })
                addView(score)
                addView(status)
            }, MATCH_PARENT, MATCH_PARENT)
        }
        val cards = column().apply {
            val side = screen / 12 // keep clear of the round edge
            setPadding(side, dp(4), side, screen / 4)
            clipToPadding = false // tilted corners stick out a little
            addView(LinearLayout(context).apply {
                clipChildren = false
                addView(card("Stress", CREAM, INK, floatArrayOf(40f, 16f, 40f, 16f), stress).apply { rotation = -2f },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(card("Resting HR", SURFACE, SAND, floatArrayOf(16f, 40f, 16f, 40f), restingHr).apply { rotation = 1.5f },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { topMargin = dp(10) })
            })
            row(card("Caffeine in your body", CREAM, INK, floatArrayOf(36f, 36f, 36f, 36f), caffeine, SquiggleView(context), lastDose)
                .apply { rotation = -1f })
            row(stepper(amount, "Less caffeine", "More caffeine") { mg = (mg + 10 * it).coerceIn(10, 500) })
            row(stepper(time, "Earlier", "Later") { minutesAgo = (minutesAgo - 15 * it).coerceIn(0, 24 * 60) })
            row(button("Add caffeine", RED) {
                Energy.saveDoses(this@MainActivity, Energy.doses(this@MainActivity) + Dose(drunkAt(), mg))
                minutesAgo = 0
                showCaffeine()
            }, dp(52))
            row(undo, dp(48))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(column().apply {
                addView(hero, MATCH_PARENT, screen)
                // pulled up under the blob, so the first screen shows there is more below
                addView(cards, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = -dp(24) })
            })
            isFocusableInTouchMode = true
            requestFocus() // the bezel scrolls only a focused view
        })
    }

    private fun drunkAt() = System.currentTimeMillis() - minutesAgo * 60_000L

    private fun showCaffeine() {
        val doses = Energy.doses(this)
        fun clock(ms: Long) = DateFormat.getTimeFormat(this).format(Date(ms))
        caffeine.text = "${Caffeine.activeMg(doses, System.currentTimeMillis()).toInt()} mg"
        lastDose.text = doses.lastOrNull()?.let { "Last: ${it.mg} mg, ${clock(it.timeMs)}" } ?: "Nothing added yet"
        amount.text = "$mg mg"
        time.text = if (minutesAgo == 0) "Now" else "${clock(drunkAt())}\n${minutesAgo / 60}h ${minutesAgo % 60}m ago"
        undo.isEnabled = doses.isNotEmpty()
        undo.alpha = if (undo.isEnabled) 1f else 0.4f
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }

    private fun LinearLayout.row(v: View, height: Int = WRAP_CONTENT) =
        addView(v, LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = dp(6) })

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        gravity = Gravity.CENTER
        textSize = size
        setTextColor(color)
        typeface = Typeface.create(Blob.FONT, if (bold) 700 else 400, false)
        includeFontPadding = false
    }

    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(26).toFloat() }

    /** [corners] in dp: top left, top right, bottom right, bottom left. */
    private fun card(title: String, color: Int, titleColor: Int, corners: FloatArray, vararg content: View) = column().apply {
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadii = corners.flatMap { c -> dp(c.toInt()).toFloat().let { listOf(it, it) } }.toFloatArray()
        }
        setPadding(dp(8), dp(14), dp(8), dp(14))
        addView(text(14f, titleColor).apply { text = title })
        content.forEach { addView(it) }
    }

    private fun button(label: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        typeface = Typeface.create(Blob.FONT, 600, false)
        background = RippleDrawable(RIPPLE, rounded(color), null)
        stateListAnimator = null
        setPadding(0, 0, 0, 0)
        setOnClickListener { onClick() }
    }

    private fun stepper(value: TextView, minus: String, plus: String, change: (Int) -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        background = rounded(SURFACE)
        fun side(label: String, by: Int) = button(label, LIFT) { change(by); showCaffeine() }
            .apply { textSize = 24f; contentDescription = if (by > 0) plus else minus }
        addView(side("−", -1), dp(52), dp(52))
        addView(value, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(side("+", 1), dp(52), dp(52))
    }

    override fun onResume() {
        super.onResume()
        showCaffeine()
        val s = Energy.load(this)
        val measured = s.lastSampleMs != 0L
        blob.score = if (measured) s.score.toInt() else 0
        score.text = if (measured) "${s.score.toInt()}" else "—"
        stress.text = if (s.stress >= 0) "${s.stress.toInt()}" else "—"
        restingHr.text = if (measured) "${s.restingHr.toInt()}" else "—"
        // Android asks for background sensor access only after the foreground one is granted.
        val missing = when {
            !granted(BODY_SENSORS) || !granted(ACTIVITY_RECOGNITION) -> arrayOf(BODY_SENSORS, ACTIVITY_RECOGNITION)
            !granted(BODY_SENSORS_BACKGROUND) -> arrayOf(BODY_SENSORS_BACKGROUND)
            else -> null
        }
        if (missing != null) {
            status.text = "Allow heart rate:\n\"All the time\""
            if (asked.addAll(missing)) requestPermissions(missing, 1)
            return
        }
        Energy.register(this)
        status.text = when {
            !measured -> "Waiting for\nheart rate"
            s.asleep -> "Asleep, charging"
            s.stress < 0 -> "Sit still to\nmeasure stress"
            else -> "Awake"
        }
    }

    private fun granted(p: String) = checkSelfPermission(p) == PERMISSION_GRANTED

    private companion object {
        // The site's colors
        const val SURFACE = Blob.SURFACE
        val LIFT = 0xFF4A4A4A.toInt() // lighter than the site's, so the buttons stand out on a small screen
        const val CREAM = Blob.CREAM
        val SAND = 0xFFC5C9C6.toInt()
        val INK = 0xFF121212.toInt()
        const val RED = Blob.RED
        val RIPPLE: ColorStateList = ColorStateList.valueOf(0x40EEF0EE)
    }
}

/** Full-screen score blob behind the text. Fills up to the score, then keeps waving while it is on screen. */
private class BlobView(ctx: Context) : View(ctx) {
    private var shown = 0f
    private var fill: ValueAnimator? = null
    private val motion = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 12_000
        interpolator = LinearInterpolator()
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
    }

    var score = 0
        set(v) {
            field = v
            fill?.cancel()
            fill = ValueAnimator.ofFloat(shown, v.toFloat()).apply {
                duration = 1_400
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    /** Moves only while visible, so a closed app or a dark screen costs no battery. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) motion.start() else motion.cancel()
    }

    override fun onDraw(canvas: Canvas) =
        Blob.drawScreen(canvas, width.toFloat(), shown, motion.animatedFraction % 1)
}

/** The site's hand-drawn red underline. */
private class SquiggleView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3 * d
        color = Blob.RED
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (16 * d).toInt())

    override fun onDraw(canvas: Canvas) = canvas.drawPath(Path().apply {
        moveTo(width / 2 - 48 * d, 9 * d)
        rQuadTo(12 * d, -9 * d, 24 * d, -1 * d)
        rQuadTo(12 * d, 8 * d, 24 * d, 0f)
        rQuadTo(12 * d, -8 * d, 24 * d, 0f)
        rQuadTo(12 * d, 6 * d, 24 * d, -1 * d)
    }, paint)
}

/** Passive listener registrations don't survive a reboot, so register again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Energy.register(ctx)
    }
}
