package com.example.glumon.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.wear.tiles.TileService
import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GlucoseWatchState
import com.example.glumon.tile.GlumonTileService
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Coordinates receiving glucose updates from the companion phone app via Wear OS Data Layer,
 * caching the latest snapshot to local storage, and exposing it as a [StateFlow] to the UI.
 */
object GlucoseDataRepository {
    private const val TAG = "GlucoseDataRepository"
    private const val ASSET_TIMEOUT_SECONDS = 15L

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow(GlucoseWatchState())
    val state: StateFlow<GlucoseWatchState> = _state.asStateFlow()

    @Volatile
    private var store: GlucoseSnapshotStore? = null

    @Volatile
    private var initialized: Boolean = false

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            val localStore = GlucoseSnapshotStore(appContext.filesDir)
            store = localStore
            _state.value = localStore.load()
            initialized = true
        }
    }

    /**
     * Pulls the latest cached [DataItem] from Google Play services Wear OS Data Layer
     * in case the phone pushed an update before the watch app started.
     */
    fun syncLatestFromDataLayer(context: Context) {
        val appContext = context.applicationContext
        initialize(appContext)

        ioExecutor.execute {
            runCatching {
                val uri = Uri.Builder()
                    .scheme("wear")
                    .path(GlucoseDataContract.DATA_PATH)
                    .build()
                val buffer = Tasks.await(
                    Wearable.getDataClient(appContext).getDataItems(uri),
                    ASSET_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS,
                )
                try {
                    val latestItem = buffer
                        .map { it.freeze() }
                        .maxByOrNull { item ->
                            DataMapItem.fromDataItem(item)
                                .dataMap
                                .getLong(GlucoseDataContract.KEY_SENT_TIMESTAMP_MILLIS, 0L)
                        }
                    if (latestItem != null) {
                        applyDataItem(
                            context = appContext,
                            dataItem = latestItem,
                            isLiveUpdate = false,
                        )
                    }
                } finally {
                    buffer.release()
                }
            }.onFailure { error ->
                Log.w(TAG, "Unable to sync latest DataItem from Data Layer", error)
            }
        }
    }

    /**
     * Handles live `DATA_CHANGED` events delivered to either [GlucoseDataListenerService] or
     * a foreground `DataClient.OnDataChangedListener`.
     */
    fun handleDataEvents(context: Context, dataEvents: DataEventBuffer) {
        val appContext = context.applicationContext
        initialize(appContext)

        val frozenItems = buildList {
            for (event in dataEvents) {
                if (event.type == DataEvent.TYPE_CHANGED &&
                    event.dataItem.uri.path == GlucoseDataContract.DATA_PATH
                ) {
                    add(event.dataItem.freeze())
                }
            }
        }
        if (frozenItems.isEmpty()) return

        ioExecutor.execute {
            for (item in frozenItems) {
                runCatching {
                    applyDataItem(
                        context = appContext,
                        dataItem = item,
                        isLiveUpdate = true,
                    )
                }.onFailure { error ->
                    Log.e(TAG, "Failed to process incoming glucose DataItem", error)
                }
            }
        }
    }

    private fun applyDataItem(
        context: Context,
        dataItem: DataItem,
        isLiveUpdate: Boolean,
    ) {
        val dataMap = DataMapItem.fromDataItem(dataItem).dataMap
        val nowMillis = System.currentTimeMillis()
        val existing = _state.value

        val sentTimestamp = if (dataMap.containsKey(GlucoseDataContract.KEY_SENT_TIMESTAMP_MILLIS)) {
            dataMap.getLong(GlucoseDataContract.KEY_SENT_TIMESTAMP_MILLIS)
        } else {
            null
        }

        // If this is a startup sync of a DataItem we already persisted, keep our exact local receipt time.
        if (!isLiveUpdate &&
            sentTimestamp != null &&
            existing.sentTimestampMillis == sentTimestamp &&
            existing.receivedAtMillis != null
        ) {
            return
        }

        val readings = parseReadings(dataMap)

        val currentValue = when {
            dataMap.containsKey(GlucoseDataContract.KEY_CURRENT_VALUE_MG_DL) ->
                dataMap.getInt(GlucoseDataContract.KEY_CURRENT_VALUE_MG_DL)
            readings.isNotEmpty() -> readings.first().valueMgDl
            else -> null
        }

        val currentTimestamp = when {
            dataMap.containsKey(GlucoseDataContract.KEY_CURRENT_TIMESTAMP_MILLIS) ->
                dataMap.getLong(GlucoseDataContract.KEY_CURRENT_TIMESTAMP_MILLIS)
            readings.isNotEmpty() -> readings.first().timestampMillis
            else -> null
        }

        val asset = dataMap.getAsset(GlucoseDataContract.KEY_GRAPH_IMAGE)
        val imageBytes = if (asset != null) {
            loadAssetBytes(context, asset) ?: existing.graphImageBytes
        } else {
            existing.graphImageBytes
        }

        val receivedAtMillis = if (isLiveUpdate) {
            nowMillis
        } else if (sentTimestamp != null && sentTimestamp > 0L) {
            minOf(nowMillis, sentTimestamp)
        } else {
            nowMillis
        }

        val updated = GlucoseWatchState(
            currentValueMgDl = currentValue,
            currentTimestampMillis = currentTimestamp,
            readings = readings,
            graphImageBytes = imageBytes,
            receivedAtMillis = receivedAtMillis,
            sentTimestampMillis = sentTimestamp,
        )

        store?.save(updated)
        _state.value = updated
        runCatching {
            TileService.getUpdater(context).requestUpdate(GlumonTileService::class.java)
        }.onFailure { error ->
            Log.w(TAG, "Unable to request Wear OS Tile update", error)
        }
    }

    private fun parseReadings(dataMap: DataMap): List<GlucoseReading> {
        val mapList = dataMap.getDataMapArrayList(GlucoseDataContract.KEY_READINGS)
        if (!mapList.isNullOrEmpty()) {
            return mapList.mapNotNull { entry ->
                if (!entry.containsKey(GlucoseDataContract.KEY_READING_VALUE_MG_DL) ||
                    !entry.containsKey(GlucoseDataContract.KEY_READING_TIMESTAMP_MILLIS)
                ) {
                    null
                } else {
                    GlucoseReading(
                        valueMgDl = entry.getInt(GlucoseDataContract.KEY_READING_VALUE_MG_DL),
                        timestampMillis = entry.getLong(GlucoseDataContract.KEY_READING_TIMESTAMP_MILLIS),
                    )
                }
            }.sortedByDescending { it.timestampMillis }
        }

        val values = dataMap.getIntegerArrayList(GlucoseDataContract.KEY_READINGS_VALUES_MG_DL)
        val timestamps = dataMap.getLongArray(GlucoseDataContract.KEY_READINGS_TIMESTAMPS_MILLIS)
        if (values != null && timestamps != null) {
            val count = minOf(values.size, timestamps.size)
            return (0 until count).map { index ->
                GlucoseReading(
                    valueMgDl = values[index],
                    timestampMillis = timestamps[index],
                )
            }.sortedByDescending { it.timestampMillis }
        }

        return emptyList()
    }

    private fun loadAssetBytes(context: Context, asset: Asset): ByteArray? {
        return runCatching {
            val fdResponse = Tasks.await(
                Wearable.getDataClient(context).getFdForAsset(asset),
                ASSET_TIMEOUT_SECONDS,
                TimeUnit.SECONDS,
            )
            fdResponse.inputStream.use { input ->
                input.readBytes()
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to load graph Asset from Data Layer", error)
        }.getOrNull()
    }
}
