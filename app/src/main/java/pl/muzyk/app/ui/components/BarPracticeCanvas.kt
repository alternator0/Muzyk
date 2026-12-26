package pl.muzyk.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import pl.muzyk.app.R
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreMeasure
import pl.muzyk.app.model.ScoreNote
import pl.muzyk.app.model.TimeSignature
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private data class PracticeNoteLayout(
    val note: ScoreNote,
    val effectiveStaff: Int,
    val x: Float,
    val y: Float,
    val noteX: Float,
    val stemUp: Boolean,
    val displayedAlter: Int?,
    val accidentalCol: Int
)

/**
 * Enlarged bar-by-bar view for Tryb Treningowy with smooth horizontal gliding transitions.
 * Shows the active measure at ~68% width after clefs/key/time signature, plus a subtle
 * preview of the following measure (when within `endMeasureIndex`) at alpha = 0.42f.
 * HIT notes turn green; PENDING notes remain standard ink color with zero pre-play hints.
 */
@Composable
fun BarPracticeCanvas(
    score: ParsedScore,
    currentMeasureIndex: Int,
    startMeasureIndex: Int = 0,
    endMeasureIndex: Int = (score.measures.size - 1).coerceAtLeast(0),
    isPlaying: Boolean = true,
    showLoopMarkers: Boolean = false,
    onScrubMeasure: ((Int) -> Unit)? = null,
    noteStates: Map<Int, NoteEvalState> = emptyMap(),
    handSelection: HandSelection = HandSelection.BOTH,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val inkColor = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val loopStartColor = MaterialTheme.colorScheme.primary
    val loopEndColor = Color(0xFFF59E0B)
    val hitColor = if (isDark) Color(0xFF22C55E) else Color(0xFF16A34A)
    val missedColor = Color(0xFF94A3B8).copy(alpha = 0.65f)
    val tieRootMap = remember(score.songId) { buildTieChainRootMap(score) }

    val safeCurrentIdx = if (score.measures.isNotEmpty()) {
        currentMeasureIndex.coerceIn(0, score.measures.lastIndex)
    } else {
        0
    }
    val latestCurrentIdx by rememberUpdatedState(safeCurrentIdx)
    val latestOnScrubMeasure by rememberUpdatedState(onScrubMeasure)
    val animMeasurePos = remember(score.songId) { Animatable(safeCurrentIdx.toFloat()) }
    LaunchedEffect(safeCurrentIdx) {
        val delta = safeCurrentIdx.toFloat() - animMeasurePos.value
        val absDelta = abs(delta)
        val shouldAnimate = (delta > 0f && delta <= 4.0f) || (delta < 0f && absDelta <= 1.25f)
        if (shouldAnimate) {
            val durationMs = (360 + ((absDelta - 1f).coerceAtLeast(0f) * 140f).toInt()).coerceIn(340, 580)
            animMeasurePos.animateTo(
                targetValue = safeCurrentIdx.toFloat(),
                animationSpec = tween(
                    durationMillis = durationMs,
                    easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
                )
            )
        } else {
            animMeasurePos.snapTo(safeCurrentIdx.toFloat())
        }
    }

    val treblePainter = painterResource(R.drawable.ic_music_treble_clef)
    val bassPainter = painterResource(R.drawable.ic_music_bass_clef)
    val glyphPainters = rememberMusicNoteRestPainters()
    val sharpPainter = painterResource(R.drawable.ic_music_sharp)
    val flatPainter = painterResource(R.drawable.ic_music_flat)
    val naturalPainter = painterResource(R.drawable.ic_music_natural)

    val timeSigPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
    }
    val barNumberPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = surfaceColor,
        tonalElevation = 1.dp
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(score, isPlaying, onScrubMeasure) {
                    if (isPlaying || latestOnScrubMeasure == null || score.measures.isEmpty()) {
                        return@pointerInput
                    }
                    var dragStartIdx = 0f
                    var cumulativePx = 0f
                    var lastEmitted = -1
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragStartIdx = latestCurrentIdx.toFloat()
                            cumulativePx = 0f
                            lastEmitted = latestCurrentIdx
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            cumulativePx += dragAmount
                            val slotW = maxOf(size.width * 0.45f, 140.dp.toPx())
                            val targetIdx = (dragStartIdx - cumulativePx / slotW)
                                .roundToInt()
                                .coerceIn(0, score.measures.lastIndex)
                            if (targetIdx != lastEmitted) {
                                lastEmitted = targetIdx
                                latestOnScrubMeasure?.invoke(targetIdx)
                            }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val twoStaves = score.hasTwoHands
            val minLineGap = (if (twoStaves) 9.dp else 11.dp).toPx()
            val maxLineGap = (if (twoStaves) 16.dp else 20.dp).toPx()
            val lineGap = (if (twoStaves) h / 15.8f else h / 9.8f).coerceIn(minLineGap, maxLineGap)
            val halfStep = lineGap / 2f
            val strokeW = (lineGap * 0.095f).coerceIn(1.6f, 3.8f)

            val trebleTopPos = 38 // F5
            val bassTopPos = 26   // A3
            val systemSpan = if (twoStaves) lineGap * 10.8f else lineGap * 4.0f
            val trebleTopY = ((h - systemSpan) / 2f).coerceAtLeast(lineGap * 2.2f)
            val bassTopY = trebleTopY + lineGap * 6.8f

            fun yForStaffPos(staff: Int, pos: Int): Float {
                val useBass = twoStaves && staff == 2
                return if (useBass) {
                    bassTopY + (bassTopPos - pos) * halfStep
                } else {
                    trebleTopY + (trebleTopPos - pos) * halfStep
                }
            }

            val leftMargin = (w * 0.024f).coerceAtLeast(12f)
            val rightMargin = (w - leftMargin).coerceAtLeast(leftMargin + 40f)
            val staffTopY = trebleTopY
            val staffBottomY = if (twoStaves) bassTopY + 4 * lineGap else trebleTopY + 4 * lineGap

            val measures = score.measures
            val totalMeasures = measures.size
            val activeMeasure: ScoreMeasure? = if (totalMeasures > 0) {
                measures[safeCurrentIdx]
            } else {
                null
            }
            val clampedStart = if (totalMeasures > 0) startMeasureIndex.coerceIn(0, totalMeasures - 1) else 0
            val clampedEnd = if (totalMeasures > 0) endMeasureIndex.coerceIn(clampedStart, totalMeasures - 1) else -1

            val headerFifths = (activeMeasure?.fifths ?: score.initialFifths).coerceIn(-7, 7)
            val headerTimeSig = activeMeasure?.timeSignature ?: score.initialTimeSignature

            // Fixed left header geometry (clefs + key signature + time signature)
            val trebleH = lineGap * 6.5f
            val trebleW = trebleH * (15.186f / 40.768f)
            val bassH = lineGap * 3.5f
            val bassW = bassH * (18f / 20f)
            val clefX = leftMargin + lineGap * 0.55f
            val clefMaxW = if (twoStaves) maxOf(trebleW, bassW) else trebleW

            val absFifths = abs(headerFifths)
            val keySigStartX = clefX + clefMaxW + lineGap * 0.6f
            val keySigStepX = lineGap * 0.60f
            val keySigEndX = if (absFifths > 0) {
                keySigStartX + absFifths * keySigStepX + lineGap * 0.35f
            } else {
                keySigStartX
            }

            val timeSigW = lineGap * 1.45f
            val timeSigX = keySigEndX + timeSigW * 0.5f
            val headerEndX = (keySigEndX + timeSigW + lineGap * 0.7f).coerceAtMost(w * 0.42f)

            val animPos = animMeasurePos.value
            val usableWidth = (rightMargin - headerEndX).coerceAtLeast(lineGap * 6f)
            val showPreviewLayout = w >= 440.dp.toPx() && totalMeasures > 1
            val barWidth = if (showPreviewLayout) usableWidth * 0.68f else usableWidth

            val staffEndX = if (activeMeasure != null) {
                val lastBarRightX = headerEndX + ((totalMeasures - 1) - animPos + 1f) * barWidth
                minOf(rightMargin, lastBarRightX).coerceAtLeast(headerEndX)
            } else {
                rightMargin
            }

            // Staff lines stopping cleanly at the final closing barline when visible
            for (i in 0..4) {
                val y = trebleTopY + i * lineGap
                drawLine(
                    color = inkColor.copy(alpha = 0.76f),
                    start = Offset(leftMargin, y),
                    end = Offset(staffEndX, y),
                    strokeWidth = strokeW
                )
            }
            if (twoStaves) {
                for (i in 0..4) {
                    val y = bassTopY + i * lineGap
                    drawLine(
                        color = inkColor.copy(alpha = 0.76f),
                        start = Offset(leftMargin, y),
                        end = Offset(staffEndX, y),
                        strokeWidth = strokeW
                    )
                }
            }

            // Left connecting barline
            drawLine(
                color = inkColor,
                start = Offset(leftMargin, staffTopY),
                end = Offset(leftMargin, staffBottomY),
                strokeWidth = strokeW * 1.85f,
                cap = StrokeCap.Round
            )

            // Fixed left clefs + key signature + time signature
            translate(left = clefX, top = trebleTopY - lineGap * 1.05f) {
                with(treblePainter) {
                    draw(size = Size(trebleW, trebleH), colorFilter = ColorFilter.tint(inkColor))
                }
            }
            if (twoStaves) {
                translate(left = clefX, top = bassTopY + lineGap * 0.05f) {
                    with(bassPainter) {
                        draw(size = Size(bassW, bassH), colorFilter = ColorFilter.tint(inkColor))
                    }
                }
            }

            drawPracticeKeySignature(
                fifths = headerFifths,
                startX = keySigStartX,
                stepX = keySigStepX,
                lineGap = lineGap,
                twoStaves = twoStaves,
                yForStaffPos = ::yForStaffPos,
                sharpPainter = sharpPainter,
                flatPainter = flatPainter,
                color = inkColor
            )

            drawPracticeTimeSignature(
                timeSignature = headerTimeSig,
                centerX = timeSigX,
                trebleTopY = trebleTopY,
                bassTopY = bassTopY,
                twoStaves = twoStaves,
                lineGap = lineGap,
                paint = timeSigPaint,
                color = inkColor
            )

            if (activeMeasure == null) {
                // Closing barline only if empty score
                drawLine(
                    color = inkColor.copy(alpha = 0.75f),
                    start = Offset(rightMargin, staffTopY),
                    end = Offset(rightMargin, staffBottomY),
                    strokeWidth = strokeW * 1.4f
                )
                return@Canvas
            }

            val noteW = lineGap * SMUF_NOTEHEAD_W_RATIO

            // Helper to render one measure cleanly inside [barLeftX .. barRightX]
            fun renderMeasure(
                measure: ScoreMeasure,
                barLeftX: Float,
                barRightX: Float,
                barAlpha: Float,
                applyEvalColors: Boolean
            ): List<PracticeNoteLayout> {
                val innerPadLeft = lineGap * 1.45f
                val innerPadRight = lineGap * 1.0f
                val contentStartX = barLeftX + innerPadLeft
                val contentSpan = (barRightX - innerPadRight - contentStartX).coerceAtLeast(lineGap * 2f)
                val barBeats = measure.durationBeats.coerceAtLeast(0.25)

                // Bar number above top staff
                barNumberPaint.textSize = (lineGap * 0.95f).coerceAtLeast(16f)
                barNumberPaint.color = inkColor.copy(alpha = 0.68f * barAlpha).toArgb()
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText(
                        measure.displayNumber.toString(),
                        barLeftX + lineGap * 0.35f,
                        staffTopY - lineGap * 0.75f,
                        barNumberPaint
                    )
                }

                val keyAlters = practiceKeySigAlterMap(measure.fifths)
                val measureAccMemory = mutableMapOf<Pair<Int, Int>, Int>()

                val orderedEvents = measure.notes.sortedWith(
                    compareBy<ScoreNote> { it.startBeat }
                        .thenBy { if (twoStaves) it.staff else 1 }
                        .thenBy { it.staffPosition }
                )

                val chordGroups = orderedEvents
                    .filter { !it.isRest }
                    .groupBy { event ->
                        val effStaff = if (twoStaves) event.staff else 1
                        Triple(effStaff, event.voice, (event.startBeat * 1000).toLong())
                    }

                val secondOffsetMap = mutableMapOf<Int, Boolean>()
                val accDisplayMap = mutableMapOf<Int, Int?>()
                val accColMap = mutableMapOf<Int, Int>()
                val chordStemUpMap = mutableMapOf<Int, Boolean>()

                for ((groupKey, groupNotes) in chordGroups) {
                    val effStaff = groupKey.first
                    val middleLine = if (twoStaves && effStaff == 2) 22 else 34
                    val sortedByPos = groupNotes.sortedBy { it.staffPosition }
                    val minPos = sortedByPos.first().staffPosition
                    val maxPos = sortedByPos.last().staffPosition
                    val chordStemUp = ((minPos + maxPos) / 2.0) < middleLine

                    var prevPos: Int? = null
                    var prevOffset = false
                    for (n in sortedByPos) {
                        val pos = n.staffPosition
                        val last = prevPos
                        val offset = last != null && abs(pos - last) == 1 && !prevOffset
                        secondOffsetMap[n.id] = offset
                        chordStemUpMap[n.id] = chordStemUp
                        prevPos = pos
                        prevOffset = offset

                        val memKey = Pair(effStaff, pos)
                        val activeAlter = measureAccMemory[memKey] ?: (keyAlters[n.step] ?: 0)
                        val shownAlter = if (n.tieStop && n.alter == activeAlter) {
                            null
                        } else if (n.alter != activeAlter) {
                            measureAccMemory[memKey] = n.alter
                            n.alter
                        } else {
                            null
                        }
                        accDisplayMap[n.id] = shownAlter
                    }

                    val lastPosInCol = mutableListOf<Int>()
                    for (n in sortedByPos) {
                        if (accDisplayMap[n.id] != null) {
                            val pos = n.staffPosition
                            var col = 0
                            while (col < lastPosInCol.size && abs(pos - lastPosInCol[col]) <= 4) {
                                col++
                            }
                            if (col == lastPosInCol.size) lastPosInCol.add(pos) else lastPosInCol[col] = pos
                            accColMap[n.id] = col
                        }
                    }
                }

                fun xForBeatInBar(startBeatInMeasure: Double): Float {
                    val frac = (startBeatInMeasure / barBeats).toFloat().coerceIn(0f, 0.96f)
                    return contentStartX + frac * contentSpan
                }

                fun colorForNote(n: ScoreNote): Color {
                    val base = if (!applyEvalColors) {
                        inkColor
                    } else {
                        when (resolveNoteEvalState(n, noteStates, tieRootMap)) {
                            NoteEvalState.HIT -> hitColor
                            NoteEvalState.MISSED -> missedColor
                            NoteEvalState.PENDING -> {
                                val activeHand = n.matchesHand(handSelection, score.hasTwoHands)
                                if (!activeHand && twoStaves && handSelection != HandSelection.BOTH) {
                                    inkColor.copy(alpha = 0.35f)
                                } else {
                                    inkColor
                                }
                            }
                        }
                    }
                    return base.copy(alpha = base.alpha * barAlpha)
                }

                val layouts = mutableListOf<PracticeNoteLayout>()
                for (n in orderedEvents) {
                    if (n.isRest) continue
                    val effStaff = if (twoStaves) n.staff else 1
                    val baseX = xForBeatInBar(n.startBeatInMeasure)
                    val stemUp = chordStemUpMap[n.id] ?: (n.staffPosition < if (twoStaves && effStaff == 2) 22 else 34)
                    val secondShift = if (secondOffsetMap[n.id] == true) {
                        if (stemUp) noteW * 0.94f else -noteW * 0.94f
                    } else 0f
                    val noteX = baseX + secondShift
                    val noteY = yForStaffPos(effStaff, n.staffPosition)

                    layouts.add(
                        PracticeNoteLayout(
                            note = n,
                            effectiveStaff = effStaff,
                            x = baseX,
                            y = noteY,
                            noteX = noteX,
                            stemUp = stemUp,
                            displayedAlter = accDisplayMap[n.id],
                            accidentalCol = accColMap[n.id] ?: 0
                        )
                    )
                }

                // 1) Rests
                for (r in orderedEvents) {
                    if (!r.isRest) continue
                    val effStaff = if (twoStaves) r.staff else 1
                    val rx = xForBeatInBar(r.startBeatInMeasure)
                    val restAlpha = if (applyEvalColors && !r.matchesHand(handSelection, score.hasTwoHands) && twoStaves && handSelection != HandSelection.BOTH) {
                        0.35f * barAlpha
                    } else {
                        0.85f * barAlpha
                    }
                    val middleLinePos = if (twoStaves && effStaff == 2) 22 else 34
                    val fourthLinePos = middleLinePos + 2
                    drawSmuflRestGlyph(
                        noteType = r.noteType,
                        dotted = r.dotted,
                        x = rx,
                        middleLineY = yForStaffPos(effStaff, middleLinePos),
                        fourthLineY = yForStaffPos(effStaff, fourthLinePos),
                        lineGap = lineGap,
                        painters = glyphPainters,
                        color = inkColor.copy(alpha = restAlpha)
                    )
                }

                // 2) Ledger lines, accidentals, noteheads & dots
                for (layout in layouts) {
                    val n = layout.note
                    val color = colorForNote(n)

                    drawPracticeLedgerLines(
                        effectiveStaff = layout.effectiveStaff,
                        twoStaves = twoStaves,
                        pos = n.staffPosition,
                        centerX = layout.noteX,
                        noteW = noteW,
                        strokeW = strokeW,
                        lineColor = inkColor.copy(alpha = 0.78f * barAlpha),
                        yForStaffPos = ::yForStaffPos
                    )

                    val acc = layout.displayedAlter
                    if (acc != null) {
                        val accX = layout.x - noteW * 1.15f - layout.accidentalCol * (lineGap * 0.82f)
                        drawPracticeAccidentalGlyph(
                            alter = acc,
                            centerX = accX,
                            centerY = layout.y,
                            lineGap = lineGap,
                            sharpPainter = sharpPainter,
                            flatPainter = flatPainter,
                            naturalPainter = naturalPainter,
                            color = color
                        )
                    }

                    drawSmuflNoteheadGlyph(
                        noteType = n.noteType,
                        centerX = layout.noteX,
                        centerY = layout.y,
                        lineGap = lineGap,
                        painters = glyphPainters,
                        color = color
                    )

                    if (n.dotted) {
                        val dotY = if (n.staffPosition % 2 == 0) layout.y - halfStep * 0.45f else layout.y
                        val headHalfW = if (n.noteType == NoteDurationType.WHOLE) {
                            lineGap * SMUF_WHOLE_NOTEHEAD_W_RATIO * 0.5f
                        } else {
                            noteW * 0.5f
                        }
                        drawCircle(
                            color = color,
                            radius = lineGap * 0.16f,
                            center = Offset(layout.noteX + headHalfW + lineGap * 0.35f, dotY)
                        )
                    }
                }

                // 3) Stems, beams & flags
                drawPracticeStemsAndBeams(
                    measure = measure,
                    layouts = layouts,
                    twoStaves = twoStaves,
                    lineGap = lineGap,
                    noteW = noteW,
                    strokeW = strokeW,
                    glyphPainters = glyphPainters,
                    colorForNote = ::colorForNote
                )

                return layouts
            }

            val isPartialRange = totalMeasures > 0 && (clampedStart > 0 || clampedEnd < totalMeasures - 1)
            val drawMarkers = showLoopMarkers || isPartialRange

            fun alphaForMeasure(mIdx: Int): Float {
                val rel = mIdx.toFloat() - animPos
                val base = when {
                    rel < 0f -> (1f + rel * 1.25f).coerceIn(0f, 1f)
                    rel <= 1f -> if (showPreviewLayout) 1.0f - 0.58f * rel else 1.0f - 0.55f * rel
                    rel <= 2f -> if (showPreviewLayout) 0.42f * (2f - rel).coerceIn(0f, 1f) else 0f
                    else -> 0f
                }
                val outOfRange = isPartialRange && (mIdx < clampedStart || mIdx > clampedEnd)
                return if (!outOfRange) {
                    base
                } else if (mIdx == safeCurrentIdx && !isPlaying) {
                    base * 0.72f
                } else {
                    base * 0.42f
                }
            }

            clipRect(
                left = headerEndX,
                top = 0f,
                right = rightMargin,
                bottom = h
            ) {
                val minVisibleIdx = (floor(animPos).toInt() - 1).coerceAtLeast(0)
                val maxVisibleIdx = (ceil(animPos).toInt() + 2).coerceAtMost(totalMeasures - 1)
                val allVisibleLayouts = mutableListOf<PracticeNoteLayout>()

                for (mIdx in minVisibleIdx..maxVisibleIdx) {
                    val measure = measures[mIdx]
                    val relOffset = mIdx.toFloat() - animPos
                    val barLeftX = headerEndX + relOffset * barWidth
                    val barRightX = barLeftX + barWidth
                    val barAlpha = alphaForMeasure(mIdx)
                    if (barAlpha <= 0.01f || barRightX < headerEndX - noteW || barLeftX > rightMargin + noteW) {
                        continue
                    }

                    val layouts = renderMeasure(
                        measure = measure,
                        barLeftX = barLeftX,
                        barRightX = barRightX,
                        barAlpha = barAlpha,
                        applyEvalColors = isPlaying
                    )
                    allVisibleLayouts.addAll(layouts)

                    if (mIdx == totalMeasures - 1) {
                        drawLine(
                            color = inkColor.copy(alpha = 0.75f * barAlpha),
                            start = Offset(barRightX - lineGap * 0.35f, staffTopY),
                            end = Offset(barRightX - lineGap * 0.35f, staffBottomY),
                            strokeWidth = strokeW
                        )
                        drawLine(
                            color = inkColor.copy(alpha = 0.92f * barAlpha),
                            start = Offset(barRightX, staffTopY),
                            end = Offset(barRightX, staffBottomY),
                            strokeWidth = strokeW * 2.1f
                        )
                    } else {
                        val nextAlpha = if (mIdx + 1 < totalMeasures) alphaForMeasure(mIdx + 1) else 0f
                        val lineAlpha = (0.72f * maxOf(barAlpha, nextAlpha)).coerceIn(0f, 0.85f)
                        drawLine(
                            color = inkColor.copy(alpha = lineAlpha),
                            start = Offset(barRightX, staffTopY),
                            end = Offset(barRightX, staffBottomY),
                            strokeWidth = strokeW * 1.3f
                        )
                    }

                    if (drawMarkers) {
                        val badgeW = lineGap * 1.25f
                        val badgeH = lineGap * 1.12f
                        val badgeY = (staffTopY - lineGap * 2.15f).coerceAtLeast(4f)
                        barNumberPaint.textSize = (lineGap * 0.88f).coerceAtLeast(15f)

                        if (mIdx == clampedStart) {
                            drawLine(
                                color = loopStartColor,
                                start = Offset(barLeftX + strokeW, staffTopY - lineGap * 0.9f),
                                end = Offset(barLeftX + strokeW, staffBottomY + lineGap * 0.6f),
                                strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f),
                                cap = StrokeCap.Round
                            )
                            drawRoundRect(
                                color = loopStartColor,
                                topLeft = Offset(barLeftX + strokeW, badgeY),
                                size = Size(badgeW, badgeH),
                                cornerRadius = CornerRadius(badgeH * 0.25f, badgeH * 0.25f)
                            )
                            barNumberPaint.color = Color.White.toArgb()
                            barNumberPaint.textAlign = Paint.Align.CENTER
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawText(
                                    "A",
                                    barLeftX + strokeW + badgeW / 2f,
                                    badgeY + badgeH * 0.78f,
                                    barNumberPaint
                                )
                            }
                            barNumberPaint.textAlign = Paint.Align.LEFT
                        }

                        if (mIdx == clampedEnd) {
                            drawLine(
                                color = loopEndColor,
                                start = Offset(barRightX - strokeW, staffTopY - lineGap * 0.9f),
                                end = Offset(barRightX - strokeW, staffBottomY + lineGap * 0.6f),
                                strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f),
                                cap = StrokeCap.Round
                            )
                            val bLeft = (barRightX - strokeW - badgeW).coerceAtLeast(headerEndX)
                            drawRoundRect(
                                color = loopEndColor,
                                topLeft = Offset(bLeft, badgeY),
                                size = Size(badgeW, badgeH),
                                cornerRadius = CornerRadius(badgeH * 0.25f, badgeH * 0.25f)
                            )
                            barNumberPaint.color = Color(0xFF111827).toArgb()
                            barNumberPaint.textAlign = Paint.Align.CENTER
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawText(
                                    "B",
                                    bLeft + badgeW / 2f,
                                    badgeY + badgeH * 0.78f,
                                    barNumberPaint
                                )
                            }
                            barNumberPaint.textAlign = Paint.Align.LEFT
                        }
                    }
                }

                drawPracticeTies(
                    layouts = allVisibleLayouts,
                    isPlaying = isPlaying,
                    headerEndX = headerEndX,
                    alphaForMeasure = ::alphaForMeasure,
                    twoStaves = twoStaves,
                    noteW = noteW,
                    lineGap = lineGap,
                    strokeW = strokeW,
                    inkColor = inkColor,
                    hitColor = hitColor,
                    missedColor = missedColor,
                    noteStates = noteStates,
                    tieRootMap = tieRootMap
                )
            }
        }
    }
}

