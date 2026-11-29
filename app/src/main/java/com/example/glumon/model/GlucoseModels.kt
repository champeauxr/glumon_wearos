package com.example.glumon.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min
import kotlin.math.sqrt

enum class GlucoseUnit(val label: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L"),
}

enum class GlucoseRangeStatus(val label: String) {
    LOW("Low"),
    IN_RANGE("In Range"),
    HIGH("High"),
}

data class GlucoseReading(
    val valueMgDl: Int,
    val timestampMillis: Long,
) {
    val rangeStatus: GlucoseRangeStatus
        get() = when {
            valueMgDl < TARGET_LOW_MG_DL -> GlucoseRangeStatus.LOW
            valueMgDl > TARGET_HIGH_MG_DL -> GlucoseRangeStatus.HIGH
            else -> GlucoseRangeStatus.IN_RANGE
        }

    fun formattedValue(unit: GlucoseUnit): String = when (unit) {
        GlucoseUnit.MG_DL -> valueMgDl.toString()
        GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", valueMgDl / MG_DL_PER_MMOL_L)
    }

    fun formattedTime(
        zoneId: ZoneId = ZoneId.systemDefault(),
        use24Hour: Boolean = true,
    ): String {
        val localTime = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalTime()
        val formatter = if (use24Hour) TIME_FORMATTER_24H else TIME_FORMATTER_12H
        return localTime.format(formatter)
    }

    companion object {
        const val TARGET_LOW_MG_DL: Int = 70
        const val TARGET_HIGH_MG_DL: Int = 180
        const val MG_DL_PER_MMOL_L: Double = 18.0182
        private val TIME_FORMATTER_24H: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        private val TIME_FORMATTER_12H: DateTimeFormatter =
            DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    }
}

/**
 * Snapshot of data synced from the phone companion app.
 *
 * The companion app sends updates every 5 minutes. If no update has been received for
 * [STALE_AFTER_MILLIS] (11 minutes), [displayedCurrentReading] returns `null` so the UI shows
 * `"--"` for the current value while continuing to display [graphImageBytes] and [readings].
 */
data class GlucoseWatchState(
    val currentValueMgDl: Int? = null,
    val currentTimestampMillis: Long? = null,
    val readings: List<GlucoseReading> = emptyList(),
    val graphImageBytes: ByteArray? = null,
    val receivedAtMillis: Long? = null,
    val sentTimestampMillis: Long? = null,
) {
    fun isCurrentValueStale(nowMillis: Long): Boolean {
        val receivedAt = receivedAtMillis ?: return true
        if (currentValueMgDl == null) return true
        return (nowMillis - receivedAt) >= STALE_AFTER_MILLIS
    }

    fun displayedCurrentReading(nowMillis: Long): GlucoseReading? {
        val value = currentValueMgDl ?: return null
        if (isCurrentValueStale(nowMillis)) return null
        val timestamp = currentTimestampMillis
            ?: readings.firstOrNull()?.timestampMillis
            ?: sentTimestampMillis
            ?: receivedAtMillis
            ?: nowMillis
        return GlucoseReading(
            valueMgDl = value,
            timestampMillis = timestamp,
        )
    }

    fun millisUntilStale(nowMillis: Long): Long? {
        val receivedAt = receivedAtMillis ?: return null
        if (currentValueMgDl == null) return null
        val remaining = (receivedAt + STALE_AFTER_MILLIS) - nowMillis
        return if (remaining > 0L) remaining else 0L
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GlucoseWatchState) return false
        return currentValueMgDl == other.currentValueMgDl &&
            currentTimestampMillis == other.currentTimestampMillis &&
            readings == other.readings &&
            graphImageBytes.contentEquals(other.graphImageBytes) &&
            receivedAtMillis == other.receivedAtMillis &&
            sentTimestampMillis == other.sentTimestampMillis
    }

    override fun hashCode(): Int {
        var result = currentValueMgDl ?: 0
        result = 31 * result + (currentTimestampMillis?.hashCode() ?: 0)
        result = 31 * result + readings.hashCode()
        result = 31 * result + (graphImageBytes?.contentHashCode() ?: 0)
        result = 31 * result + (receivedAtMillis?.hashCode() ?: 0)
        result = 31 * result + (sentTimestampMillis?.hashCode() ?: 0)
        return result
    }

    companion object {
        const val STALE_AFTER_MINUTES: Long = 11L
        const val STALE_AFTER_MILLIS: Long = STALE_AFTER_MINUTES * 60_000L
        const val TWELVE_HOURS_MILLIS: Long = 12L * 60L * 60_000L
    }
}

