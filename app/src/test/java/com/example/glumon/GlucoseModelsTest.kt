package com.example.glumon

import com.example.glumon.data.GlucoseSnapshotStore
import com.example.glumon.model.GlucoseRangeStatus
import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GlucoseUnit
import com.example.glumon.model.GlucoseWatchState
import com.example.glumon.model.GraphLayoutGeometry
import com.example.glumon.model.SampleGlucoseData
import com.example.glumon.tile.GlumonTileSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.hypot

class GlucoseModelsTest {
    @Test
    fun rangeStatusClassifiesLowInRangeAndHigh() {
        val base = GlucoseReading(
            valueMgDl = 100,
            timestampMillis = 0L,
        )

        assertEquals(GlucoseRangeStatus.LOW, base.copy(valueMgDl = 69).rangeStatus)
        assertEquals(GlucoseRangeStatus.IN_RANGE, base.copy(valueMgDl = 70).rangeStatus)
        assertEquals(GlucoseRangeStatus.IN_RANGE, base.copy(valueMgDl = 180).rangeStatus)
        assertEquals(GlucoseRangeStatus.HIGH, base.copy(valueMgDl = 181).rangeStatus)
    }

    @Test
    fun formatsValuesAndHourMinuteTimestamps() {
        val timestampMillis = LocalDate.of(2026, 11, 27)
            .atTime(LocalTime.of(15, 5))
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

        val reading = GlucoseReading(
            valueMgDl = 180,
            timestampMillis = timestampMillis,
        )

        assertEquals("180", reading.formattedValue(GlucoseUnit.MG_DL))
        assertEquals("10.0", reading.formattedValue(GlucoseUnit.MMOL_L))
        assertEquals("15:05", reading.formattedTime(zoneId = ZoneOffset.UTC, use24Hour = true))
        assertEquals("3:05 PM", reading.formattedTime(zoneId = ZoneOffset.UTC, use24Hour = false))
    }

    @Test
    fun currentValueBecomesStaleAfter11MinutesWhileKeepingReadingsAndImage() {
        val receivedAt = 1_700_000_000_000L
        val currentReadingTimestamp = receivedAt - 15_000L
        val readings = SampleGlucoseData.createReadings(nowMillis = receivedAt)
        val fakeImage = byteArrayOf(1, 2, 3, 4)
        val state = GlucoseWatchState(
            currentValueMgDl = 122,
            currentTimestampMillis = currentReadingTimestamp,
            readings = readings,
            graphImageBytes = fakeImage,
            receivedAtMillis = receivedAt,
            sentTimestampMillis = receivedAt,
        )

        // Fresh right after receipt, at 5 minutes, and just before 11 minutes
        assertFalse(state.isCurrentValueStale(receivedAt))
        assertFalse(state.isCurrentValueStale(receivedAt + 5 * 60_000L))
        assertFalse(state.isCurrentValueStale(receivedAt + 11 * 60_000L - 1L))
        val displayed = state.displayedCurrentReading(receivedAt + 10 * 60_000L)
        assertEquals(122, displayed?.valueMgDl)
        assertEquals(currentReadingTimestamp, displayed?.timestampMillis)
        assertEquals(60_000L, state.millisUntilStale(receivedAt + 10 * 60_000L))

        // Stale at and after 11 minutes: current value hides ("--"), image & past readings stay
        val atElevenMin = receivedAt + 11 * 60_000L
        assertTrue(state.isCurrentValueStale(atElevenMin))
        assertNull(state.displayedCurrentReading(atElevenMin))
        assertEquals(0L, state.millisUntilStale(atElevenMin))
        assertEquals(readings, state.readings)
        assertNotNull(state.graphImageBytes)
        assertArrayEquals(fakeImage, state.graphImageBytes)
    }

    @Test
    fun emptyWatchStateIsStaleBeforeFirstUpdate() {
        val empty = GlucoseWatchState()
        assertTrue(empty.isCurrentValueStale(1_700_000_000_000L))
        assertNull(empty.displayedCurrentReading(1_700_000_000_000L))
        assertNull(empty.millisUntilStale(1_700_000_000_000L))
    }