private fun practiceKeySigAlterMap(fifths: Int): Map<Char, Int> {
    val clamped = fifths.coerceIn(-7, 7)
    val sharpOrder = charArrayOf('F', 'C', 'G', 'D', 'A', 'E', 'B')
    val flatOrder = charArrayOf('B', 'E', 'A', 'D', 'G', 'C', 'F')
    return when {
        clamped > 0 -> sharpOrder.take(clamped).associateWith { 1 }
        clamped < 0 -> flatOrder.take(-clamped).associateWith { -1 }
        else -> emptyMap()
    }
}

private fun DrawScope.drawPracticeKeySignature(
    fifths: Int,
    startX: Float,
    stepX: Float,
    lineGap: Float,
    twoStaves: Boolean,
    yForStaffPos: (Int, Int) -> Float,
    sharpPainter: Painter,
    flatPainter: Painter,
    color: Color
) {
    val clamped = fifths.coerceIn(-7, 7)
    if (clamped > 0) {
        val treblePos = intArrayOf(38, 35, 39, 36, 33, 37, 34)
        val bassPos = intArrayOf(24, 21, 25, 22, 19, 23, 20)
        val ah = lineGap * 2.0f
        val aw = ah * (6f / 19f)
        for (i in 0 until clamped) {
            val sx = startX + i * stepX
            val ty = yForStaffPos(1, treblePos[i])
            translate(left = sx - aw / 2f, top = ty - ah / 2f) {
                with(sharpPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
            if (twoStaves) {
                val by = yForStaffPos(2, bassPos[i])
                translate(left = sx - aw / 2f, top = by - ah / 2f) {
                    with(sharpPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
                }
            }
        }
    } else if (clamped < 0) {
        val treblePos = intArrayOf(34, 37, 33, 36, 32, 35, 31)
        val bassPos = intArrayOf(20, 23, 19, 22, 18, 21, 17)
        val ah = lineGap * 1.9f
        val aw = ah * (6f / 13f)
        for (i in 0 until -clamped) {
            val fx = startX + i * stepX
            val ty = yForStaffPos(1, treblePos[i])
            translate(left = fx - aw / 2f, top = ty - ah * 0.68f) {
                with(flatPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
            if (twoStaves) {
                val by = yForStaffPos(2, bassPos[i])
                translate(left = fx - aw / 2f, top = by - ah * 0.68f) {
                    with(flatPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
                }
            }
        }
    }
}

private fun DrawScope.drawPracticeTimeSignature(
    timeSignature: TimeSignature,
    centerX: Float,
    trebleTopY: Float,
    bassTopY: Float,
    twoStaves: Boolean,
    lineGap: Float,
    paint: Paint,
    color: Color
) {
    paint.textSize = (lineGap * 2.05f).coerceAtLeast(18f)
    paint.color = color.toArgb()
    val fm = paint.fontMetrics
    val vOffset = -(fm.ascent + fm.descent) / 2f

    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        nc.drawText(timeSignature.beats.toString(), centerX, trebleTopY + lineGap * 1.0f + vOffset, paint)
        nc.drawText(timeSignature.beatType.toString(), centerX, trebleTopY + lineGap * 3.0f + vOffset, paint)
        if (twoStaves) {
            nc.drawText(timeSignature.beats.toString(), centerX, bassTopY + lineGap * 1.0f + vOffset, paint)
            nc.drawText(timeSignature.beatType.toString(), centerX, bassTopY + lineGap * 3.0f + vOffset, paint)
        }
    }
}

private fun DrawScope.drawPracticeLedgerLines(
    effectiveStaff: Int,
    twoStaves: Boolean,
    pos: Int,
    centerX: Float,
    noteW: Float,
    strokeW: Float,
    lineColor: Color,
    yForStaffPos: (Int, Int) -> Float
) {
    val ledgerHalfW = noteW * 0.85f
    val useBassFrame = twoStaves && effectiveStaff == 2
    if (useBassFrame) {
        if (pos >= 28) {
            var lp = 28
            while (lp <= pos) {
                val ly = yForStaffPos(2, lp)
                drawLine(
                    color = lineColor,
                    start = Offset(centerX - ledgerHalfW, ly),
                    end = Offset(centerX + ledgerHalfW, ly),
                    strokeWidth = strokeW * 1.15f
                )
                lp += 2
            }
        } else if (pos <= 16) {
            var lp = 16
            while (lp >= pos) {
                val ly = yForStaffPos(2, lp)
                drawLine(
                    color = lineColor,
                    start = Offset(centerX - ledgerHalfW, ly),
                    end = Offset(centerX + ledgerHalfW, ly),
                    strokeWidth = strokeW * 1.15f
                )
                lp -= 2
            }
        }
    } else {
        if (pos >= 40) {
            var lp = 40
            while (lp <= pos) {
                val ly = yForStaffPos(1, lp)
                drawLine(
                    color = lineColor,
                    start = Offset(centerX - ledgerHalfW, ly),
                    end = Offset(centerX + ledgerHalfW, ly),
                    strokeWidth = strokeW * 1.15f
                )
                lp += 2
            }
        } else if (pos <= 28) {
            var lp = 28
            while (lp >= pos) {
                val ly = yForStaffPos(1, lp)
                drawLine(
                    color = lineColor,
                    start = Offset(centerX - ledgerHalfW, ly),
                    end = Offset(centerX + ledgerHalfW, ly),
                    strokeWidth = strokeW * 1.15f
                )
                lp -= 2
            }
        }
    }
}

private fun DrawScope.drawPracticeAccidentalGlyph(
    alter: Int,
    centerX: Float,
    centerY: Float,
    lineGap: Float,
    sharpPainter: Painter,
    flatPainter: Painter,
    naturalPainter: Painter,
    color: Color
) {
    when {
        alter >= 2 -> {
            val ah = lineGap * 2.0f
            val aw = ah * (6f / 19f)
            translate(left = centerX - aw * 1.1f, top = centerY - ah / 2f) {
                with(sharpPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
            translate(left = centerX + aw * 0.05f, top = centerY - ah / 2f) {
                with(sharpPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
        }
        alter == 1 -> {
            val ah = lineGap * 2.15f
            val aw = ah * (6f / 19f)
            translate(left = centerX - aw / 2f, top = centerY - ah / 2f) {
                with(sharpPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
        }
        alter == -1 -> {
            val ah = lineGap * 2.05f
            val aw = ah * (6f / 13f)
            translate(left = centerX - aw / 2f, top = centerY - ah * 0.68f) {
                with(flatPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
        }
        alter <= -2 -> {
            val ah = lineGap * 1.95f
            val aw = ah * (6f / 13f)
            translate(left = centerX - aw * 1.1f, top = centerY - ah * 0.68f) {
                with(flatPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
            translate(left = centerX + aw * 0.05f, top = centerY - ah * 0.68f) {
                with(flatPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
        }
        else -> {
            val ah = lineGap * 2.1f
            val aw = ah * (10f / 38f)
            translate(left = centerX - aw / 2f, top = centerY - ah / 2f) {
                with(naturalPainter) { draw(size = Size(aw, ah), colorFilter = ColorFilter.tint(color)) }
            }
        }
    }
}

private fun practiceBeamCountFor(noteType: NoteDurationType): Int = when (noteType) {
    NoteDurationType.EIGHTH -> 1
    NoteDurationType.SIXTEENTH -> 2
    NoteDurationType.THIRTY_SECOND -> 3
    else -> 0
}

private fun DrawScope.drawPracticeStemsAndBeams(
    measure: ScoreMeasure,
    layouts: List<PracticeNoteLayout>,
    twoStaves: Boolean,
    lineGap: Float,
    noteW: Float,
    strokeW: Float,
    glyphPainters: MusicNoteRestPainters,
    colorForNote: (ScoreNote) -> Color
) {
    if (layouts.isEmpty()) return
    val stemWidth = (strokeW * 1.1f).coerceIn(1.6f, 3.2f)
    val stemLen = lineGap * 3.5f
    val stemOffset = noteW * 0.5f - stemWidth * 0.5f
    val beamThickness = (lineGap * 0.34f).coerceAtLeast(3.0f)
    val beamGap = lineGap * 0.50f
    val beatGroupSpan = if (measure.timeSignature.beats % 3 == 0 && measure.timeSignature.beatType == 8) {
        1.5
    } else {
        1.0
    }

    val byStaffVoice = layouts.groupBy { Pair(it.effectiveStaff, it.note.voice) }
    val restBeatsByStaffVoice = measure.notes
        .filter { it.isRest }
        .groupBy { Pair(if (twoStaves) it.staff else 1, it.voice) }
        .mapValues { (_, list) -> list.map { it.startBeat } }

    for ((svKey, svLayouts) in byStaffVoice) {
        val effStaff = svKey.first
        val middleLinePos = if (twoStaves && effStaff == 2) 22 else 34
        val restBeats = restBeatsByStaffVoice[svKey].orEmpty()

        data class StemAnchor(
            val startBeat: Double,
            val startBeatInMeasure: Double,
            val baseX: Float,
            val notes: List<PracticeNoteLayout>,
            val minY: Float,
            val maxY: Float,
            val avgPos: Double,
            val noteType: NoteDurationType,
            val beamCount: Int
        )

        val anchors = svLayouts
            .groupBy { (it.note.startBeat * 1000).toLong() }
            .values
            .map { chord ->
                val sorted = chord.sortedBy { it.y }
                val firstNote = sorted.first().note
                val minPos = chord.minOf { it.note.staffPosition }
                val maxPos = chord.maxOf { it.note.staffPosition }
                StemAnchor(
                    startBeat = firstNote.startBeat,
                    startBeatInMeasure = firstNote.startBeatInMeasure,
                    baseX = sorted.first().x,
                    notes = sorted,
                    minY = sorted.first().y,
                    maxY = sorted.last().y,
                    avgPos = (minPos + maxPos) / 2.0,
                    noteType = firstNote.noteType,
                    beamCount = practiceBeamCountFor(firstNote.noteType)
                )
            }
            .sortedBy { it.startBeat }

        var i = 0
        while (i < anchors.size) {
            val anchor = anchors[i]
            if (anchor.noteType == NoteDurationType.WHOLE) {
                i++
                continue
            }

            if (anchor.beamCount == 0) {
                val stemUp = anchor.avgPos < middleLinePos
                val stemX = if (stemUp) anchor.baseX + stemOffset else anchor.baseX - stemOffset
                val tipY = if (stemUp) anchor.minY - stemLen else anchor.maxY + stemLen
                val startY = if (stemUp) anchor.maxY - lineGap * 0.16f else anchor.minY + lineGap * 0.16f
                drawLine(
                    color = colorForNote(anchor.notes.first().note),
                    start = Offset(stemX, startY),
                    end = Offset(stemX, tipY),
                    strokeWidth = stemWidth,
                    cap = StrokeCap.Round
                )
                i++
                continue
            }

            val group = mutableListOf(anchor)
            val groupBeatBucket = floor((anchor.startBeatInMeasure + 0.001) / beatGroupSpan).toInt()
            var j = i + 1
            while (j < anchors.size) {
                val cand = anchors[j]
                if (cand.beamCount == 0) break
                val candBucket = floor((cand.startBeatInMeasure + 0.001) / beatGroupSpan).toInt()
                if (candBucket != groupBeatBucket) break
                val prevBeat = group.last().startBeat
                val hasInterveningRest = restBeats.any { rb -> rb > prevBeat + 0.001 && rb < cand.startBeat - 0.001 }
                if (hasInterveningRest) break
                group.add(cand)
                j++
            }

            if (group.size == 1) {
                val stemUp = anchor.avgPos < middleLinePos
                val stemX = if (stemUp) anchor.baseX + stemOffset else anchor.baseX - stemOffset
                val tipY = if (stemUp) anchor.minY - stemLen else anchor.maxY + stemLen
                val extra = if (anchor.beamCount >= 3) {
                    if (stemUp) -lineGap * 0.52f else lineGap * 0.60f
                } else 0f
                val startY = if (stemUp) anchor.maxY - lineGap * 0.16f else anchor.minY + lineGap * 0.16f
                val c = colorForNote(anchor.notes.first().note)
                drawLine(
                    color = c,
                    start = Offset(stemX, startY),
                    end = Offset(stemX, tipY + extra),
                    strokeWidth = stemWidth,
                    cap = StrokeCap.Round
                )
                drawSmuflFlagGlyph(
                    stemX = stemX,
                    tipY = tipY,
                    stemUp = stemUp,
                    flagCount = anchor.beamCount,
                    lineGap = lineGap,
                    stemWidth = stemWidth,
                    painters = glyphPainters,
                    color = c
                )
            } else {
                val groupAvgPos = group.map { it.avgPos }.average()
                val stemUp = groupAvgPos < middleLinePos
                val firstStemX = if (stemUp) group.first().baseX + stemOffset else group.first().baseX - stemOffset
                val lastStemX = if (stemUp) group.last().baseX + stemOffset else group.last().baseX - stemOffset

                val firstRawTip = if (stemUp) group.first().minY - stemLen else group.first().maxY + stemLen
                val lastRawTip = if (stemUp) group.last().minY - stemLen else group.last().maxY + stemLen

                val dx = (lastStemX - firstStemX).coerceAtLeast(1f)
                val clampedDeltaY = (lastRawTip - firstRawTip).coerceIn(-lineGap * 1.4f, lineGap * 1.4f)
                var y0 = firstRawTip
                var y1 = firstRawTip + clampedDeltaY

                val minClearance = lineGap * 2.45f
                for (a in group) {
                    val sx = if (stemUp) a.baseX + stemOffset else a.baseX - stemOffset
                    val t = ((sx - firstStemX) / dx).coerceIn(0f, 1f)
                    val beamYAtNote = y0 + (y1 - y0) * t
                    if (stemUp) {
                        val needed = a.minY - minClearance
                        if (beamYAtNote > needed) {
                            val shift = beamYAtNote - needed
                            y0 -= shift
                            y1 -= shift
                        }
                    } else {
                        val needed = a.maxY + minClearance
                        if (beamYAtNote < needed) {
                            val shift = needed - beamYAtNote
                            y0 += shift
                            y1 += shift
                        }
                    }
                }

                for (a in group) {
                    val sx = if (stemUp) a.baseX + stemOffset else a.baseX - stemOffset
                    val t = ((sx - firstStemX) / dx).coerceIn(0f, 1f)
                    val tipY = y0 + (y1 - y0) * t
                    val startY = if (stemUp) a.maxY - lineGap * 0.16f else a.minY + lineGap * 0.16f
                    drawLine(
                        color = colorForNote(a.notes.first().note),
                        start = Offset(sx, startY),
                        end = Offset(sx, tipY),
                        strokeWidth = stemWidth,
                        cap = StrokeCap.Round
                    )
                }

                val maxBeams = group.maxOf { it.beamCount }
                val dirSign = if (stemUp) 1f else -1f
                val beamColor = colorForNote(group.first().notes.first().note)
                for (level in 0 until maxBeams) {
                    val offsetY = level * beamGap * dirSign
                    if (level == 0) {
                        drawLine(
                            color = beamColor,
                            start = Offset(firstStemX, y0 + offsetY),
                            end = Offset(lastStemX, y1 + offsetY),
                            strokeWidth = beamThickness,
                            cap = StrokeCap.Butt
                        )
                    } else {
                        var idx = 0
                        while (idx < group.size) {
                            if (group[idx].beamCount <= level) {
                                idx++
                                continue
                            }
                            var endRun = idx
                            while (endRun + 1 < group.size && group[endRun + 1].beamCount > level) {
                                endRun++
                            }
                            val sIdx = idx
                            val eIdx = endRun
                            val xStart = if (stemUp) group[sIdx].baseX + stemOffset else group[sIdx].baseX - stemOffset
                            val xEnd = if (sIdx == eIdx) {
                                val stubLen = noteW * 0.85f
                                if (sIdx == 0) xStart + stubLen else xStart - stubLen
                            } else {
                                if (stemUp) group[eIdx].baseX + stemOffset else group[eIdx].baseX - stemOffset
                            }
                            val tStart = ((xStart - firstStemX) / dx).coerceIn(0f, 1f)
                            val tEnd = ((xEnd - firstStemX) / dx).coerceIn(0f, 1f)
                            drawLine(
                                color = colorForNote(group[sIdx].notes.first().note),
                                start = Offset(xStart, y0 + (y1 - y0) * tStart + offsetY),
                                end = Offset(xEnd, y0 + (y1 - y0) * tEnd + offsetY),
                                strokeWidth = beamThickness * 0.88f,
                                cap = StrokeCap.Butt
                            )
                            idx = endRun + 1
                        }
                    }
                }
            }
            i = j
        }
    }
}

private fun DrawScope.drawPracticeTies(
    layouts: List<PracticeNoteLayout>,
    isPlaying: Boolean,
    headerEndX: Float,
    alphaForMeasure: (Int) -> Float,
    twoStaves: Boolean,
    noteW: Float,
    lineGap: Float,
    strokeW: Float,
    inkColor: Color,
    hitColor: Color,
    missedColor: Color,
    noteStates: Map<Int, NoteEvalState>,
    tieRootMap: Map<Int, Int>
) {
    val pendingStarts = mutableMapOf<Pair<Int, Int>, PracticeNoteLayout>()
    val ordered = layouts.sortedBy { it.note.startBeat }

    for (layout in ordered) {
        val n = layout.note
        val key = Pair(layout.effectiveStaff, n.midi)
        if (n.tieStop) {
            val startLayout = pendingStarts.remove(key)
            val evalState = if (isPlaying) {
                resolveNoteEvalState(n, noteStates, tieRootMap)
            } else {
                NoteEvalState.PENDING
            }
            val endAlpha = alphaForMeasure(n.measureIndex)
            val tieAlpha = if (startLayout != null) {
                maxOf(alphaForMeasure(startLayout.note.measureIndex), endAlpha)
            } else {
                endAlpha
            }
            val tieColor = when (evalState) {
                NoteEvalState.HIT -> hitColor.copy(alpha = tieAlpha)
                NoteEvalState.MISSED -> missedColor.copy(alpha = tieAlpha)
                NoteEvalState.PENDING -> inkColor.copy(alpha = (0.85f * tieAlpha).coerceIn(0f, 1f))
            }
            val endX = layout.noteX - noteW * 0.35f
            val above = if (startLayout != null) {
                val sNote = startLayout.note
                val middleLine = if (twoStaves && startLayout.effectiveStaff == 2) 22 else 34
                if (sNote.noteType == NoteDurationType.WHOLE) {
                    sNote.staffPosition >= middleLine
                } else {
                    !startLayout.stemUp
                }
            } else {
                val middleLine = if (twoStaves && layout.effectiveStaff == 2) 22 else 34
                if (n.noteType == NoteDurationType.WHOLE) {
                    n.staffPosition >= middleLine
                } else {
                    !layout.stemUp
                }
            }

            if (startLayout != null && (startLayout.noteX + noteW * 0.35f) >= headerEndX - noteW * 0.2f) {
                drawPracticeTieArc(
                    startX = startLayout.noteX + noteW * 0.35f,
                    startY = startLayout.y,
                    endX = endX,
                    endY = layout.y,
                    above = above,
                    lineGap = lineGap,
                    strokeW = strokeW,
                    color = tieColor
                )
            } else if (endX > headerEndX + lineGap * 0.15f) {
                val stubStartX = maxOf(headerEndX + lineGap * 0.08f, endX - lineGap * 1.25f)
                drawIncomingTieStub(
                    startX = stubStartX,
                    endX = endX,
                    noteY = layout.y,
                    above = above,
                    lineGap = lineGap,
                    strokeW = strokeW,
                    color = tieColor
                )
            }
        }
        if (n.tieStart) {
            pendingStarts[key] = layout
        }
    }
}

private fun DrawScope.drawPracticeTieArc(
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    above: Boolean,
    lineGap: Float,
    strokeW: Float,
    color: Color
) {
    val span = (endX - startX).coerceAtLeast(lineGap * 0.8f)
    val dir = if (above) -1f else 1f
    val lift = (span * 0.22f).coerceIn(lineGap * 0.65f, lineGap * 1.6f) * dir
    val yOffset = lineGap * 0.45f * dir
    val midX = (startX + endX) / 2f
    val midY = (startY + endY) / 2f + yOffset

    val path = Path().apply {
        moveTo(startX, startY + yOffset)
        quadraticTo(midX, midY + lift, endX, endY + yOffset)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = (strokeW * 1.3f).coerceAtLeast(2.0f), cap = StrokeCap.Round)
    )
}
