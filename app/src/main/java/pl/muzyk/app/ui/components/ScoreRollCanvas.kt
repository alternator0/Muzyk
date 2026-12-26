package pl.muzyk.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import kotlin.math.floor

private data class RollNoteLayout(
    val note: ScoreNote,
    val effectiveStaff: Int,
    val x: Float,
    val y: Float,
    val noteX: Float,
    val stemUp: Boolean,
    val displayedAlter: Int?,
    val accidentalCol: Int
)

private data class RollTiePair(
    val startNote: ScoreNote?,
    val endNote: ScoreNote,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val above: Boolean,
    val isIncomingStub: Boolean = false
)

/**
 * Smooth 60 FPS scrolling sheet-music roll shared by Tryb Normalny and Odsłuch.
 * Supports 1-staff (Treble) and 2-staff (Grand Staff) scores, fixed left clef/key/time header
 * with clipped scrolling notation, green/neutral-gray post-playhead feedback, A-B range shading,
 * and horizontal scrubbing when paused.
 */
@Composable
fun ScoreRollCanvas(
    score: ParsedScore,
    currentBeatProvider: () -> Double,
    isPlaying: Boolean,
    previewBeat: Double = 0.0,
    noteStates: Map<Int, NoteEvalState> = emptyMap(),
    handSelection: HandSelection = HandSelection.BOTH,
    startMeasureIndex: Int = 0,
    endMeasureIndex: Int = (score.measures.size - 1).coerceAtLeast(0),
    showLoopMarkers: Boolean = false,
    onScrubBeat: ((Double) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val inkColor = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val playheadColor = MaterialTheme.colorScheme.primary
    val loopEndColor = Color(0xFFF59E0B)
    val hitColor = if (isDark) Color(0xFF22C55E) else Color(0xFF16A34A)
    val missedColor = Color(0xFF94A3B8).copy(alpha = 0.65f)
    val tieRootMap = remember(score.songId) { buildTieChainRootMap(score) }

    val treblePainter = painterResource(R.drawable.ic_music_treble_clef)
    val bassPainter = painterResource(R.drawable.ic_music_bass_clef)
    val glyphPainters = rememberMusicNoteRestPainters()
    val sharpPainter = painterResource(R.drawable.ic_music_sharp)
    val flatPainter = painterResource(R.drawable.ic_music_flat)
    val naturalPainter = painterResource(R.drawable.ic_music_natural)

    // 60 FPS frame ticker read only inside Canvas draw scope so parent screens don't recompose.
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                withFrameNanos { nanos ->
                    frameNanos = nanos
                }
            }
        }
    }

    val latestBeatProvider by rememberUpdatedState(currentBeatProvider)
    val latestPreviewBeat by rememberUpdatedState(previewBeat)
    val latestOnScrubBeat by rememberUpdatedState(onScrubBeat)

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
                .pointerInput(score, isPlaying, onScrubBeat) {
                    if (isPlaying || latestOnScrubBeat == null || score.measures.isEmpty()) {
                        return@pointerInput
                    }
                    var dragStartBeat = 0.0
                    var cumulativeDragPx = 0f
                    var draggingStrip = false

                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragStartBeat = latestPreviewBeat
                            cumulativeDragPx = 0f
                            draggingStrip = offset.y >= size.height * 0.84f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (score.measures.isEmpty()) return@detectHorizontalDragGestures

                            val h = size.height.toFloat()
                            val w = size.width.toFloat()
                            val twoStavesDrag = score.hasTwoHands
                            val minLineGapDrag = (if (twoStavesDrag) 8.dp else 10.dp).toPx()
                            val maxLineGapDrag = (if (twoStavesDrag) 15.dp else 18.dp).toPx()
                            val heightLimitedDrag = if (twoStavesDrag) h / 16.5f else h / 10.5f
                            val lineGap = heightLimitedDrag.coerceIn(minLineGapDrag, maxLineGapDrag)
                            val pixelsPerBeat = maxOf(lineGap * 4.4f, 44.dp.toPx())

                            val targetBeat: Double = if (draggingStrip) {
                                val leftPad = w * 0.06f
                                val rightPad = w * 0.94f
                                val frac = ((change.position.x - leftPad) / (rightPad - leftPad).coerceAtLeast(1f))
                                    .coerceIn(0f, 1f)
                                frac * score.totalBeats
                            } else {
                                cumulativeDragPx += dragAmount
                                (dragStartBeat - cumulativeDragPx / pixelsPerBeat)
                                    .coerceIn(0.0, score.totalBeats)
                            }

                            latestOnScrubBeat?.invoke(targetBeat)
                        }
                    )
                }
        ) {
            if (isPlaying) {
                @Suppress("UNUSED_EXPRESSION")
                frameNanos
            }
            val activeBeat = if (isPlaying) latestBeatProvider() else previewBeat

            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val twoStaves = score.hasTwoHands
            val minLineGap = (if (twoStaves) 8.dp else 10.dp).toPx()
            val maxLineGap = (if (twoStaves) 15.dp else 18.dp).toPx()
            val heightLimited = if (twoStaves) h / 16.5f else h / 10.5f
            val lineGap = heightLimited.coerceIn(minLineGap, maxLineGap)
            val halfStep = lineGap / 2f
            val strokeW = (lineGap * 0.095f).coerceIn(1.5f, 3.6f)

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

            val leftMargin = (w * 0.02f).coerceAtLeast(10f)
            val rightMargin = (w - leftMargin).coerceAtLeast(leftMargin + 40f)

            // --- Fixed Left Header (Clef + Key Signature + Time Signature) ---
            val trebleH = lineGap * 6.5f
            val trebleW = trebleH * (15.186f / 40.768f)
            val bassH = lineGap * 3.5f
            val bassW = bassH * (18f / 20f)
            val clefX = leftMargin + lineGap * 0.55f
            val clefMaxW = if (twoStaves) maxOf(trebleW, bassW) else trebleW

            val clampedFifths = score.initialFifths.coerceIn(-7, 7)
            val absFifths = abs(clampedFifths)
            val keySigStartX = clefX + clefMaxW + lineGap * 0.55f
            val keySigStepX = lineGap * 0.58f
            val keySigEndX = if (absFifths > 0) {
                keySigStartX + absFifths * keySigStepX + lineGap * 0.35f
            } else {
                keySigStartX
            }

            val timeSigW = lineGap * 1.45f
            val timeSigX = keySigEndX + timeSigW * 0.5f
            val headerEndX = (keySigEndX + timeSigW + lineGap * 0.6f).coerceAtMost(w * 0.40f)
            val playheadX = maxOf(w * 0.28f, headerEndX + lineGap * 1.6f).coerceAtMost(w * 0.58f)
            val pixelsPerBeat = maxOf(lineGap * 4.4f, 44.dp.toPx())

            // Draw staff lines full-width
            for (i in 0..4) {
                val y = trebleTopY + i * lineGap
                drawLine(
                    color = inkColor.copy(alpha = 0.74f),
                    start = Offset(leftMargin, y),
                    end = Offset(rightMargin, y),
                    strokeWidth = strokeW
                )
            }
            if (twoStaves) {
                for (i in 0..4) {
                    val y = bassTopY + i * lineGap
                    drawLine(
                        color = inkColor.copy(alpha = 0.74f),
                        start = Offset(leftMargin, y),
                        end = Offset(rightMargin, y),
                        strokeWidth = strokeW
                    )
                }
            }

            val staffTopY = trebleTopY
            val staffBottomY = if (twoStaves) bassTopY + 4 * lineGap else trebleTopY + 4 * lineGap

            // Left grand-staff connecting barline
            drawLine(
                color = inkColor,
                start = Offset(leftMargin, staffTopY),
                end = Offset(leftMargin, staffBottomY),
                strokeWidth = strokeW * 1.8f,
                cap = StrokeCap.Round
            )

            // Subtle header background & divider so fixed clefs stay crisp
            drawLine(
                color = inkColor.copy(alpha = 0.16f),
                start = Offset(headerEndX, staffTopY - lineGap * 0.4f),
                end = Offset(headerEndX, staffBottomY + lineGap * 0.4f),
                strokeWidth = strokeW
            )

            // Fixed Clefs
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

            // Fixed Key Signature
            drawRollKeySignature(
                fifths = clampedFifths,
                startX = keySigStartX,
                stepX = keySigStepX,
                lineGap = lineGap,
                twoStaves = twoStaves,
                yForStaffPos = ::yForStaffPos,
                sharpPainter = sharpPainter,
                flatPainter = flatPainter,
                color = inkColor
            )

            // Fixed Time Signature
            drawRollTimeSignature(
                timeSignature = score.initialTimeSignature,
                centerX = timeSigX,
                trebleTopY = trebleTopY,
                bassTopY = bassTopY,
                twoStaves = twoStaves,
                lineGap = lineGap,
                paint = timeSigPaint,
                color = inkColor
            )

            // --- Clipped Scrolling Notation Region [headerEndX .. w] ---
            val measures = score.measures
            val totalMeasures = measures.size
            val clampedStart = if (totalMeasures > 0) startMeasureIndex.coerceIn(0, totalMeasures - 1) else 0
            val clampedEnd = if (totalMeasures > 0) endMeasureIndex.coerceIn(clampedStart, totalMeasures - 1) else 0

            clipRect(left = headerEndX, top = 0f, right = w, bottom = h) {
                if (measures.isNotEmpty()) {
                    // A-B Range shading
                    val rangeStartMeasure = measures[clampedStart]
                    val rangeEndMeasure = measures[clampedEnd]
                    val rangeStartX = playheadX + ((rangeStartMeasure.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                    val rangeEndX = playheadX + ((rangeEndMeasure.startBeat + rangeEndMeasure.durationBeats - activeBeat) * pixelsPerBeat).toFloat()

                    val clampedRangeLeft = rangeStartX.coerceIn(headerEndX, w)
                    val clampedRangeRight = rangeEndX.coerceIn(headerEndX, w)
                    if (clampedRangeRight > clampedRangeLeft) {
                        drawRect(
                            color = playheadColor.copy(alpha = 0.06f),
                            topLeft = Offset(clampedRangeLeft, staffTopY - lineGap * 0.6f),
                            size = Size(clampedRangeRight - clampedRangeLeft, (staffBottomY - staffTopY) + lineGap * 1.2f)
                        )
                    }
                    // Subtle shading outside active range when partial loop is selected
                    val isPartialRange = clampedStart > 0 || clampedEnd < totalMeasures - 1
                    if (isPartialRange) {
                        if (clampedRangeLeft > headerEndX) {
                            drawRect(
                                color = inkColor.copy(alpha = 0.05f),
                                topLeft = Offset(headerEndX, staffTopY - lineGap * 0.6f),
                                size = Size(clampedRangeLeft - headerEndX, (staffBottomY - staffTopY) + lineGap * 1.2f)
                            )
                        }
                        if (clampedRangeRight < w) {
                            drawRect(
                                color = inkColor.copy(alpha = 0.05f),
                                topLeft = Offset(clampedRangeRight, staffTopY - lineGap * 0.6f),
                                size = Size(w - clampedRangeRight, (staffBottomY - staffTopY) + lineGap * 1.2f)
                            )
                        }
                    }

                    // Crisp A (start) and B (end/cut) markers inside scrolling region
                    if (isPartialRange || showLoopMarkers) {
                        val badgeW = lineGap * 1.3f
                        val badgeH = lineGap * 1.15f
                        val badgeY = (staffTopY - lineGap * 2.1f).coerceAtLeast(4f)
                        barNumberPaint.textSize = (lineGap * 0.90f).coerceAtLeast(15f)

                        if (rangeStartX in headerEndX..w) {
                            drawLine(
                                color = playheadColor,
                                start = Offset(rangeStartX, staffTopY - lineGap * 0.9f),
                                end = Offset(rangeStartX, staffBottomY + lineGap * 0.6f),
                                strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f),
                                cap = StrokeCap.Round
                            )
                            drawRoundRect(
                                color = playheadColor,
                                topLeft = Offset(rangeStartX, badgeY),
                                size = Size(badgeW, badgeH),
                                cornerRadius = CornerRadius(badgeH * 0.25f, badgeH * 0.25f)
                            )
                            barNumberPaint.color = Color.White.toArgb()
                            barNumberPaint.textAlign = Paint.Align.CENTER
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawText(
                                    "A",
                                    rangeStartX + badgeW / 2f,
                                    badgeY + badgeH * 0.78f,
                                    barNumberPaint
                                )
                            }
                            barNumberPaint.textAlign = Paint.Align.LEFT
                        }

                        if (rangeEndX in headerEndX..w) {
                            drawLine(
                                color = loopEndColor,
                                start = Offset(rangeEndX, staffTopY - lineGap * 0.9f),
                                end = Offset(rangeEndX, staffBottomY + lineGap * 0.6f),
                                strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f),
                                cap = StrokeCap.Round
                            )
                            val bLeft = (rangeEndX - badgeW).coerceAtLeast(headerEndX)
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

                    // Determine visible measure window (plus 1-measure buffer for cross-boundary ties)
                    val minVisibleBeat = activeBeat - ((playheadX - headerEndX + 260f) / pixelsPerBeat)
                    val maxVisibleBeat = activeBeat + ((w - playheadX + 260f) / pixelsPerBeat)
                    val firstVisibleIdx = measures.indexOfFirst { it.startBeat + it.durationBeats >= minVisibleBeat }
                    val lastVisibleIdx = measures.indexOfLast { it.startBeat <= maxVisibleBeat }

                    val noteW = lineGap * SMUF_NOTEHEAD_W_RATIO

                    // Track ties across visible (and adjacent) measures
                    val activeTieStarts = mutableMapOf<Pair<Int, Int>, Pair<ScoreNote, Pair<Float, Float>>>()
                    val tiePairs = mutableListOf<RollTiePair>()

                    // Seed tie starts from the measure immediately before the visible window
                    if (firstVisibleIdx > 0) {
                        val prevM = measures[firstVisibleIdx - 1]
                        for (pn in prevM.notes) {
                            if (!pn.isRest && pn.tieStart) {
                                val effStaff = if (twoStaves) pn.staff else 1
                                val px = playheadX + ((pn.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                                val py = yForStaffPos(effStaff, pn.staffPosition)
                                activeTieStarts[Pair(effStaff, pn.midi)] = Pair(pn, Pair(px, py))
                            }
                        }
                    }

                    barNumberPaint.textSize = (lineGap * 0.95f).coerceAtLeast(16f)
                    barNumberPaint.color = inkColor.copy(alpha = 0.58f).toArgb()

                    for (m in measures) {
                        val mStartBeat = m.startBeat
                        val mEndBeat = m.startBeat + m.durationBeats
                        if (mEndBeat < minVisibleBeat || mStartBeat > maxVisibleBeat) continue

                        val mStartX = playheadX + ((mStartBeat - activeBeat) * pixelsPerBeat).toFloat()
                        val mEndX = playheadX + ((mEndBeat - activeBeat) * pixelsPerBeat).toFloat()
                        val inActiveRange = m.index in clampedStart..clampedEnd
                        val barAlpha = if (inActiveRange) 1f else 0.42f

                        // Measure opening barline (for m.index > 0) and bar number
                        if (m.index > 0) {
                            drawLine(
                                color = inkColor.copy(alpha = 0.52f * barAlpha),
                                start = Offset(mStartX, staffTopY),
                                end = Offset(mStartX, staffBottomY),
                                strokeWidth = strokeW * 1.05f
                            )
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(
                                m.displayNumber.toString(),
                                mStartX + lineGap * 0.35f,
                                staffTopY - lineGap * 0.65f,
                                barNumberPaint
                            )
                        }

                        // Final double barline at end of song
                        if (m.index == totalMeasures - 1) {
                            drawLine(
                                color = inkColor.copy(alpha = 0.7f * barAlpha),
                                start = Offset(mEndX - lineGap * 0.35f, staffTopY),
                                end = Offset(mEndX - lineGap * 0.35f, staffBottomY),
                                strokeWidth = strokeW
                            )
                            drawLine(
                                color = inkColor.copy(alpha = 0.9f * barAlpha),
                                start = Offset(mEndX, staffTopY),
                                end = Offset(mEndX, staffBottomY),
                                strokeWidth = strokeW * 2.1f
                            )
                        }

                        // Measure key signature accidental defaults
                        val keySigAlters = keySigAlterMap(m.fifths)
                        val measureAccMemory = mutableMapOf<Pair<Int, Int>, Int>()

                        // Separate notes & rests
                        val orderedEvents = m.notes.sortedWith(
                            compareBy<ScoreNote> { it.startBeat }
                                .thenBy { if (twoStaves) it.staff else 1 }
                                .thenBy { it.staffPosition }
                        )

                        // Compute horizontal chord-second offsets & accidentals per (staff, startBeat)
                        val layouts = mutableListOf<RollNoteLayout>()
                        val chordGroups = orderedEvents
                            .filter { !it.isRest }
                            .groupBy { event ->
                                val effStaff = if (twoStaves) event.staff else 1
                                Triple(effStaff, event.voice, (event.startBeat * 1000).toLong())
                            }

                        // Precompute chord second offsets & accidental columns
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
                            val avgPos = (minPos + maxPos) / 2.0
                            val chordStemUp = avgPos < middleLine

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
                                val activeAlter = measureAccMemory[memKey] ?: (keySigAlters[n.step] ?: 0)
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

                        // Build RollNoteLayout list for pitched notes
                        for (n in orderedEvents) {
                            if (n.isRest) continue
                            val effStaff = if (twoStaves) n.staff else 1
                            val baseX = playheadX + ((n.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                            val stemUp = chordStemUpMap[n.id] ?: (n.staffPosition < if (twoStaves && effStaff == 2) 22 else 34)
                            val secondShift = if (secondOffsetMap[n.id] == true) {
                                if (stemUp) noteW * 0.94f else -noteW * 0.94f
                            } else 0f
                            val noteX = baseX + secondShift
                            val noteY = yForStaffPos(effStaff, n.staffPosition)

                            layouts.add(
                                RollNoteLayout(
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

                            // Tie matching (including incoming stub when start note is off-screen/missing)
                            val tieKey = Pair(effStaff, n.midi)
                            if (n.tieStop) {
                                val startEntry = activeTieStarts.remove(tieKey)
                                val middleLine = if (twoStaves && effStaff == 2) 22 else 34
                                if (startEntry != null) {
                                    val (sNote, sCoords) = startEntry
                                    val curveAbove = if (sNote.noteType == NoteDurationType.WHOLE) {
                                        sNote.staffPosition >= middleLine
                                    } else {
                                        !stemUp
                                    }
                                    tiePairs.add(
                                        RollTiePair(
                                            startNote = sNote,
                                            endNote = n,
                                            startX = sCoords.first,
                                            startY = sCoords.second,
                                            endX = noteX,
                                            endY = noteY,
                                            above = curveAbove,
                                            isIncomingStub = false
                                        )
                                    )
                                } else {
                                    val curveAbove = if (n.noteType == NoteDurationType.WHOLE) {
                                        n.staffPosition >= middleLine
                                    } else {
                                        !stemUp
                                    }
                                    tiePairs.add(
                                        RollTiePair(
                                            startNote = null,
                                            endNote = n,
                                            startX = headerEndX,
                                            startY = noteY,
                                            endX = noteX,
                                            endY = noteY,
                                            above = curveAbove,
                                            isIncomingStub = true
                                        )
                                    )
                                }
                            }
                            if (n.tieStart) {
                                activeTieStarts[tieKey] = Pair(n, Pair(noteX, noteY))
                            }
                        }

                        // Helper to resolve note color (ZERO hints before playhead!)
                        fun colorForEvent(n: ScoreNote): Color {
                            val evalState = resolveNoteEvalState(n, noteStates, tieRootMap)
                            val base = when (evalState) {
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
                            return base.copy(alpha = base.alpha * barAlpha)
                        }

                        // 1) Draw rests in this measure
                        for (r in orderedEvents) {
                            if (!r.isRest) continue
                            val effStaff = if (twoStaves) r.staff else 1
                            val rx = playheadX + ((r.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                            val restAlpha = if (!r.matchesHand(handSelection, score.hasTwoHands) && twoStaves && handSelection != HandSelection.BOTH) {
                                0.35f * barAlpha
                            } else {
                                0.85f * barAlpha
                            }
                            val restColor = inkColor.copy(alpha = restAlpha)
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
                                color = restColor
                            )
                        }

                        // 2) Draw ledger lines, noteheads, accidentals, and dots
                        for (layout in layouts) {
                            val n = layout.note
                            val color = colorForEvent(n)

                            // Staff-frame-aware ledger lines
                            drawStaffLedgerLines(
                                effectiveStaff = layout.effectiveStaff,
                                twoStaves = twoStaves,
                                pos = n.staffPosition,
                                centerX = layout.noteX,
                                noteW = noteW,
                                strokeW = strokeW,
                                lineColor = inkColor.copy(alpha = 0.78f * barAlpha),
                                yForStaffPos = ::yForStaffPos
                            )

                            // Accidental
                            val acc = layout.displayedAlter
                            if (acc != null) {
                                val accX = layout.x - noteW * 1.15f - layout.accidentalCol * (lineGap * 0.82f)
                                drawAccidentalGlyph(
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

                            // Notehead
                            drawSmuflNoteheadGlyph(
                                noteType = n.noteType,
                                centerX = layout.noteX,
                                centerY = layout.y,
                                lineGap = lineGap,
                                painters = glyphPainters,
                                color = color
                            )

                            // Augmentation dot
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

                        // 3) Draw stems, beams & flags grouped by (effectiveStaff, voice)
                        drawMeasureStemsAndBeams(
                            measure = m,
                            layouts = layouts,
                            twoStaves = twoStaves,
                            lineGap = lineGap,
                            noteW = noteW,
                            strokeW = strokeW,
                            glyphPainters = glyphPainters,
                            colorForNote = ::colorForEvent
                        )
                    }

                    // Resolve ties crossing the right viewport edge into the next measure
                    if (activeTieStarts.isNotEmpty() && lastVisibleIdx in 0 until totalMeasures - 1) {
                        val nextM = measures[lastVisibleIdx + 1]
                        for (nn in nextM.notes) {
                            if (!nn.isRest && nn.tieStop) {
                                val effStaff = if (twoStaves) nn.staff else 1
                                val startEntry = activeTieStarts.remove(Pair(effStaff, nn.midi))
                                if (startEntry != null) {
                                    val (sNote, sCoords) = startEntry
                                    val nx = playheadX + ((nn.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                                    val ny = yForStaffPos(effStaff, nn.staffPosition)
                                    val middleLine = if (twoStaves && effStaff == 2) 22 else 34
                                    val curveAbove = sNote.staffPosition >= middleLine
                                    tiePairs.add(
                                        RollTiePair(
                                            startNote = sNote,
                                            endNote = nn,
                                            startX = sCoords.first,
                                            startY = sCoords.second,
                                            endX = nx,
                                            endY = ny,
                                            above = curveAbove
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // 4) Draw ties (full arcs + incoming stubs when start note scrolled off-screen)
                    for (tie in tiePairs) {
                        val evalState = resolveNoteEvalState(tie.endNote, noteStates, tieRootMap)
                        val tieColor = when (evalState) {
                            NoteEvalState.HIT -> hitColor
                            NoteEvalState.MISSED -> missedColor
                            NoteEvalState.PENDING -> inkColor.copy(alpha = 0.82f)
                        }
                        val rawStartX = tie.startX + noteW * 0.35f
                        val endX = tie.endX - noteW * 0.35f
                        if (tie.isIncomingStub || rawStartX < headerEndX) {
                            if (endX > headerEndX + lineGap * 0.2f) {
                                val stubStartX = maxOf(headerEndX + lineGap * 0.08f, endX - lineGap * 1.25f)
                                drawIncomingTieStub(
                                    startX = stubStartX,
                                    endX = endX,
                                    noteY = tie.endY,
                                    above = tie.above,
                                    lineGap = lineGap,
                                    strokeW = strokeW,
                                    color = tieColor
                                )
                            }
                        } else {
                            drawTieArc(
                                startX = rawStartX,
                                startY = tie.startY,
                                endX = endX,
                                endY = tie.endY,
                                above = tie.above,
                                lineGap = lineGap,
                                strokeW = strokeW,
                                color = tieColor
                            )
                        }
                    }
                }

                // Bottom A-B range & progress indicator strip
                if (totalMeasures > 0) {
                    val stripHeight = (h * 0.032f).coerceIn(4f, 9f)
                    val stripY = h - stripHeight - 4f
                    val stripLeft = headerEndX + lineGap * 0.4f
                    val stripRight = rightMargin
                    val stripW = (stripRight - stripLeft).coerceAtLeast(10f)
                    val totalBeatsSafe = score.totalBeats.coerceAtLeast(1.0)

                    drawRoundRect(
                        color = inkColor.copy(alpha = 0.12f),
                        topLeft = Offset(stripLeft, stripY),
                        size = Size(stripW, stripHeight),
                        cornerRadius = CornerRadius(stripHeight / 2f, stripHeight / 2f)
                    )

                    val aBeat = measures[clampedStart].startBeat
                    val bBeat = measures[clampedEnd].let { it.startBeat + it.durationBeats }
                    val aX = stripLeft + ((aBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    val bX = stripLeft + ((bBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    drawRoundRect(
                        color = playheadColor.copy(alpha = 0.38f),
                        topLeft = Offset(aX, stripY),
                        size = Size((bX - aX).coerceAtLeast(4f), stripHeight),
                        cornerRadius = CornerRadius(stripHeight / 2f, stripHeight / 2f)
                    )

                    val curX = stripLeft + ((activeBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    drawCircle(
                        color = playheadColor,
                        radius = stripHeight * 0.85f,
                        center = Offset(curX, stripY + stripHeight / 2f)
                    )
                }
            }

            // --- Fixed Vertical Playhead ---
            val playheadTop = staffTopY - lineGap * 0.9f
            val playheadBottom = staffBottomY + lineGap * 0.9f
            drawLine(
                color = playheadColor.copy(alpha = 0.88f),
                start = Offset(playheadX, playheadTop),
                end = Offset(playheadX, playheadBottom),
                strokeWidth = (strokeW * 1.65f).coerceIn(2.5f, 5f),
                cap = StrokeCap.Round
            )
            // Small top triangle indicator on playhead
            val markerSize = lineGap * 0.45f
            val markerPath = Path().apply {
                moveTo(playheadX - markerSize, playheadTop - markerSize * 0.4f)
                lineTo(playheadX + markerSize, playheadTop - markerSize * 0.4f)
                lineTo(playheadX, playheadTop + markerSize * 0.7f)
                close()
            }
            drawPath(path = markerPath, color = playheadColor)
        }
    }
}

private fun keySigAlterMap(fifths: Int): Map<Char, Int> {
    val clamped = fifths.coerceIn(-7, 7)
    val sharpOrder = charArrayOf('F', 'C', 'G', 'D', 'A', 'E', 'B')
    val flatOrder = charArrayOf('B', 'E', 'A', 'D', 'G', 'C', 'F')
    return when {
        clamped > 0 -> sharpOrder.take(clamped).associateWith { 1 }
        clamped < 0 -> flatOrder.take(-clamped).associateWith { -1 }
        else -> emptyMap()
    }
}

private fun DrawScope.drawRollKeySignature(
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

private fun DrawScope.drawRollTimeSignature(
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

private fun DrawScope.drawStaffLedgerLines(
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

private fun DrawScope.drawAccidentalGlyph(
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

private fun beamCountFor(noteType: NoteDurationType): Int = when (noteType) {
    NoteDurationType.EIGHTH -> 1
    NoteDurationType.SIXTEENTH -> 2
    NoteDurationType.THIRTY_SECOND -> 3
    else -> 0
}

private fun DrawScope.drawMeasureStemsAndBeams(
    measure: ScoreMeasure,
    layouts: List<RollNoteLayout>,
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

    // Group layouts by (effectiveStaff, voice)
    val byStaffVoice = layouts.groupBy { Pair(it.effectiveStaff, it.note.voice) }
    val restBeatsByStaffVoice = measure.notes
        .filter { it.isRest }
        .groupBy { Pair(if (twoStaves) it.staff else 1, it.voice) }
        .mapValues { (_, list) -> list.map { it.startBeat } }

    for ((svKey, svLayouts) in byStaffVoice) {
        val effStaff = svKey.first
        val middleLinePos = if (twoStaves && effStaff == 2) 22 else 34
        val restBeats = restBeatsByStaffVoice[svKey].orEmpty()

        // Collapse chords at the same startBeat into single stem anchors
        data class StemAnchor(
            val startBeat: Double,
            val startBeatInMeasure: Double,
            val baseX: Float,
            val notes: List<RollNoteLayout>,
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
                val sorted = chord.sortedBy { it.y } // top-most Y first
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
                    beamCount = beamCountFor(firstNote.noteType)
                )
            }
            .sortedBy { it.startBeat }

        // Split anchors into beamable groups (same beat group, no intervening rests, beamCount > 0)
        var i = 0
        while (i < anchors.size) {
            val anchor = anchors[i]
            if (anchor.noteType == NoteDurationType.WHOLE) {
                i++
                continue
            }

            if (anchor.beamCount == 0) {
                // Single quarter or half note stem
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

            // Gather consecutive beamable anchors in same beat group with no rest in between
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
                // Isolated eighth/sixteenth/32nd note -> draw stem + Bravura SMuFL flag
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
                // Beamed group (>= 2 notes)
                val groupAvgPos = group.map { it.avgPos }.average()
                val stemUp = groupAvgPos < middleLinePos
                val firstStemX = if (stemUp) group.first().baseX + stemOffset else group.first().baseX - stemOffset
                val lastStemX = if (stemUp) group.last().baseX + stemOffset else group.last().baseX - stemOffset

                val firstRawTip = if (stemUp) group.first().minY - stemLen else group.first().maxY + stemLen
                val lastRawTip = if (stemUp) group.last().minY - stemLen else group.last().maxY + stemLen

                // Limit slope so beams look natural
                val dx = (lastStemX - firstStemX).coerceAtLeast(1f)
                val clampedDeltaY = (lastRawTip - firstRawTip).coerceIn(-lineGap * 1.4f, lineGap * 1.4f)
                var y0 = firstRawTip
                var y1 = firstRawTip + clampedDeltaY

                // Ensure every note in the beam group has at least 2.4 * lineGap stem clearance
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

                // Draw each stem in group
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

                // Draw primary beam & secondary/tertiary sub-beams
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
                        // Draw contiguous runs or partial stubs for notes with beamCount > level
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
                                // Stub toward neighbor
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

private fun DrawScope.drawTieArc(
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
