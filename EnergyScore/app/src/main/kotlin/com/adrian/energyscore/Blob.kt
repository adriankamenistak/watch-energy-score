package com.adrian.energyscore

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.sin

/** The red blob from Adrian's portfolio site as a 0–100 gauge. Tiles slide [liquid] up behind a picture with a blob-shaped hole. */
object Blob {
    const val SURFACE = 0xFF272727.toInt()
    const val CREAM = 0xFFEEF0EE.toInt()
    const val RED = 0xFFC81E14.toInt()
    const val EMPTY = 0xFF454545.toInt()

    /** Samsung One UI font; other watches get their default. */
    val FONT: Typeface = Typeface.create("sec", Typeface.NORMAL)

    /** Full screen: two grey blobs at the edges and the gauge in the middle. [phase] 0–1 is one loop of the motion. */
    fun drawScreen(canvas: Canvas, width: Float, score: Float, phase: Float) {
        drawEdges(canvas, width)
        val u = width / 100
        drawGauge(canvas, 9 * u, 7 * u, 82 * u, score, phase)
    }

    private fun drawEdges(canvas: Canvas, width: Float) {
        val u = width / 100
        val grey = paint(SURFACE)
        canvas.drawPath(shape(-14 * u, 58 * u, 38 * u, 36 * u), grey)
        canvas.drawPath(shape(78 * u, 4 * u, 34 * u, 34 * u), grey)
    }

    /** Fills from the bottom. In one loop the waves pass 4 times and the blob sways once; the liquid stays level. */
    private fun drawGauge(canvas: Canvas, x: Float, y: Float, size: Float, score: Float, phase: Float) {
        val sway = 5 * sin(2 * PI * phase).toFloat()
        val body = shape(x, y, size, size).apply {
            transform(Matrix().apply { setRotate(sway, x + size / 2, y + size / 2) })
        }
        canvas.drawPath(body, paint(EMPTY))
        if (score <= 0) return
        val level = y + size * (1 - score / 100)
        val left = x - size + size / 2 * (phase * 4 % 1) // starts outside, so the moving wave never shows its end
        canvas.drawPath(wave(left, level, size, y + size * 1.1f).apply { op(body, Path.Op.INTERSECT) }, paint(RED))
    }

    /** Red down to [bottom] with a wavy top, 2.5 blobs wide. The wave repeats every half blob. */
    private fun wave(left: Float, level: Float, size: Float, bottom: Float) = Path().apply {
        moveTo(left, level)
        repeat(5) {
            rQuadTo(size / 8, -size * .06f, size / 4, 0f)
            rQuadTo(size / 8, size * .06f, size / 4, 0f)
        }
        rLineTo(0f, bottom - level)
        lineTo(left, bottom)
        close()
    }

    /** Tiles: the liquid at its final level, twice as wide as the blob so it can slide sideways. */
    fun liquid(px: Int, score: Int): Bitmap = bitmap(px * 2, px) {
        if (score > 0) it.drawPath(wave(0f, px * (1 - score / 100f), px.toFloat(), px.toFloat()), paint(RED))
    }

    /** Full-page tile: everything except a hole for the liquid. */
    fun screenFront(px: Int, score: Int): Bitmap = bitmap(px, px) {
        it.drawColor(Color.BLACK)
        drawEdges(it, px.toFloat())
        it.drawPath(shape(px * .09f, px * .07f, px * .82f, px * .82f), hole)
        text(it, "Energy", px * .5f, px * .29f, px * .075f, 400)
        text(it, "$score", px * .5f, px * .63f, px * .36f, 700)
    }

    /** Small tile: the card around a hole for the liquid, with the score. */
    fun gaugeFront(px: Int, score: Int): Bitmap = bitmap(px, px) {
        it.drawColor(SURFACE)
        it.drawPath(shape(0f, 0f, px.toFloat(), px.toFloat()), hole)
        text(it, "$score", px * .5f, px * .64f, px * if (score < 100) .42f else .34f, 700)
    }

    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR }

    private fun bitmap(width: Int, height: Int, draw: (Canvas) -> Unit) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun text(canvas: Canvas, s: String, x: Float, baseline: Float, size: Float, weight: Int) =
        canvas.drawText(s, x, baseline, paint(CREAM).apply {
            textAlign = Paint.Align.CENTER
            textSize = size
            typeface = Typeface.create(FONT, weight, false)
        })

    private fun paint(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }

    /** CSS border-radius 60% 40% 55% 45% / 50% 60% 40% 50%, the same shape as on the site. */
    private fun shape(x: Float, y: Float, w: Float, h: Float) = Path().apply {
        addRoundRect(x, y, x + w, y + h, floatArrayOf(
            .60f * w, .50f * h, .40f * w, .60f * h, .55f * w, .40f * h, .45f * w, .50f * h), Path.Direction.CW)
    }
}
