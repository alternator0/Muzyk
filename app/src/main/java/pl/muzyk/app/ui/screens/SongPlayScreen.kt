package pl.muzyk.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.PerformanceResult
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.ui.components.BarPracticeCanvas
import pl.muzyk.app.ui.components.ConfettiOverlay
import pl.muzyk.app.ui.components.CountInDotsBar
import pl.muzyk.app.ui.components.MetronomeDrawer
import pl.muzyk.app.ui.components.ScoreRollCanvas
import pl.muzyk.app.ui.theme.LocalMuzykThemeDef
import kotlin.math.roundToInt

@Composable
fun SongPlayScreen(
    score: ParsedScore,
    mode: PlayMode,
    hand: HandSelection,
    bpmScale: Float,
    metronomeVolume: Float,
    isPlaying: Boolean,
    countInBeat: Int,
    currentBeatProvider: () -> Double,
    previewBeat: Double = 0.0,
    previewMeasureIndex: Int = 0,
    practiceMeasureIndex: Int,
    startMeasureIndex: Int,
    endMeasureIndex: Int,
    loopEnabled: Boolean,
    noteStates: Map<Int, NoteEvalState>,
    midiConnected: Boolean,
    midiDeviceName: String,
    performanceResult: PerformanceResult?,
    onModeChange: (PlayMode) -> Unit,
    onHandChange: (HandSelection) -> Unit,
    onStartStop: () -> Unit,
    onRestart: () -> Unit,
    onScrubPreviewBeat: (Double) -> Unit,
    onScrubPreviewMeasure: (Int) -> Unit,
    onSetLoopStartMeasure: (Int) -> Unit,
    onSetLoopEndMeasure: (Int) -> Unit,
    onSetLoopEnabled: (Boolean) -> Unit,
    onResetFullRange: () -> Unit,
    onBpmScaleChange: (Float) -> Unit,
    onResetBaseTempo: () -> Unit,
    onMetronomeVolumeChange: (Float) -> Unit,
    onDismissResult: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showMetronomeDrawer by remember { mutableStateOf(false) }
    var confettiTriggerKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(performanceResult) {
        if (performanceResult != null) {
            confettiTriggerKey += 1
        }
    }

    val totalMeasures = score.measures.size
    val maxMeasureIndex = (totalMeasures - 1).coerceAtLeast(0)
    val safeStart = startMeasureIndex.coerceIn(0, maxMeasureIndex)
    val safeEnd = endMeasureIndex.coerceIn(safeStart, maxMeasureIndex)
    val isImmersivePlaying = isPlaying || countInBeat > 0

    LaunchedEffect(isImmersivePlaying) {
        if (isImmersivePlaying) {
            showMetronomeDrawer = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact landscape-optimized top bar — hidden while playing/count-in
            AnimatedVisibility(
                visible = !isImmersivePlaying,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)
            ) {
                SongPlayTopBar(
                    title = score.title,
                    hasTwoHands = score.hasTwoHands,
                    mode = mode,
                    hand = hand,
                    bpm = (bpmScale * score.baseBpm).roundToInt(),
                    isPlaying = isPlaying,
                    midiConnected = midiConnected,
                    midiDeviceName = midiDeviceName,
                    onModeChange = onModeChange,
                    onHandChange = onHandChange,
                    onToggleMetronomeDrawer = { showMetronomeDrawer = !showMetronomeDrawer },
                    onRestart = onRestart,
                    onStartStop = onStartStop,
                    onBack = onBack
                )
            }

            val safePreviewMeasure = previewMeasureIndex.coerceIn(0, maxMeasureIndex)
            val hasPartialRange = safeStart > 0 || safeEnd < maxMeasureIndex
            val showMarkers = loopEnabled || hasPartialRange

            // Center notation area (full screen while playing)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (mode == PlayMode.PRACTICE) {
                    BarPracticeCanvas(
                        score = score,
                        currentMeasureIndex = if (isPlaying) {
                            practiceMeasureIndex.coerceIn(0, maxMeasureIndex)
                        } else {
                            safePreviewMeasure
                        },
                        startMeasureIndex = safeStart,
                        endMeasureIndex = safeEnd,
                        isPlaying = isPlaying,
                        showLoopMarkers = showMarkers,
                        onScrubMeasure = onScrubPreviewMeasure,
                        noteStates = noteStates,
                        handSelection = if (score.hasTwoHands) hand else HandSelection.RIGHT,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ScoreRollCanvas(
                        score = score,
                        currentBeatProvider = currentBeatProvider,
                        isPlaying = isPlaying,
                        previewBeat = previewBeat,
                        noteStates = noteStates,
                        handSelection = if (score.hasTwoHands) hand else HandSelection.RIGHT,
                        startMeasureIndex = safeStart,
                        endMeasureIndex = safeEnd,
                        showLoopMarkers = showMarkers,
                        onScrubBeat = onScrubPreviewBeat,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Minimal floating controls while playing: ONLY circular Restart + Stop
                androidx.compose.animation.AnimatedVisibility(
                    visible = isImmersivePlaying && performanceResult == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = onRestart,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Restart utworu lub pętli",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Button(
                            onClick = onStartStop,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                }

                CountInDotsBar(
                    activeBeat = countInBeat,
                    visible = countInBeat > 0,
                    modifier = Modifier.align(Alignment.Center)
                )

                MetronomeDrawer(
                    visible = showMetronomeDrawer && !isImmersivePlaying,
                    baseBpm = score.baseBpm,
                    bpmScale = bpmScale,
                    metronomeVolume = metronomeVolume,
                    onBpmScaleChange = onBpmScaleChange,
                    onResetBaseTempo = onResetBaseTempo,
                    onMetronomeVolumeChange = onMetronomeVolumeChange,
                    onDismiss = { showMetronomeDrawer = false },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                )
            }

            // Compact bottom seek & A-B loop bar — hidden while playing/count-in
            AnimatedVisibility(
                visible = !isImmersivePlaying,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                SongPlayBottomBar(
                    mode = mode,
                    isPlaying = isPlaying,
                    totalMeasures = totalMeasures,
                    previewMeasureIndex = safePreviewMeasure,
                    activeMeasureIndex = if (mode == PlayMode.PRACTICE) {
                        practiceMeasureIndex.coerceIn(0, maxMeasureIndex)
                    } else {
                        safePreviewMeasure
                    },
                    startMeasureIndex = safeStart,
                    endMeasureIndex = safeEnd,
                    loopEnabled = loopEnabled,
                    onScrubPreviewMeasure = { target ->
                        onScrubPreviewMeasure(target.coerceIn(0, maxMeasureIndex))
                    },
                    onSetLoopStartMeasure = onSetLoopStartMeasure,
                    onSetLoopEndMeasure = onSetLoopEndMeasure,
                    onSetLoopEnabled = onSetLoopEnabled,
                    onResetFullRange = onResetFullRange
                )
            }
        }

        // In-layout modal overlay for end-of-run PerformanceResult
        if (performanceResult != null) {
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                PerformanceResultCard(
                    result = performanceResult,
                    onPlayAgain = {
                        onDismissResult()
                        onRestart()
                    },
                    onPrimaryDone = {
                        onDismissResult()
                        if (performanceResult.percent < 70) {
                            onBack()
                        }
                    }
                )
            }

            // Confetti rendered above the scrim so edge-launched particles are never obscured
            ConfettiOverlay(
                kind = performanceResult.confettiKind,
                triggerKey = confettiTriggerKey,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SongPlayTopBar(
    title: String,
    hasTwoHands: Boolean,
    mode: PlayMode,
    hand: HandSelection,
    bpm: Int,
    isPlaying: Boolean,
    midiConnected: Boolean,
    midiDeviceName: String,
    onModeChange: (PlayMode) -> Unit,
    onHandChange: (HandSelection) -> Unit,
    onToggleMetronomeDrawer: () -> Unit,
    onRestart: () -> Unit,
    onStartStop: () -> Unit,
    onBack: () -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Row 1: Navigation, Title, MIDI status, Metronome, Restart, Start/Stop
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onBack,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Wróć",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Wróć", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Compact MIDI status badge
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (midiConnected) {
                        Color(0xFF16A34A).copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (midiConnected) Color(0xFF16A34A).copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (midiConnected) Icons.Rounded.Usb else Icons.Rounded.UsbOff,
                            contentDescription = if (midiConnected) "MIDI: $midiDeviceName" else "Brak MIDI",
                            modifier = Modifier.size(14.dp),
                            tint = if (midiConnected) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (midiConnected) "MIDI" else "Brak MIDI",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (midiConnected) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                OutlinedButton(
                    onClick = onToggleMetronomeDrawer,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Metronom ($bpm BPM)",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "$bpm",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onRestart,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Restart",
                        modifier = Modifier.size(16.dp)
                    )
                }

                Button(
                    onClick = onStartStop,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    colors = if (isPlaying) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Stop" else "Start",
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = if (isPlaying) "Stop" else "Start",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }

            // Row 2: Always-visible Mode switcher (Trening / Normalny / Odsłuch) + Hand selector
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                PlayMode.entries.forEach { entry ->
                    FilterChip(
                        selected = mode == entry,
                        onClick = { onModeChange(entry) },
                        label = {
                            Text(
                                text = entry.labelPl,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (mode == entry) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.height(30.dp)
                    )
                }

                Spacer(Modifier.width(4.dp))

                if (hasTwoHands) {
                    HandSelection.entries.forEach { entry ->
                        FilterChip(
                            selected = hand == entry,
                            onClick = { onHandChange(entry) },
                            label = {
                                Text(
                                    text = entry.labelPl,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            modifier = Modifier.height(30.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Prawa ręka",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SongPlayBottomBar(
    mode: PlayMode,
    isPlaying: Boolean,
    totalMeasures: Int,
    previewMeasureIndex: Int,
    activeMeasureIndex: Int,
    startMeasureIndex: Int,
    endMeasureIndex: Int,
    loopEnabled: Boolean,
    onScrubPreviewMeasure: (Int) -> Unit,
    onSetLoopStartMeasure: (Int) -> Unit,
    onSetLoopEndMeasure: (Int) -> Unit,
    onSetLoopEnabled: (Boolean) -> Unit,
    onResetFullRange: () -> Unit
) {
    val maxIndex = (totalMeasures - 1).coerceAtLeast(0)
    val safePreview = previewMeasureIndex.coerceIn(0, maxIndex)
    val safeActive = activeMeasureIndex.coerceIn(0, maxIndex)
    val safeStart = startMeasureIndex.coerceIn(0, maxIndex)
    val safeEnd = endMeasureIndex.coerceIn(safeStart, maxIndex)
    val hasPartialRange = safeStart > 0 || safeEnd < maxIndex
    var lastSliderTarget by remember { mutableIntStateOf(-1) }

    val labelText = when {
        totalMeasures <= 0 -> "Brak taktów"
        isPlaying && mode == PlayMode.PRACTICE -> "Takt ${safeActive + 1}/$totalMeasures (A ${safeStart + 1}–B ${safeEnd + 1})"
        isPlaying -> "Granie: A ${safeStart + 1}–B ${safeEnd + 1}/$totalMeasures"
        else -> "Podgląd: takt ${safePreview + 1}/$totalMeasures"
    }

    val sliderContent: @Composable (Modifier) -> Unit = { mod ->
        Slider(
            value = (if (isPlaying) safeActive else safePreview).toFloat()
                .coerceIn(0f, (totalMeasures - 1).coerceAtLeast(1).toFloat()),
            onValueChange = { raw ->
                if (!isPlaying && totalMeasures > 1) {
                    val target = raw.roundToInt().coerceIn(0, maxIndex)
                    if (target != lastSliderTarget) {
                        lastSliderTarget = target
                        onScrubPreviewMeasure(target)
                    }
                }
            },
            onValueChangeFinished = {
                lastSliderTarget = -1
            },
            valueRange = 0f..(totalMeasures - 1).coerceAtLeast(1).toFloat(),
            steps = (totalMeasures - 2).coerceAtLeast(0),
            enabled = !isPlaying && totalMeasures > 1,
            modifier = mod
        )
    }

    val loopControls: @Composable () -> Unit = {
        if (mode == PlayMode.PRACTICE) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Repeat,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Auto-pętla",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }
        } else {
            FilterChip(
                selected = loopEnabled,
                onClick = { onSetLoopEnabled(!loopEnabled) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Repeat,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        text = "Pętla A–B",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                },
                modifier = Modifier.height(30.dp)
            )
        }

        MeasureStepper(
            label = "A",
            measureOneBased = safeStart + 1,
            canDecrease = safeStart > 0,
            canIncrease = safeStart < safeEnd,
            onDecrease = { onSetLoopStartMeasure((safeStart - 1).coerceAtLeast(0)) },
            onIncrease = { onSetLoopStartMeasure((safeStart + 1).coerceAtMost(safeEnd)) }
        )

        OutlinedButton(
            onClick = { onSetLoopStartMeasure(safePreview) },
            enabled = !isPlaying && totalMeasures > 0,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(text = "Tu A", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }

        MeasureStepper(
            label = "B",
            measureOneBased = safeEnd + 1,
            canDecrease = safeEnd > safeStart,
            canIncrease = safeEnd < maxIndex,
            onDecrease = { onSetLoopEndMeasure((safeEnd - 1).coerceAtLeast(safeStart)) },
            onIncrease = { onSetLoopEndMeasure((safeEnd + 1).coerceAtMost(maxIndex)) }
        )

        OutlinedButton(
            onClick = { onSetLoopEndMeasure(safePreview) },
            enabled = !isPlaying && totalMeasures > 0,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(text = "Tu B", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }

        if (hasPartialRange) {
            OutlinedButton(
                onClick = onResetFullRange,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(text = "Cały", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }

    Surface(
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                sliderContent(Modifier.weight(1f))
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                loopControls()
            }
        }
    }
}

@Composable
private fun MeasureStepper(
    label: String,
    measureOneBased: Int,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Text(
                text = "$label:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )
            IconButton(
                onClick = onDecrease,
                enabled = canDecrease,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Zmniejsz $label",
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = "$measureOneBased",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            IconButton(
                onClick = onIncrease,
                enabled = canIncrease,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Zwiększ $label",
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun PerformanceResultCard(
    result: PerformanceResult,
    onPlayAgain: () -> Unit,
    onPrimaryDone: () -> Unit
) {
    val themeDef = LocalMuzykThemeDef.current
    val accentColor = Color(themeDef.accentArgb)
    val passed = result.percent >= 70

    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (passed) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .padding(16.dp)
            .widthIn(min = 320.dp, max = 460.dp)
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!passed) {
                // Calm, neutral < 70% card (no harsh red, no confetti)
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = "Spróbuj jeszcze raz",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${result.percent}%",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (result.extraWrongHits > 0) {
                        "${result.hitCount}/${result.totalNotes} nut • Błędne klawisze: ${result.extraWrongHits}"
                    } else {
                        "${result.hitCount}/${result.totalNotes} nut"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (result.isNewPersonalBest) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (result.previousBestPercent > 0) {
                                "Nowy rekord: ${result.percent}% (poprzednio ${result.previousBestPercent}%)"
                            } else {
                                "Nowy rekord osobisty!"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (!result.unrecordedReasonPl.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = result.unrecordedReasonPl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPrimaryDone,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Wróć do mapy")
                    }
                    Button(
                        onClick = onPlayAgain,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Zagraj ponownie")
                    }
                }
            } else {
                // Passed >= 70% card
                Icon(
                    imageVector = if (result.isPerfect100) Icons.Rounded.EmojiEvents else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (result.isPerfect100) accentColor else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                )
                Text(
                    text = "Brawo!",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Ukończono utwór!",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "${result.percent}%",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (result.isOfficialRecord) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { idx ->
                            val earned = idx < result.starsEarned
                            Icon(
                                imageVector = if (earned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = null,
                                tint = if (earned) accentColor else MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                if (result.isPerfect100) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = accentColor.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, accentColor)
                    ) {
                        Text(
                            text = "100%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (result.extraWrongHits > 0) {
                        "${result.hitCount}/${result.totalNotes} nut • Błędne klawisze: ${result.extraWrongHits}"
                    } else {
                        "${result.hitCount}/${result.totalNotes} nut"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (result.isNewPersonalBest) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (result.previousBestPercent > 0) {
                                "Nowy rekord: ${result.percent}% (poprzednio ${result.previousBestPercent}%)"
                            } else {
                                "Nowy rekord osobisty!"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (!result.isOfficialRecord && !result.unrecordedReasonPl.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = result.unrecordedReasonPl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (result.unlockedNewLevelNumber != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Odblokowano poziom ${result.unlockedNewLevelNumber}!",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (result.unlockedExtrasVault) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "Odblokowano Schowek Inne!",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPlayAgain,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Zagraj ponownie")
                    }
                    Button(
                        onClick = onPrimaryDone,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Gotowe")
                    }
                }
            }
        }
    }
}
