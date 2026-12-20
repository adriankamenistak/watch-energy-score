package com.adrian.energyscore

import android.graphics.Bitmap
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.expression.AnimationParameterBuilders.AnimationParameters
import androidx.wear.protolayout.expression.AnimationParameterBuilders.AnimationSpec
import androidx.wear.protolayout.expression.AnimationParameterBuilders.Easing
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicFloat
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream

/** Full-page tile: the score in the same red blob as the app. Tap opens the app. */
open class EnergyTileService : TileService() {

    override fun onTileRequest(req: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val score = Energy.load(this).score.toInt()
        return Futures.immediateFuture(
            TileBuilders.Tile.Builder()
                .setResourcesVersion(VERSION + score) // a new score needs new pictures
                .setFreshnessIntervalMillis(15 * 60_000L) // fallback; Energy.save pushes updates when the score changes
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(score)))
                .build()
        )
    }

    override fun onTileResourcesRequest(req: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        // Draw the score the tile asked for; the stored one may have changed since.
        val score = req.version.substringAfter(VERSION).toIntOrNull() ?: Energy.load(this).score.toInt()
        val resources = ResourceBuilders.Resources.Builder().setVersion(req.version)
        pictures(score).forEach { (id, picture) -> resources.addIdToImageMapping(id, inline(picture)) }
        return Futures.immediateFuture(resources.build())
    }

    private fun inline(picture: Bitmap): ResourceBuilders.ImageResource {
        val png = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return ResourceBuilders.ImageResource.Builder()
            .setInlineResource(
                ResourceBuilders.InlineImageResource.Builder()
                    .setData(png)
                    .setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED) // = encoded, here PNG
                    .setWidthPx(picture.width).setHeightPx(picture.height) // the watch scales to this; unset = 0 = blank tile
                    .build()
            )
            .build()
    }

    protected open fun pictures(score: Int): Map<String, Bitmap> {
        val px = resources.displayMetrics.widthPixels
        return mapOf(LIQUID to Blob.liquid((px * .82f).toInt(), score), FRONT to Blob.screenFront(px, score))
    }

    protected open fun layout(score: Int): LayoutElementBuilders.LayoutElement {
        val width = resources.displayMetrics.run { widthPixels / density }
        // Same place as in the app: 7% from the top, 82% wide.
        val blob = LayoutElementBuilders.Box.Builder()
            .setWidth(dp(width)).setHeight(dp(width))
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_TOP)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(ModifiersBuilders.Padding.Builder().setTop(dp(width * .07f)).build()).build()
            )
            .addContent(liquid(width * .82f, score))
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(modifiers(score).build())
            .addContent(blob)
            .addContent(image(FRONT, width, width))
            .build()
    }

    /**
     * A square of liquid that rises to the score once when the tile loads; the FRONT picture hides all but the blob.
     * Only plain pictures and slides: Samsung's tile host can't show animated vectors. Without slides it stands still.
     */
    protected fun liquid(size: Float, score: Int): LayoutElementBuilders.LayoutElement {
        fun slide(from: Float, millis: Long) = DimensionBuilders.DpProp.Builder(0f)
            .setDynamicValue(
                DynamicFloat.animate(
                    from, 0f,
                    AnimationSpec.Builder()
                        .setAnimationParameters(
                            AnimationParameters.Builder().setDurationMillis(millis).setDelayMillis(200)
                                .setEasing(Easing.cubicBezier(.16f, 1f, .3f, 1f)) // the site's --ease
                                .build()
                        )
                        .build()
                )
            )
            .build()
        val wave = LayoutElementBuilders.Image.Builder()
            .setResourceId(LIQUID).setWidth(dp(size * 2)).setHeight(dp(size))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setTransformation(
                        ModifiersBuilders.Transformation.Builder()
                            .setTranslationY(slide(size * (score / 100f + .06f), 2_000))
                            .setTranslationX(slide(-size, 3_500))
                            .build()
                    )
                    .build()
            )
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(dp(size)).setHeight(dp(size))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(Blob.EMPTY)).build()).build()
            )
            .addContent(wave)
            .build()
    }

    protected fun image(id: String, width: Float, height: Float) =
        LayoutElementBuilders.Image.Builder().setResourceId(id).setWidth(dp(width)).setHeight(dp(height)).build()

    /** Tap opens the app; the number is inside a picture, so screen readers get it from here. */
    protected fun modifiers(score: Int) =
        ModifiersBuilders.Modifiers.Builder()
            .setClickable(openApp())
            .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription("Energy $score of 100").build())

    protected fun openApp() =
        ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(MainActivity::class.java.name)
                            .build()
                    )
                    .build()
            )
            .build()

    protected fun label(s: String, size: Float, color: Int, bold: Boolean) =
        LayoutElementBuilders.Text.Builder()
            .setText(s)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build()
            )
            .build()

    protected companion object {
        const val VERSION = "liquid-" // change when the pictures change, the watch keeps old ones per version
        const val LIQUID = "liquid"
        const val FRONT = "front"
        const val SAND = 0xFFC5C9C6.toInt()
    }
}

/** Samsung 2x1 card (LAYOUT_TYPE in the manifest): shares one page with other small tiles. */
class EnergySmallTileService : EnergyTileService() {
    override fun pictures(score: Int): Map<String, Bitmap> {
        val px = (GAUGE_DP * resources.displayMetrics.density).toInt()
        return mapOf(LIQUID to Blob.liquid(px, score), FRONT to Blob.gaugeFront(px, score))
    }

    override fun layout(score: Int): LayoutElementBuilders.LayoutElement {
        val gauge = LayoutElementBuilders.Box.Builder()
            .addContent(liquid(GAUGE_DP, score))
            .addContent(image(FRONT, GAUGE_DP, GAUGE_DP))
            .build()
        val row = LayoutElementBuilders.Row.Builder()
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(gauge)
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(14f)).build())
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                    .addContent(label("Energy", 18f, Blob.CREAM, bold = true))
                    .addContent(label("of 100", 13f, SAND, bold = false))
                    .build()
            )
            .build()
        val card = ModifiersBuilders.Background.Builder()
            .setColor(argb(Blob.SURFACE))
            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(45f)).build())
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(modifiers(score).setBackground(card).build())
            .addContent(row)
            .build()
    }

    private companion object {
        const val GAUGE_DP = 70f
    }
}
