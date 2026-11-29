package com.example.glumon.presentation

import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import com.example.glumon.model.GlucoseReading
import com.example.glumon.model.GlucoseUnit
import com.example.glumon.model.GlucoseWatchState
import com.example.glumon.model.GraphLayoutGeometry
import com.example.glumon.model.SampleGlucoseData
import com.example.glumon.presentation.theme.GlumonColors
import com.example.glumon.presentation.theme.GlumonWearTheme
import com.example.glumon.presentation.theme.accentColor
import kotlinx.coroutines.delay
import kotlin.math.min

@Composable
fun GlumonWearApp(
    state: GlucoseWatchState,
    scrollToTopTrigger: Int = 0,
    isAmbient: Boolean = false,
    burnInProtectionRequired: Boolean = false,
    ambientUpdateTick: Int = 0,
    graphImageOverride: ImageBitmap? = null,
    clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    var unit by remember { mutableStateOf(GlucoseUnit.MG_DL) }
    var resumeTick by remember { mutableIntStateOf(0) }
    var nowMillis by remember { mutableLongStateOf(clockMillis()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMillis = clockMillis()
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Re-evaluate automatically once 11 minutes have elapsed since the last received companion update,
    // including during ambient mode updates.
    LaunchedEffect(state.receivedAtMillis, resumeTick, ambientUpdateTick) {
        nowMillis = clockMillis()
        val remainingMillis = state.millisUntilStale(nowMillis)
        if (remainingMillis != null && remainingMillis > 0L) {
            delay(remainingMillis)
            nowMillis = clockMillis()
        }
    }

    val displayedCurrentReading = state.displayedCurrentReading(nowMillis)
    val decodedGraphImage = remember(state.graphImageBytes) {
        state.graphImageBytes?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }
    val resolvedGraphImage = graphImageOverride ?: decodedGraphImage

    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            listState.scrollToItem(0)
        }
    }

    // Gentle 2 dp shift across ambient ticks when OLED burn-in protection is required.
    val ambientShiftX = if (isAmbient && burnInProtectionRequired) {
        when (ambientUpdateTick % 4) {
            1 -> 2.dp
            3 -> (-2).dp
            else -> 0.dp
        }
    } else {
        0.dp
    }
    val ambientShiftY = if (isAmbient && burnInProtectionRequired) {
        when (ambientUpdateTick % 4) {
            2 -> 2.dp
            3 -> (-2).dp
            else -> 0.dp
        }
    } else {
        0.dp
    }

    AppScaffold(timeText = {}) {
        ScreenScaffold(
            scrollState = listState,
            scrollIndicator = {
                if (!isAmbient) {
                    ScrollIndicator(
                        state = listState,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            },
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .offset(x = ambientShiftX, y = ambientShiftY),
            ) {
                val isRound = LocalConfiguration.current.isScreenRound
                val screenWidthDp = maxWidth.value
                val screenHeightDp = maxHeight.value
                val diameterDp = min(screenWidthDp, screenHeightDp)

                val topInsetDp = if (isRound) (diameterDp * 0.045f).coerceAtLeast(8f) else 6f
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

                val listRowHorizontalPadding = if (isRound) {
                    ((screenWidthDp - graphSize.widthDp) / 2f).coerceAtLeast(14f).dp
                } else {
                    10.dp
                }
                val bottomPadding = if (isRound) (diameterDp * 0.18f).dp else 16.dp

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .rotaryScrollable(
                            behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                            focusRequester = focusRequester,
                        ),
                    contentPadding = PaddingValues(
                        top = topInsetDp.dp,
                        bottom = bottomPadding,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "hero_current_and_graph") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            CurrentReadingHeader(
                                reading = displayedCurrentReading,
                                unit = unit,
                                is24Hour = is24Hour,
                                heightDp = headerHeightDp,
                                isAmbient = isAmbient,
                                onToggleUnit = {
                                    unit = if (unit == GlucoseUnit.MG_DL) {
                                        GlucoseUnit.MMOL_L
                                    } else {
                                        GlucoseUnit.MG_DL
                                    }
                                },
                            )

                            Spacer(modifier = Modifier.height(headerToGraphGapDp.dp))

                            if (resolvedGraphImage != null) {
                                Image(
                                    bitmap = resolvedGraphImage,
                                    contentDescription = "12-hour glucose readings graph",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(
                                            width = graphSize.widthDp.dp,
                                            height = graphSize.heightDp.dp,
                                        )
                                        .alpha(if (isAmbient) 0.78f else 1f)
                                        .clip(RoundedCornerShape(6.dp)),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(
                                            width = graphSize.widthDp.dp,
                                            height = graphSize.heightDp.dp,
                                        )
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isAmbient) Color.Black else Color(0xFF111824))
                                        .border(1.dp, Color(0xFF334155), RoundedCornerShape(6.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Waiting for\ncompanion graph…",
                                        color = GlumonColors.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "readings_section_header") {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "LAST 12 HOURS",
                            color = GlumonColors.TextSecondary,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                            ),
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }

                    if (state.readings.isEmpty()) {
                        item(key = "readings_empty") {
                            Text(
                                text = "No readings received yet",
                                color = GlumonColors.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(
                                    horizontal = listRowHorizontalPadding,
                                    vertical = 8.dp,
                                ),
                            )
                        }
                    } else {
                        items(
                            items = state.readings,
                            key = { reading -> reading.timestampMillis },
                        ) { reading ->
                            GlucoseReadingRow(
                                reading = reading,
                                unit = unit,
                                is24Hour = is24Hour,
                                isAmbient = isAmbient,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = listRowHorizontalPadding,
                                        vertical = 3.dp,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentReadingHeader(
    reading: GlucoseReading?,
    unit: GlucoseUnit,
    is24Hour: Boolean,
    heightDp: Float,
    isAmbient: Boolean,
    onToggleUnit: () -> Unit,
) {
    val valueText = reading?.formattedValue(unit) ?: "--"
    val valueColor = when {
        reading == null -> GlumonColors.TextSecondary
        isAmbient -> Color(0xFFE2E8F0)
        else -> reading.rangeStatus.accentColor()
    }
    val timeColor = if (isAmbient) Color(0xFF94A3B8) else MaterialTheme.colorScheme.onSurface
    val valueFontSize = (heightDp * 0.78f).coerceIn(26f, 34f).sp

    Box(
        modifier = Modifier
            .height(heightDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !isAmbient, onClick = onToggleUnit)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = valueText,
                color = valueColor,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = valueFontSize,
                    lineHeight = valueFontSize,
                    fontWeight = if (isAmbient) FontWeight.Medium else FontWeight.Bold,
                ),
            )
            if (reading != null) {
                Spacer(modifier = Modifier.width(5.dp))
                Column(
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = unit.label,
                        color = GlumonColors.TextSecondary,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    Text(
                        text = reading.formattedTime(use24Hour = is24Hour),
                        color = timeColor,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun GlucoseReadingRow(
    reading: GlucoseReading,
    unit: GlucoseUnit,
    is24Hour: Boolean,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val statusColor = if (isAmbient) Color(0xFFE2E8F0) else reading.rangeStatus.accentColor()
    val rowBackground = if (isAmbient) Color.Black else GlumonColors.SurfaceCard
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(rowBackground)
            .then(
                if (isAmbient) {
                    Modifier.border(1.dp, Color(0xFF334155), shape)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = reading.formattedValue(unit),
                color = statusColor,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = unit.label,
                color = GlumonColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        Text(
            text = reading.formattedTime(use24Hour = is24Hour),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFeatureSettings = "tnum",
            ),
        )
    }
}

@WearPreviewDevices
@Composable
private fun GlumonWearAppPreview() {
    val readings = SampleGlucoseData.createPreviewReadings()
    val previewAnchor = readings.first().timestampMillis
    val state = GlucoseWatchState(
        currentValueMgDl = readings.first().valueMgDl,
        currentTimestampMillis = previewAnchor,
        readings = readings,
        receivedAtMillis = previewAnchor,
        sentTimestampMillis = previewAnchor,
    )
    GlumonWearTheme {
        GlumonWearApp(
            state = state,
            graphImageOverride = SampleGraphGenerator.createSampleGraphBitmap(readings),
            clockMillis = { previewAnchor + 2 * 60_000L },
        )
    }
}

@WearPreviewDevices
@Composable
private fun GlumonWearAppStalePreview() {
    val readings = SampleGlucoseData.createPreviewReadings()
    val previewAnchor = readings.first().timestampMillis
    val state = GlucoseWatchState(
        currentValueMgDl = readings.first().valueMgDl,
        currentTimestampMillis = previewAnchor,
        readings = readings,
        receivedAtMillis = previewAnchor,
        sentTimestampMillis = previewAnchor,
    )
    GlumonWearTheme {
        GlumonWearApp(
            state = state,
            graphImageOverride = SampleGraphGenerator.createSampleGraphBitmap(readings),
            clockMillis = { previewAnchor + 12 * 60_000L },
        )
    }
}