    @Test
    fun snapshotStorePersistsAndRestoresStateAndGraphBytes() {
        val tempDir = Files.createTempDirectory("glumon_store_test").toFile()
        try {
            val store = GlucoseSnapshotStore(tempDir)
            val receivedAt = 1_700_000_500_000L
            val original = GlucoseWatchState(
                currentValueMgDl = 145,
                currentTimestampMillis = receivedAt - 12_000L,
                readings = SampleGlucoseData.createReadings(nowMillis = receivedAt),
                graphImageBytes = byteArrayOf(10, 20, 30, 40, 50),
                receivedAtMillis = receivedAt,
                sentTimestampMillis = receivedAt - 500L,
            )

            store.save(original)
            val restored = store.load()

            assertEquals(original, restored)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sampleDataCoversLast12HoursNewestFirst() {
        val anchor = 1_700_000_000_000L
        val readings = SampleGlucoseData.createReadings(nowMillis = anchor)

        assertEquals(25, readings.size)
        assertEquals(anchor, readings.first().timestampMillis)
        assertEquals(anchor - 12L * 60L * 60_000L, readings.last().timestampMillis)
        for (i in 0 until readings.lastIndex) {
            assertTrue(readings[i].timestampMillis > readings[i + 1].timestampMillis)
        }
    }

    @Test
    fun roundScreenGraphFitsAllFourCornersWith320By200AspectRatio() {
        val diameters = listOf(192f, 227f, 240f)
        for (diameter in diameters) {
            val topInset = (diameter * 0.045f).coerceAtLeast(8f)
            val headerHeight = (diameter * 0.18f).coerceIn(34f, 44f)
            val graphTop = topInset + headerHeight + 4f
            val bezelMargin = 4f

            val size = GraphLayoutGeometry.calculateMaxGraphSizeDp(
                screenWidthDp = diameter,
                screenHeightDp = diameter,
                isScreenRound = true,
                graphTopOffsetDp = graphTop,
                bezelMarginDp = bezelMargin,
            )

            assertTrue("Expected positive width for $diameter dp", size.widthDp > 0f)
            assertEquals(
                GraphLayoutGeometry.GRAPH_ASPECT_RATIO,
                size.widthDp / size.heightDp,
                0.001f,
            )

            val radius = diameter / 2f
            val halfWidth = size.widthDp / 2f
            val topY = graphTop - radius
            val bottomY = topY + size.heightDp
            val topCornerRadius = hypot(halfWidth, topY)
            val bottomCornerRadius = hypot(halfWidth, bottomY)

            assertTrue(
                "Top corners must stay inside round bezel ($topCornerRadius <= ${radius - bezelMargin + 0.01f})",
                topCornerRadius <= radius - bezelMargin + 0.01f,
            )
            assertTrue(
                "Bottom corners must stay inside round bezel ($bottomCornerRadius <= ${radius - bezelMargin + 0.01f})",
                bottomCornerRadius <= radius - bezelMargin + 0.01f,
            )
        }
    }

    @Test
    fun rectangularScreenGraphPreserves320By200AspectRatioWithinBounds() {
        val size = GraphLayoutGeometry.calculateMaxGraphSizeDp(
            screenWidthDp = 220f,
            screenHeightDp = 220f,
            isScreenRound = false,
            graphTopOffsetDp = 50f,
            bezelMarginDp = 4f,
        )

        assertEquals(212f, size.widthDp, 0.01f)
        assertEquals(132.5f, size.heightDp, 0.01f)
        assertTrue(50f + size.heightDp <= 220f - 4f)
    }

    @Test
    fun tileSpecProducesFreshAndStaleTimelineEntries() {
        val receivedAt = 1_700_000_000_000L
        val state = GlucoseWatchState(
            currentValueMgDl = 128,
            readings = SampleGlucoseData.createReadings(nowMillis = receivedAt),
            graphImageBytes = byteArrayOf(1, 2, 3),
            receivedAtMillis = receivedAt,
            sentTimestampMillis = receivedAt,
        )

        val freshEntries = GlumonTileSpec.timelineEntriesFor(state, nowMillis = receivedAt + 60_000L)
        assertEquals(2, freshEntries.size)
        assertEquals(128, freshEntries[0].reading?.valueMgDl)
        assertEquals(0L, freshEntries[0].validFromMillis)
        assertEquals(receivedAt + GlucoseWatchState.STALE_AFTER_MILLIS, freshEntries[0].validUntilMillis)
        assertNull(freshEntries[1].reading)
        assertEquals(receivedAt + GlucoseWatchState.STALE_AFTER_MILLIS, freshEntries[1].validFromMillis)
        assertEquals(Long.MAX_VALUE, freshEntries[1].validUntilMillis)

        val staleEntries = GlumonTileSpec.timelineEntriesFor(
            state,
            nowMillis = receivedAt + GlucoseWatchState.STALE_AFTER_MILLIS,
        )
        assertEquals(1, staleEntries.size)
        assertNull(staleEntries[0].reading)
    }

    @Test
    fun tileSpecResourcesVersionTracksGraphImageChanges() {
        val empty = GlucoseWatchState()
        assertEquals(GlumonTileSpec.NO_GRAPH_RESOURCES_VERSION, GlumonTileSpec.resourcesVersionFor(empty))

        val first = GlucoseWatchState(
            graphImageBytes = byteArrayOf(1, 2, 3),
            sentTimestampMillis = 1000L,
        )
        val second = GlucoseWatchState(
            graphImageBytes = byteArrayOf(1, 2, 4),
            sentTimestampMillis = 2000L,
        )
        assertNotEquals(GlumonTileSpec.NO_GRAPH_RESOURCES_VERSION, GlumonTileSpec.resourcesVersionFor(first))
        assertNotEquals(
            GlumonTileSpec.resourcesVersionFor(first),
            GlumonTileSpec.resourcesVersionFor(second),
        )
    }

    @Test
    fun tileSpecFormatsAgeMinutesAndResolvesReferenceTimestamp() {
        assertEquals("Just now", GlumonTileSpec.formatAgeMinutes(-5_000L))
        assertEquals("Just now", GlumonTileSpec.formatAgeMinutes(59_999L))
        assertEquals("1 min ago", GlumonTileSpec.formatAgeMinutes(60_000L))
        assertEquals("3 min ago", GlumonTileSpec.formatAgeMinutes(3 * 60_000L + 45_000L))

        assertNull(GlumonTileSpec.ageReferenceTimestampMillis(GlucoseWatchState()))

        val readingTs = 1_700_000_000_000L
        val stateWithCurrentTs = GlucoseWatchState(
            currentValueMgDl = 120,
            currentTimestampMillis = readingTs,
            receivedAtMillis = readingTs + 5_000L,
        )
        assertEquals(readingTs, GlumonTileSpec.ageReferenceTimestampMillis(stateWithCurrentTs))

        val stateFallbackToReceived = GlucoseWatchState(
            currentValueMgDl = 120,
            receivedAtMillis = readingTs + 5_000L,
        )
        assertEquals(
            readingTs + 5_000L,
            GlumonTileSpec.ageReferenceTimestampMillis(stateFallbackToReceived),
        )
    }
}
