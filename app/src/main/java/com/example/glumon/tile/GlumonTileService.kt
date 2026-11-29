package com.example.glumon.tile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.text.format.DateFormat
import android.util.Log
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.TypeBuilders
import androidx.wear.protolayout.expression.DynamicBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.example.glumon.data.GlucoseDataRepository
import com.example.glumon.model.GlucoseRangeStatus
import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GlucoseUnit
import com.example.glumon.model.GlucoseWatchState
import com.example.glumon.model.GraphLayoutGeometry
import com.example.glumon.presentation.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.nio.ByteBuffer
import java.time.Instant
import kotlin.math.min

data class TileEntrySpec(
    val reading: GlucoseReading?,
    val validFromMillis: Long? = null,
    val validUntilMillis: Long? = null,
)

/**
 * Pure-Kotlin helper that computes the Tile resource version and multi-entry staleness timeline
 * so the Tile automatically transitions the current reading to `"--"` after 11 minutes while
 * continuing to display the last graph image.
 */
object GlumonTileSpec {
    const val GRAPH_RESOURCE_ID: String = "glucose_graph_image"
    const val NO_GRAPH_RESOURCES_VERSION: String = "no_graph"

    fun resourcesVersionFor(state: GlucoseWatchState): String {
        val bytes = state.graphImageBytes
        if (bytes == null || bytes.isEmpty()) {
            return NO_GRAPH_RESOURCES_VERSION
        }
        return "graph_${state.sentTimestampMillis ?: 0L}_${bytes.contentHashCode()}"
    }

    fun ageReferenceTimestampMillis(state: GlucoseWatchState): Long? =
        state.currentTimestampMillis
            ?: state.readings.firstOrNull()?.timestampMillis
            ?: state.receivedAtMillis

    fun formatAgeMinutes(ageMillis: Long): String {
        val minutes = (ageMillis / 60_000L).coerceAtLeast(0L)
        return if (minutes == 0L) "Just now" else "$minutes min ago"
    }

    fun timelineEntriesFor(state: GlucoseWatchState, nowMillis: Long): List<TileEntrySpec> {
        val currentReading = state.displayedCurrentReading(nowMillis)
        val receivedAt = state.receivedAtMillis
        if (currentReading != null && receivedAt != null) {
            val staleAtMillis = receivedAt + GlucoseWatchState.STALE_AFTER_MILLIS
            return listOf(
                TileEntrySpec(
                    reading = currentReading,
                    validFromMillis = 0L,
                    validUntilMillis = staleAtMillis,
                ),
                TileEntrySpec(
                    reading = null,
                    validFromMillis = staleAtMillis,
                    validUntilMillis = Long.MAX_VALUE,
                ),
            )
        }
        return listOf(TileEntrySpec(reading = null))
    }
}

