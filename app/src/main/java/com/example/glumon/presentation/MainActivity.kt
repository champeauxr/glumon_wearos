package com.example.glumon.presentation

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.ambient.AmbientLifecycleObserver
import com.example.glumon.data.GlucoseDataRepository
import com.example.glumon.presentation.theme.GlumonWearTheme
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.Wearable

class MainActivity : ComponentActivity() {
    private var scrollToTopTrigger by mutableIntStateOf(0)
    private var isAmbient by mutableStateOf(false)
    private var burnInProtectionRequired by mutableStateOf(false)
    private var ambientUpdateTick by mutableIntStateOf(0)

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            isAmbient = true
            burnInProtectionRequired = ambientDetails.burnInProtectionRequired
            ambientUpdateTick++
        }

        override fun onUpdateAmbient() {
            ambientUpdateTick++
        }

        override fun onExitAmbient() {
            isAmbient = false
            ambientUpdateTick++
        }
    }

    private lateinit var ambientObserver: AmbientLifecycleObserver

    private val dataChangedListener = DataClient.OnDataChangedListener { dataEvents ->
        GlucoseDataRepository.handleDataEvents(applicationContext, dataEvents)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)

        // Register Always-On / Ambient mode support so Wear OS keeps the screen sharp (unblurred).
        ambientObserver = AmbientLifecycleObserver(this, ambientCallback)
        lifecycle.addObserver(ambientObserver)

        GlucoseDataRepository.initialize(applicationContext)
        GlucoseDataRepository.syncLatestFromDataLayer(applicationContext)

        setContent {
            val watchState by GlucoseDataRepository.state.collectAsState()
            GlumonWearTheme {
                GlumonWearApp(
                    state = watchState,
                    scrollToTopTrigger = scrollToTopTrigger,
                    isAmbient = isAmbient,
                    burnInProtectionRequired = burnInProtectionRequired,
                    ambientUpdateTick = ambientUpdateTick,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SCROLL_TO_TOP, false)) {
            scrollToTopTrigger++
        }
    }

    override fun onResume() {
        super.onResume()
        Wearable.getDataClient(this).addListener(dataChangedListener)
        GlucoseDataRepository.syncLatestFromDataLayer(applicationContext)
    }

    override fun onPause() {
        Wearable.getDataClient(this).removeListener(dataChangedListener)
        super.onPause()
    }

    companion object {
        const val EXTRA_SCROLL_TO_TOP: String = "com.example.glumon.EXTRA_SCROLL_TO_TOP"
    }
}
