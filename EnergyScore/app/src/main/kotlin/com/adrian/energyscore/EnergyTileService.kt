package com.adrian.energyscore

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures

/** Full-page tile: the energy score as a big number inside a 0–100 ring. Tap opens the app. */
open class EnergyTileService : TileService() {

    override fun onTileRequest(req: RequestBuilders.TileRequest) = Futures.immediateFuture(
        TileBuilders.Tile.Builder()
            .setResourcesVersion("1")
            .setFreshnessIntervalMillis(15 * 60_000L) // fallback; Energy.save pushes updates when the score changes
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(Energy.load(this).score.toInt())))
            .build()
    )

    override fun onTileResourcesRequest(req: RequestBuilders.ResourcesRequest) =
        Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion("1").build())

    protected open fun layout(score: Int): LayoutElementBuilders.LayoutElement {
        val text = LayoutElementBuilders.Column.Builder()
            .addContent(label("$score", 56f, color(score), bold = true))
            .addContent(label("Energy", 16f, GREY, bold = false))
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(openApp()).build())
            .addContent(ring(score, 8f))
            .addContent(text)
            .build()
    }

    protected fun color(score: Int) = when {
        score >= 60 -> 0xFF4CAF50.toInt()
        score >= 30 -> 0xFFFFC107.toInt()
        else -> 0xFFF44336.toInt()
    }

    protected fun ring(score: Int, thickness: Float) =
        LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(
                LayoutElementBuilders.ArcLine.Builder()
                    .setLength(degrees(360f * score.coerceIn(0, 100) / 100))
                    .setThickness(dp(thickness))
                    .setColor(argb(color(score)))
                    .build()
            )
            .build()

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
        val GREY = 0xFFBBBBBB.toInt()
    }
}

/** Samsung 2x1 card (LAYOUT_TYPE in the manifest): shares one page with other small tiles. */
class EnergySmallTileService : EnergyTileService() {
    override fun layout(score: Int): LayoutElementBuilders.LayoutElement {
        val gauge = LayoutElementBuilders.Box.Builder()
            .setWidth(dp(66f)).setHeight(dp(66f))
            .addContent(ring(score, 6f))
            .addContent(label("$score", 22f, 0xFFFFFFFF.toInt(), bold = true))
            .build()
        val row = LayoutElementBuilders.Row.Builder()
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(gauge)
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(14f)).build())
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                    .addContent(label("Energy", 18f, 0xFFFFFFFF.toInt(), bold = true))
                    .addContent(label("of 100", 13f, GREY, bold = false))
                    .build()
            )
            .build()
        val card = ModifiersBuilders.Background.Builder()
            .setColor(argb(0xFF2A2D3A.toInt()))
            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(45f)).build())
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(openApp()).setBackground(card).build())
            .addContent(row)
            .build()
    }
}
