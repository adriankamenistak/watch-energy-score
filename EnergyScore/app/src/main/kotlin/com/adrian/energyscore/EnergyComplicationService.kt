package com.adrian.energyscore

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** "Energy score" complication any watch face can pick: a 0–100 ring or short text. */
class EnergyComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType) = build(type, 72)

    override suspend fun onComplicationRequest(request: ComplicationRequest) =
        build(request.complicationType, Energy.load(this).score.toInt())

    private fun build(type: ComplicationType, score: Int): ComplicationData? {
        val text = PlainComplicationText.Builder("$score").build()
        val desc = PlainComplicationText.Builder("Energy $score of 100").build()
        return when (type) {
            ComplicationType.RANGED_VALUE ->
                RangedValueComplicationData.Builder(score.toFloat(), 0f, 100f, desc)
                    .setText(text)
                    .setTitle(PlainComplicationText.Builder("NRG").build())
                    .build()
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(text, desc)
                    .setTitle(PlainComplicationText.Builder("NRG").build())
                    .build()
            else -> null
        }
    }
}