class GlumonTileService : TileService() {

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest,
    ): ListenableFuture<TileBuilders.Tile> {
        GlucoseDataRepository.initialize(applicationContext)
        val state = GlucoseDataRepository.state.value
        val nowMillis = System.currentTimeMillis()

        val deviceParams = requestParams.deviceConfiguration
        val screenWidthDp = deviceParams.screenWidthDp.toFloat().takeIf { it > 0f } ?: DEFAULT_WATCH_DP
        val screenHeightDp = deviceParams.screenHeightDp.toFloat().takeIf { it > 0f } ?: DEFAULT_WATCH_DP
        val isRound = deviceParams.screenShape == DeviceParametersBuilders.SCREEN_SHAPE_ROUND

        val hasGraphImage = state.graphImageBytes?.isNotEmpty() == true
        val is24Hour = DateFormat.is24HourFormat(applicationContext)
        val ageReferenceTimestampMillis = GlumonTileSpec.ageReferenceTimestampMillis(state)
        val resourcesVersion = GlumonTileSpec.resourcesVersionFor(state)
        val entrySpecs = GlumonTileSpec.timelineEntriesFor(state, nowMillis)

        val timelineBuilder = TimelineBuilders.Timeline.Builder()
        for (spec in entrySpecs) {
            val layout = LayoutElementBuilders.Layout.Builder()
                .setRoot(
                    buildTileRoot(
                        reading = spec.reading,
                        hasGraphImage = hasGraphImage,
                        ageReferenceTimestampMillis = ageReferenceTimestampMillis,
                        nowMillis = nowMillis,
                        is24Hour = is24Hour,
                        screenWidthDp = screenWidthDp,
                        screenHeightDp = screenHeightDp,
                        isRound = isRound,
                    )
                )
                .build()

            val entryBuilder = TimelineBuilders.TimelineEntry.Builder()
                .setLayout(layout)

            if (spec.validFromMillis != null && spec.validUntilMillis != null) {
                entryBuilder.setValidity(
                    TimelineBuilders.TimeInterval.Builder()
                        .setStartMillis(spec.validFromMillis)
                        .setEndMillis(spec.validUntilMillis)
                        .build()
                )
            }

            timelineBuilder.addTimelineEntry(entryBuilder.build())
        }

        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(resourcesVersion)
            .setTileTimeline(timelineBuilder.build())
            .build()

        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> {
        GlucoseDataRepository.initialize(applicationContext)
        val state = GlucoseDataRepository.state.value
        val resourcesVersion = requestParams.version.ifEmpty {
            GlumonTileSpec.resourcesVersionFor(state)
        }

        val resourcesBuilder = ResourceBuilders.Resources.Builder()
            .setVersion(resourcesVersion)

        val graphBytes = state.graphImageBytes
        if (graphBytes != null && graphBytes.isNotEmpty()) {
            val inlineImage = decodeToRgb565InlineResource(graphBytes)
            if (inlineImage != null) {
                resourcesBuilder.addIdToImageMapping(
                    GlumonTileSpec.GRAPH_RESOURCE_ID,
                    ResourceBuilders.ImageResource.Builder()
                        .setInlineResource(inlineImage)
                        .build(),
                )
            }
        }

        return Futures.immediateFuture(resourcesBuilder.build())
    }

    private fun buildTileRoot(
        reading: GlucoseReading?,
        hasGraphImage: Boolean,
        ageReferenceTimestampMillis: Long?,
        nowMillis: Long,
        is24Hour: Boolean,
        screenWidthDp: Float,
        screenHeightDp: Float,
        isRound: Boolean,
    ): LayoutElementBuilders.LayoutElement {
        val diameterDp = min(screenWidthDp, screenHeightDp)
        val topInsetDp = if (isRound) (diameterDp * 0.055f).coerceAtLeast(10f) else 8f
        val headerHeightDp = (diameterDp * 0.18f).coerceIn(34f, 44f)
        val headerToGraphGapDp = 4f
        val graphTopOffsetDp = topInsetDp + headerHeightDp + headerToGraphGapDp

        val graphSize = GraphLayoutGeometry.calculateMaxGraphSizeDp(
            screenWidthDp = screenWidthDp,
            screenHeightDp = screenHeightDp,
            isScreenRound = isRound,
            graphTopOffsetDp = graphTopOffsetDp,
            bezelMarginDp = 4f,
        )

        val launchMainAction = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .addKeyToExtraMapping(
                        MainActivity.EXTRA_SCROLL_TO_TOP,
                        ActionBuilders.AndroidBooleanExtra.Builder()
                            .setValue(true)
                            .build(),
                    )
                    .build()
            )
            .build()

        val rootModifiers = ModifiersBuilders.Modifiers.Builder()
            .setBackground(
                ModifiersBuilders.Background.Builder()
                    .setColor(ColorBuilders.argb(COLOR_BACKGROUND))
                    .build()
            )
            .setClickable(
                ModifiersBuilders.Clickable.Builder()
                    .setId(OPEN_APP_CLICK_ID)
                    .setOnClick(launchMainAction)
                    .build()
            )
            .setSemantics(
                ModifiersBuilders.Semantics.Builder()
                    .setContentDescription(
                        if (reading != null) {
                            "Current glucose ${reading.formattedValue(GlucoseUnit.MG_DL)} ${GlucoseUnit.MG_DL.label}. Tap to open GluMon."
                        } else {
                            "No recent glucose reading. Tap to open GluMon."
                        }
                    )
                    .build()
            )
            .build()

        val headerElement = buildCurrentReadingHeader(
            reading = reading,
            is24Hour = is24Hour,
            headerHeightDp = headerHeightDp,
        )

        val graphElement = if (hasGraphImage) {
            LayoutElementBuilders.Image.Builder()
                .setResourceId(GlumonTileSpec.GRAPH_RESOURCE_ID)
                .setWidth(DimensionBuilders.dp(graphSize.widthDp))
                .setHeight(DimensionBuilders.dp(graphSize.heightDp))
                .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_FIT)
                .setModifiers(
                    ModifiersBuilders.Modifiers.Builder()
                        .setBackground(
                            ModifiersBuilders.Background.Builder()
                                .setCorner(
                                    ModifiersBuilders.Corner.Builder()
                                        .setRadius(DimensionBuilders.dp(6f))
                                        .build()
                                )
                                .build()
                        )
                        .build()
                )
                .build()
        } else {
            buildWaitingGraphPlaceholder(
                widthDp = graphSize.widthDp,
                heightDp = graphSize.heightDp,
            )
        }

        val contentColumnBuilder = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setTop(DimensionBuilders.dp(topInsetDp))
                            .build()
                    )
                    .build()
            )
            .addContent(headerElement)
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setHeight(DimensionBuilders.dp(headerToGraphGapDp))
                    .build()
            )
            .addContent(graphElement)

        if (ageReferenceTimestampMillis != null) {
            contentColumnBuilder
                .addContent(
                    LayoutElementBuilders.Spacer.Builder()
                        .setHeight(DimensionBuilders.dp(10f))
                        .build()
                )
                .addContent(
                    buildReadingAgeText(
                        readingTimestampMillis = ageReferenceTimestampMillis,
                        nowMillis = nowMillis,
                    )
                )
        }

        val contentColumn = contentColumnBuilder.build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_TOP)
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(rootModifiers)
            .addContent(contentColumn)
            .build()
    }

    private fun buildCurrentReadingHeader(
        reading: GlucoseReading?,
        is24Hour: Boolean,
        headerHeightDp: Float,
    ): LayoutElementBuilders.LayoutElement {
        val valueText = reading?.formattedValue(GlucoseUnit.MG_DL) ?: "--"
        val valueColor = when (reading?.rangeStatus) {
            GlucoseRangeStatus.IN_RANGE -> COLOR_IN_RANGE
            GlucoseRangeStatus.HIGH -> COLOR_HIGH
            GlucoseRangeStatus.LOW -> COLOR_LOW
            null -> COLOR_TEXT_SECONDARY
        }
        val valueFontSp = (headerHeightDp * 0.78f).coerceIn(26f, 34f)

        val rowBuilder = LayoutElementBuilders.Row.Builder()
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(valueText)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(DimensionBuilders.sp(valueFontSp))
                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                            .setColor(ColorBuilders.argb(valueColor))
                            .build()
                    )
                    .build()
            )

        if (reading != null) {
            val metaColumn = LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                .addContent(
                            LayoutElementBuilders . Text . Builder ()
                        .setText(GlucoseUnit.MG_DL.label)
                        .setFontStyle(
                            LayoutElementBuilders.FontStyle.Builder()
                                .setSize(DimensionBuilders.sp(10f))
                                .setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                                .setColor(ColorBuilders.argb(COLOR_TEXT_SECONDARY))
                                .build()
                        )
                        .build()
                )
                .addContent(
                    LayoutElementBuilders.Text.Builder()
                        .setText(reading.formattedTime(use24Hour = is24Hour))
                        .setFontStyle(
                            LayoutElementBuilders.FontStyle.Builder()
                                .setSize(DimensionBuilders.sp(11f))
                                .setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                                .setColor(ColorBuilders.argb(COLOR_TEXT_PRIMARY))
                                .build()
                        )
                        .build()
                )
                .build()

            rowBuilder
                .addContent(
                    LayoutElementBuilders.Spacer.Builder()
                        .setWidth(DimensionBuilders.dp(5f))
                        .build()
                )
                .addContent(metaColumn)
        }

        return LayoutElementBuilders.Box.Builder()
            .setHeight(DimensionBuilders.dp(headerHeightDp))
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(rowBuilder.build())
            .build()
    }

    private fun buildReadingAgeText(
        readingTimestampMillis: Long,
        nowMillis: Long,
    ): LayoutElementBuilders.LayoutElement {
        val staticAgeText = GlumonTileSpec.formatAgeMinutes(nowMillis - readingTimestampMillis)
        val readingInstant = DynamicBuilders.DynamicInstant.withSecondsPrecision(
            Instant.ofEpochMilli(readingTimestampMillis)
        )
        val elapsedMinutes = readingInstant
            .durationUntil(DynamicBuilders.DynamicInstant.platformTimeWithSecondsPrecision())
            .toIntMinutes()
        val clampedMinutes = DynamicBuilders.DynamicInt32
            .onCondition(elapsedMinutes.lt(0))
            .use(0)
            .elseUse(elapsedMinutes)
        val minutesAgeText = clampedMinutes
            .format()
            .concat(DynamicBuilders.DynamicString.constant(" min ago"))
        val dynamicAgeText = DynamicBuilders.DynamicString
            .onCondition(clampedMinutes.eq(0))
            .use("Just now")
            .elseUse(minutesAgeText)

        val ageStringProp = TypeBuilders.StringProp.Builder(staticAgeText)
            .setDynamicValue(dynamicAgeText)
            .build()
        val layoutConstraint = TypeBuilders.StringLayoutConstraint.Builder("999 min ago")
            .setAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
            .build()

        return LayoutElementBuilders.Text.Builder()
            .setText(ageStringProp)
            .setLayoutConstraintsForDynamicText(layoutConstraint)
            .setMaxLines(1)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(13f))
                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                    .setLetterSpacing(DimensionBuilders.em(0.06f))
                    .setColor(ColorBuilders.argb(COLOR_TEXT_SECONDARY))
                    .build()
            )
            .build()
    }

    private fun buildWaitingGraphPlaceholder(
        widthDp: Float,
        heightDp: Float,
    ): LayoutElementBuilders.LayoutElement {
        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(widthDp))
            .setHeight(DimensionBuilders.dp(heightDp))
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(COLOR_GRAPH_PLACEHOLDER_BG))
                            .setCorner(
                                ModifiersBuilders.Corner.Builder()
                                    .setRadius(DimensionBuilders.dp(6f))
                                    .build()
                            )
                            .build()
                    )
                    .setBorder(
                        ModifiersBuilders.Border.Builder()
                            .setWidth(DimensionBuilders.dp(1f))
                            .setColor(ColorBuilders.argb(COLOR_GRAPH_PLACEHOLDER_BORDER))
                            .build()
                    )
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText("Waiting for\ncompanion graph…")
                    .setMaxLines(2)
                    .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(DimensionBuilders.sp(11f))
                            .setColor(ColorBuilders.argb(COLOR_TEXT_SECONDARY))
                            .build()
                    )
                    .build()
            )
            .build()
    }

    private fun decodeToRgb565InlineResource(
        encodedBytes: ByteArray,
    ): ResourceBuilders.InlineImageResource? {
        return runCatching {
            val decoded = BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size)
                ?: return null
            val targetWidth = decoded.width.coerceAtMost(GraphLayoutGeometry.GRAPH_WIDTH_PX)
            val targetHeight = decoded.height.coerceAtMost(GraphLayoutGeometry.GRAPH_HEIGHT_PX)

            val rgb565Bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
            val canvas = Canvas(rgb565Bitmap)
            canvas.drawColor(Color.BLACK)
            val srcRect = android.graphics.Rect(0, 0, decoded.width, decoded.height)
            val dstRect = android.graphics.Rect(0, 0, targetWidth, targetHeight)
            canvas.drawBitmap(decoded, srcRect, dstRect, null)
            decoded.recycle()

            val buffer = ByteBuffer.allocate(rgb565Bitmap.byteCount)
            rgb565Bitmap.copyPixelsToBuffer(buffer)
            rgb565Bitmap.recycle()

            ResourceBuilders.InlineImageResource.Builder()
                .setData(buffer.array())
                .setWidthPx(targetWidth)
                .setHeightPx(targetHeight)
                .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
                .build()
        }.onFailure { error ->
            Log.e(TAG, "Failed to encode graph bitmap for Wear OS Tile", error)
        }.getOrNull()
    }

    companion object {
        private const val TAG = "GlumonTileService"
        private const val OPEN_APP_CLICK_ID = "open_glumon_app"
        private const val DEFAULT_WATCH_DP = 227f

        private const val COLOR_BACKGROUND = 0xFF000000.toInt()
        private const val COLOR_IN_RANGE = 0xFF34D399.toInt()
        private const val COLOR_HIGH = 0xFFFBBF24.toInt()
        private const val COLOR_LOW = 0xFFF87171.toInt()
        private const val COLOR_TEXT_PRIMARY = 0xFFF8FAFC.toInt()
        private const val COLOR_TEXT_SECONDARY = 0xFF94A3B8.toInt()
        private const val COLOR_GRAPH_PLACEHOLDER_BG = 0xFF111824.toInt()
        private const val COLOR_GRAPH_PLACEHOLDER_BORDER = 0xFF334155.toInt()
    }
}
