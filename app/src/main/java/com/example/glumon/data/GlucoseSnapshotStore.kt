package com.example.glumon.data

import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GlucoseWatchState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Wear OS Data Layer contract shared between the phone companion app (`com.example.glumon`)
 * and this Wear OS watch app.
 *
 * The companion app sends updates every 5 minutes using `PutDataMapRequest.create(DATA_PATH)`:
 * - [KEY_CURRENT_VALUE_MG_DL]: `Int` — current glucose reading in mg/dL (optional if [KEY_READINGS]
 *   is non-empty, in which case the newest reading is used).
 * - [KEY_CURRENT_TIMESTAMP_MILLIS]: `Long` — epoch milliseconds of the current glucose reading.
 * - [KEY_SENT_TIMESTAMP_MILLIS]: `Long` — epoch milliseconds when the companion sent this update
 *   (also ensures `DataClient` delivers every 5-minute update even when values are unchanged).
 * - [KEY_GRAPH_IMAGE]: `Asset` — encoded 320x200 px graph image bytes (PNG/JPEG/WebP).
 * - [KEY_READINGS]: `ArrayList<DataMap>` — past 12 hours of readings, where each element contains:
 *   - [KEY_READING_VALUE_MG_DL]: `Int`
 *   - [KEY_READING_TIMESTAMP_MILLIS]: `Long`
 *   (Alternatively, parallel [KEY_READINGS_VALUES_MG_DL] `ArrayList<Int>` and
 *   [KEY_READINGS_TIMESTAMPS_MILLIS] `LongArray` are also supported.)
 */
object GlucoseDataContract {
    const val DATA_PATH: String = "/glumon/glucose_update"

    const val KEY_CURRENT_VALUE_MG_DL: String = "current_value_mg_dl"
    const val KEY_CURRENT_TIMESTAMP_MILLIS: String = "current_timestamp_millis"
    const val KEY_SENT_TIMESTAMP_MILLIS: String = "sent_timestamp_millis"
    const val KEY_GRAPH_IMAGE: String = "graph_image"

    // Preferred list representation: ArrayList<DataMap>
    const val KEY_READINGS: String = "readings"
    const val KEY_READING_VALUE_MG_DL: String = "value_mg_dl"
    const val KEY_READING_TIMESTAMP_MILLIS: String = "timestamp_millis"

    // Alternative compact parallel-array representation
    const val KEY_READINGS_VALUES_MG_DL: String = "readings_values_mg_dl"
    const val KEY_READINGS_TIMESTAMPS_MILLIS: String = "readings_timestamps_millis"
}

/**
 * Pure Kotlin binary serializer + disk store so the last received companion snapshot
 * (current value, 320x200 graph image, past 12 hours of readings, and receipt timestamp)
 * persists across watch app restarts and works cleanly in JVM unit tests.
 */
class GlucoseSnapshotStore(private val directory: File) {
    private val metadataFile = File(directory, METADATA_FILE_NAME)
    private val imageFile = File(directory, GRAPH_IMAGE_FILE_NAME)

    @Synchronized
    fun save(state: GlucoseWatchState) {
        if (!directory.exists()) {
            directory.mkdirs()
        }

        val tmpMeta = File(directory, "$METADATA_FILE_NAME.tmp")
        tmpMeta.writeBytes(encodeMetadata(state))
        if (metadataFile.exists()) {
            metadataFile.delete()
        }
        tmpMeta.renameTo(metadataFile)

        val imageBytes = state.graphImageBytes
        if (imageBytes != null && imageBytes.isNotEmpty()) {
            val tmpImg = File(directory, "$GRAPH_IMAGE_FILE_NAME.tmp")
            tmpImg.writeBytes(imageBytes)
            if (imageFile.exists()) {
                imageFile.delete()
            }
            tmpImg.renameTo(imageFile)
        }
    }

    @Synchronized
    fun load(): GlucoseWatchState {
        if (!metadataFile.exists()) {
            return GlucoseWatchState()
        }
        return runCatching {
            val metaBytes = metadataFile.readBytes()
            val imageBytes = if (imageFile.exists()) imageFile.readBytes() else null
            decodeMetadata(metaBytes, imageBytes)
        }.getOrElse { GlucoseWatchState() }
    }

    companion object {
        private const val FORMAT_VERSION: Int = 3
        private const val METADATA_FILE_NAME: String = "glucose_snapshot.bin"
        private const val GRAPH_IMAGE_FILE_NAME: String = "glucose_graph.img"

        fun encodeMetadata(state: GlucoseWatchState): ByteArray {
            val baos = ByteArrayOutputStream()
            DataOutputStream(baos).use { out ->
                out.writeInt(FORMAT_VERSION)
                out.writeBoolean(state.currentValueMgDl != null)
                if (state.currentValueMgDl != null) {
                    out.writeInt(state.currentValueMgDl)
                }
                out.writeBoolean(state.currentTimestampMillis != null)
                if (state.currentTimestampMillis != null) {
                    out.writeLong(state.currentTimestampMillis)
                }
                out.writeBoolean(state.receivedAtMillis != null)
                if (state.receivedAtMillis != null) {
                    out.writeLong(state.receivedAtMillis)
                }
                out.writeBoolean(state.sentTimestampMillis != null)
                if (state.sentTimestampMillis != null) {
                    out.writeLong(state.sentTimestampMillis)
                }
                out.writeInt(state.readings.size)
                for (reading in state.readings) {
                    out.writeInt(reading.valueMgDl)
                    out.writeLong(reading.timestampMillis)
                }
            }
            return baos.toByteArray()
        }

        fun decodeMetadata(bytes: ByteArray, imageBytes: ByteArray?): GlucoseWatchState {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val version = input.readInt()
                if (version != FORMAT_VERSION) {
                    return GlucoseWatchState()
                }
                val currentValue = if (input.readBoolean()) input.readInt() else null
                val currentTimestamp = if (input.readBoolean()) input.readLong() else null
                val receivedAt = if (input.readBoolean()) input.readLong() else null
                val sentAt = if (input.readBoolean()) input.readLong() else null
                val count = input.readInt().coerceIn(0, 2000)
                val readings = ArrayList<GlucoseReading>(count)
                repeat(count) {
                    val value = input.readInt()
                    val ts = input.readLong()
                    readings.add(
                        GlucoseReading(
                            valueMgDl = value,
                            timestampMillis = ts,
                        )
                    )
                }
                return GlucoseWatchState(
                    currentValueMgDl = currentValue,
                    currentTimestampMillis = currentTimestamp,
                    readings = readings,
                    graphImageBytes = imageBytes,
                    receivedAtMillis = receivedAt,
                    sentTimestampMillis = sentAt,
                )
            }
        }
    }
}
