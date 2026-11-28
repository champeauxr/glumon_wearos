package com.example.glumon.data

import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/**
 * Receives Wear OS Data Layer updates from the companion phone app even while the watch UI
 * is closed or in the background, persisting the latest snapshot for immediate display.
 */
class GlucoseDataListenerService : WearableListenerService() {
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        GlucoseDataRepository.handleDataEvents(applicationContext, dataEvents)
    }
}