data class GraphImageSizeDp(
    val widthDp: Float,
    val heightDp: Float,
)

object GraphLayoutGeometry {
    const val GRAPH_WIDTH_PX: Int = 320
    const val GRAPH_HEIGHT_PX: Int = 200
    const val GRAPH_ASPECT_RATIO: Float = GRAPH_WIDTH_PX.toFloat() / GRAPH_HEIGHT_PX.toFloat()

    /**
     * Computes the largest width/height (preserving the exact 320:200 aspect ratio) that keeps
     * all four corners of the graph image completely visible inside the screen bounds.
     */
    fun calculateMaxGraphSizeDp(
        screenWidthDp: Float,
        screenHeightDp: Float,
        isScreenRound: Boolean,
        graphTopOffsetDp: Float,
        bezelMarginDp: Float = 4f,
    ): GraphImageSizeDp {
        if (!isScreenRound) {
            val maxW = (screenWidthDp - bezelMarginDp * 2f).coerceAtLeast(0f)
            val maxH = (screenHeightDp - graphTopOffsetDp - bezelMarginDp).coerceAtLeast(0f)
            val width = min(maxW, maxH * GRAPH_ASPECT_RATIO)
            return GraphImageSizeDp(widthDp = width, heightDp = width / GRAPH_ASPECT_RATIO)
        }

        val diameter = min(screenWidthDp, screenHeightDp)
        val radius = diameter / 2f
        val effectiveRadius = (radius - bezelMarginDp).coerceAtLeast(0f)
        val y1 = graphTopOffsetDp - radius
        if (y1 >= effectiveRadius || y1 <= -effectiveRadius) {
            return GraphImageSizeDp(0f, 0f)
        }

        val rSq = effectiveRadius * effectiveRadius
        val maxWidthAtTop = 2f * sqrt((rSq - y1 * y1).coerceAtLeast(0f))

        // Solve (W/2)^2 + (y1 + W / aspect)^2 <= R_eff^2 for W > 0.
        val invAspect = 1f / GRAPH_ASPECT_RATIO
        val a = 0.25f + invAspect * invAspect
        val b = 2f * invAspect * y1
        val c = y1 * y1 - rSq
        val discriminant = (b * b - 4f * a * c).coerceAtLeast(0f)
        val maxWidthAtBottom = ((-b + sqrt(discriminant)) / (2f * a)).coerceAtLeast(0f)

        val width = min(maxWidthAtTop, maxWidthAtBottom).coerceAtLeast(0f)
        return GraphImageSizeDp(widthDp = width, heightDp = width * invAspect)
    }
}

object SampleGlucoseData {
    // 12 hours of sample readings (30-minute intervals), ordered newest first.
    private val sampleValuesMgDl: List<Int> = listOf(
        118, 124, 136, 152, 174, 192, 186, 165,
        142, 128, 114, 102, 94, 86, 74, 66,
        78, 96, 112, 126, 148, 168, 154, 132,
        116,
    )

    fun createReadings(
        nowMillis: Long = System.currentTimeMillis(),
        intervalMinutes: Long = 30L,
    ): List<GlucoseReading> {
        val intervalMillis = intervalMinutes * 60_000L
        return sampleValuesMgDl.mapIndexed { index, value ->
            GlucoseReading(
                valueMgDl = value,
                timestampMillis = nowMillis - index * intervalMillis,
            )
        }
    }

    /** Deterministic preview readings anchored at 15:30 local time. */
    fun createPreviewReadings(zoneId: ZoneId = ZoneId.systemDefault()): List<GlucoseReading> {
        val anchor = LocalDate.of(2026, 11, 27)
            .atTime(LocalTime.of(15, 30))
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        return createReadings(nowMillis = anchor)
    }
}
