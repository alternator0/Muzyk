package pl.muzyk.app.ui.components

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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val textMeasurer = rememberTextMeasurer()

    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                withFrameNanos { nanos -> frameNanos = nanos }
            }
        }
    }

    val latestBeatProvider by rememberUpdatedState(currentBeatProvider)
    val latestPreviewBeat by rememberUpdatedState(previewBeat)
    val latestOnScrubBeat by rememberUpdatedState(onScrubBeat)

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
                    if (isPlaying || latestOnScrubBeat == null || score.measures.isEmpty()) return@pointerInput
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
                            val h = size.height.toFloat()
                            val w = size.width.toFloat()
                            val twoStavesDrag = score.hasTwoHands
                            val minLG = (if (twoStavesDrag) 8.dp else 10.dp).toPx()
                            val maxLG = (if (twoStavesDrag) 15.dp else 18.dp).toPx()
                            val lineGap = (if (twoStavesDrag) h / 16.5f else h / 10.5f).coerceIn(minLG, maxLG)
                            val pixelsPerBeat = maxOf(lineGap * 4.4f, 44.dp.toPx())

                            val targetBeat: Double = if (draggingStrip) {
                                val leftPad = w * 0.06f
                                val rightPad = w * 0.94f
                                val frac = ((change.position.x - leftPad) / (rightPad - leftPad).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                frac * score.totalBeats
                            } else {
                                cumulativeDragPx += dragAmount
                                (dragStartBeat - cumulativeDragPx / pixelsPerBeat).coerceIn(0.0, score.totalBeats)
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
            val minLG = (if (twoStaves) 8.dp else 10.dp).toPx()
            val maxLG = (if (twoStaves) 15.dp else 18.dp).toPx()
            val lineGap = (if (twoStaves) h / 16.5f else h / 10.5f).coerceIn(minLG, maxLG)
            val halfStep = lineGap / 2f
            val strokeW = (lineGap * 0.095f).coerceIn(1.5f, 3.6f)

            val trebleTopPos = 38
            val bassTopPos = 26
            val systemSpan = if (twoStaves) lineGap * 10.8f else lineGap * 4.0f
            val trebleTopY = ((h - systemSpan) / 2f).coerceAtLeast(lineGap * 2.2f)
            val bassTopY = trebleTopY + lineGap * 6.8f

            fun yForStaffPos(staff: Int, pos: Int): Float =
                if (twoStaves && staff == 2) bassTopY + (bassTopPos - pos) * halfStep
                else trebleTopY + (trebleTopPos - pos) * halfStep

            val leftMargin = (w * 0.02f).coerceAtLeast(10f)
            val rightMargin = (w - leftMargin).coerceAtLeast(leftMargin + 40f)
            val staffTopY = trebleTopY
            val staffBottomY = if (twoStaves) bassTopY + 4 * lineGap else trebleTopY + 4 * lineGap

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
            val keySigEndX = if (absFifths > 0) keySigStartX + absFifths * keySigStepX + lineGap * 0.35f else keySigStartX
            val timeSigW = lineGap * 1.45f
            val timeSigX = keySigEndX + timeSigW * 0.5f
            val headerEndX = (keySigEndX + timeSigW + lineGap * 0.6f).coerceAtMost(w * 0.40f)
            val playheadX = maxOf(w * 0.28f, headerEndX + lineGap * 1.6f).coerceAtMost(w * 0.58f)
            val pixelsPerBeat = maxOf(lineGap * 4.4f, 44.dp.toPx())

            // Staff lines
            for (i in 0..4) {
                val y = trebleTopY + i * lineGap
                drawLine(inkColor.copy(alpha = 0.74f), Offset(leftMargin, y), Offset(rightMargin, y), strokeWidth = strokeW)
            }
            if (twoStaves) {
                for (i in 0..4) {
                    val y = bassTopY + i * lineGap
                    drawLine(inkColor.copy(alpha = 0.74f), Offset(leftMargin, y), Offset(rightMargin, y), strokeWidth = strokeW)
                }
            }

            drawLine(inkColor, Offset(leftMargin, staffTopY), Offset(leftMargin, staffBottomY), strokeWidth = strokeW * 1.8f, cap = StrokeCap.Round)
            drawLine(inkColor.copy(alpha = 0.16f), Offset(headerEndX, staffTopY - lineGap * 0.4f), Offset(headerEndX, staffBottomY + lineGap * 0.4f), strokeWidth = strokeW)

            // Clefs
            drawMusicGlyph(MusicGlyphs.trebleClef, clefX, trebleTopY - lineGap * 1.05f, Size(trebleW, trebleH), inkColor)
            if (twoStaves) {
                drawMusicGlyph(MusicGlyphs.bassClef, clefX, bassTopY + lineGap * 0.05f, Size(bassW, bassH), inkColor)
            }

            // Key Signature
            drawDesktopKeySignature(clampedFifths, keySigStartX, keySigStepX, lineGap, twoStaves, ::yForStaffPos, inkColor)

            // Time Signature
            val tsStyle = TextStyle(
                color = inkColor,
                fontSize = (lineGap * 1.85f).coerceAtLeast(13f).toSp(),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold
            )
            fun drawCenteredText(text: String, cx: Float, cy: Float, style: TextStyle) {
                val res = textMeasurer.measure(text, style = style)
                drawText(res, topLeft = Offset(cx - res.size.width / 2f, cy - res.size.height / 2f))
            }
            val ts = score.initialTimeSignature
            drawCenteredText(ts.beats.toString(), timeSigX, trebleTopY + lineGap * 1.0f, tsStyle)
            drawCenteredText(ts.beatType.toString(), timeSigX, trebleTopY + lineGap * 3.0f, tsStyle)
            if (twoStaves) {
                drawCenteredText(ts.beats.toString(), timeSigX, bassTopY + lineGap * 1.0f, tsStyle)
                drawCenteredText(ts.beatType.toString(), timeSigX, bassTopY + lineGap * 3.0f, tsStyle)
            }

            val measures = score.measures
            val totalMeasures = measures.size
            val clampedStart = if (totalMeasures > 0) startMeasureIndex.coerceIn(0, totalMeasures - 1) else 0
            val clampedEnd = if (totalMeasures > 0) endMeasureIndex.coerceIn(clampedStart, totalMeasures - 1) else 0

            clipRect(left = headerEndX, top = 0f, right = w, bottom = h) {
                if (measures.isNotEmpty()) {
                    val rangeStartM = measures[clampedStart]
                    val rangeEndM = measures[clampedEnd]
                    val rangeStartX = playheadX + ((rangeStartM.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                    val rangeEndX = playheadX + ((rangeEndM.startBeat + rangeEndM.durationBeats - activeBeat) * pixelsPerBeat).toFloat()

                    val clampedLeft = rangeStartX.coerceIn(headerEndX, w)
                    val clampedRight = rangeEndX.coerceIn(headerEndX, w)
                    if (clampedRight > clampedLeft) {
                        drawRect(playheadColor.copy(alpha = 0.06f), Offset(clampedLeft, staffTopY - lineGap * 0.6f), Size(clampedRight - clampedLeft, (staffBottomY - staffTopY) + lineGap * 1.2f))
                    }
                    val isPartialRange = clampedStart > 0 || clampedEnd < totalMeasures - 1
                    if (isPartialRange) {
                        if (clampedLeft > headerEndX) {
                            drawRect(inkColor.copy(alpha = 0.05f), Offset(headerEndX, staffTopY - lineGap * 0.6f), Size(clampedLeft - headerEndX, (staffBottomY - staffTopY) + lineGap * 1.2f))
                        }
                        if (clampedRight < w) {
                            drawRect(inkColor.copy(alpha = 0.05f), Offset(clampedRight, staffTopY - lineGap * 0.6f), Size(w - clampedRight, (staffBottomY - staffTopY) + lineGap * 1.2f))
                        }
                    }

                    if (isPartialRange || showLoopMarkers) {
                        val badgeW = lineGap * 1.3f
                        val badgeH = lineGap * 1.15f
                        val badgeY = (staffTopY - lineGap * 2.1f).coerceAtLeast(4f)
                        val badgeFontSp = (lineGap * 0.78f).coerceAtLeast(11f).toSp()
                        if (rangeStartX in headerEndX..w) {
                            drawLine(playheadColor, Offset(rangeStartX, staffTopY - lineGap * 0.9f), Offset(rangeStartX, staffBottomY + lineGap * 0.6f), strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f), cap = StrokeCap.Round)
                            drawRoundRect(playheadColor, Offset(rangeStartX, badgeY), Size(badgeW, badgeH), CornerRadius(badgeH * 0.25f))
                            drawCenteredText("A", rangeStartX + badgeW / 2f, badgeY + badgeH / 2f, TextStyle(color = Color.White, fontSize = badgeFontSp, fontWeight = FontWeight.Bold))
                        }
                        if (rangeEndX in headerEndX..w) {
                            drawLine(loopEndColor, Offset(rangeEndX, staffTopY - lineGap * 0.9f), Offset(rangeEndX, staffBottomY + lineGap * 0.6f), strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f), cap = StrokeCap.Round)
                            val bLeft = (rangeEndX - badgeW).coerceAtLeast(headerEndX)
                            drawRoundRect(loopEndColor, Offset(bLeft, badgeY), Size(badgeW, badgeH), CornerRadius(badgeH * 0.25f))
                            drawCenteredText("B", bLeft + badgeW / 2f, badgeY + badgeH / 2f, TextStyle(color = Color(0xFF111827), fontSize = badgeFontSp, fontWeight = FontWeight.Bold))
                        }
                    }

                    val minVisBeat = activeBeat - ((playheadX - headerEndX + 260f) / pixelsPerBeat)
                    val maxVisBeat = activeBeat + ((w - playheadX + 260f) / pixelsPerBeat)
                    val firstVisIdx = measures.indexOfFirst { it.startBeat + it.durationBeats >= minVisBeat }
                    val lastVisIdx = measures.indexOfLast { it.startBeat <= maxVisBeat }
                    val noteW = lineGap * SMUF_NOTEHEAD_W_RATIO

                    val activeTieStarts = mutableMapOf<Pair<Int, Int>, Pair<ScoreNote, Pair<Float, Float>>>()
                    val tiePairs = mutableListOf<RollTiePair>()

                    if (firstVisIdx > 0) {
                        for (pn in measures[firstVisIdx - 1].notes) {
                            if (!pn.isRest && pn.tieStart) {
                                val effStaff = if (twoStaves) pn.staff else 1
                                val px = playheadX + ((pn.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                                activeTieStarts[Pair(effStaff, pn.midi)] = Pair(pn, Pair(px, yForStaffPos(effStaff, pn.staffPosition)))
                            }
                        }
                    }

                    val barNumStyle = TextStyle(
                        color = inkColor.copy(alpha = 0.58f),
                        fontSize = (lineGap * 0.85f).coerceAtLeast(11f).toSp(),
                        fontWeight = FontWeight.Bold
                    )

                    for (m in measures) {
                        val mStartBeat = m.startBeat
                        val mEndBeat = m.startBeat + m.durationBeats
                        if (mEndBeat < minVisBeat || mStartBeat > maxVisBeat) continue

                        val mStartX = playheadX + ((mStartBeat - activeBeat) * pixelsPerBeat).toFloat()
                        val mEndX = playheadX + ((mEndBeat - activeBeat) * pixelsPerBeat).toFloat()
                        val inActiveRange = m.index in clampedStart..clampedEnd
                        val barAlpha = if (inActiveRange) 1f else 0.42f

                        if (m.index > 0) {
                            drawLine(inkColor.copy(alpha = 0.52f * barAlpha), Offset(mStartX, staffTopY), Offset(mStartX, staffBottomY), strokeWidth = strokeW * 1.05f)
                        }
                        val numRes = textMeasurer.measure(m.displayNumber.toString(), style = barNumStyle)
                        drawText(numRes, topLeft = Offset(mStartX + lineGap * 0.35f, staffTopY - lineGap * 0.65f - numRes.size.height))

                        if (m.index == totalMeasures - 1) {
                            drawLine(inkColor.copy(alpha = 0.7f * barAlpha), Offset(mEndX - lineGap * 0.35f, staffTopY), Offset(mEndX - lineGap * 0.35f, staffBottomY), strokeWidth = strokeW)
                            drawLine(inkColor.copy(alpha = 0.9f * barAlpha), Offset(mEndX, staffTopY), Offset(mEndX, staffBottomY), strokeWidth = strokeW * 2.1f)
                        }

                        val keySigAlters = rollKeySigAlterMap(m.fifths)
                        val measureAccMemory = mutableMapOf<Pair<Int, Int>, Int>()
                        val orderedEvents = m.notes.sortedWith(
                            compareBy<ScoreNote> { it.startBeat }.thenBy { if (twoStaves) it.staff else 1 }.thenBy { it.staffPosition }
                        )
                        val chordGroups = orderedEvents.filter { !it.isRest }.groupBy { ev ->
                            Triple(if (twoStaves) ev.staff else 1, ev.voice, (ev.startBeat * 1000).toLong())
                        }

                        val secondOffsetMap = mutableMapOf<Int, Boolean>()
                        val accDisplayMap = mutableMapOf<Int, Int?>()
                        val accColMap = mutableMapOf<Int, Int>()
                        val chordStemUpMap = mutableMapOf<Int, Boolean>()

                        for ((groupKey, groupNotes) in chordGroups) {
                            val effStaff = groupKey.first
                            val middleLine = if (twoStaves && effStaff == 2) 22 else 34
                            val sortedByPos = groupNotes.sortedBy { it.staffPosition }
                            val chordStemUp = ((sortedByPos.first().staffPosition + sortedByPos.last().staffPosition) / 2.0) < middleLine

                            var prevPos: Int? = null
                            var prevOffset = false
                            for (n in sortedByPos) {
                                val offset = prevPos != null && abs(n.staffPosition - prevPos) == 1 && !prevOffset
                                secondOffsetMap[n.id] = offset
                                chordStemUpMap[n.id] = chordStemUp
                                prevPos = n.staffPosition
                                prevOffset = offset

                                val memKey = Pair(effStaff, n.staffPosition)
                                val activeAlter = measureAccMemory[memKey] ?: (keySigAlters[n.step] ?: 0)
                                accDisplayMap[n.id] = if (n.tieStop && n.alter == activeAlter) null
                                else if (n.alter != activeAlter) { measureAccMemory[memKey] = n.alter; n.alter }
                                else null
                            }

                            val lastPosInCol = mutableListOf<Int>()
                            for (n in sortedByPos) {
                                if (accDisplayMap[n.id] != null) {
                                    var col = 0
                                    while (col < lastPosInCol.size && abs(n.staffPosition - lastPosInCol[col]) <= 4) col++
                                    if (col == lastPosInCol.size) lastPosInCol.add(n.staffPosition) else lastPosInCol[col] = n.staffPosition
                                    accColMap[n.id] = col
                                }
                            }
                        }

                        val layouts = mutableListOf<RollNoteLayout>()
                        for (n in orderedEvents) {
                            if (n.isRest) continue
                            val effStaff = if (twoStaves) n.staff else 1
                            val baseX = playheadX + ((n.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                            val middleLine = if (twoStaves && effStaff == 2) 22 else 34
                            val stemUp = chordStemUpMap[n.id] ?: (n.staffPosition < middleLine)
                            val secondShift = if (secondOffsetMap[n.id] == true) (if (stemUp) noteW * 0.94f else -noteW * 0.94f) else 0f
                            val noteX = baseX + secondShift
                            val noteY = yForStaffPos(effStaff, n.staffPosition)

                            layouts.add(RollNoteLayout(n, effStaff, baseX, noteY, noteX, stemUp, accDisplayMap[n.id], accColMap[n.id] ?: 0))

                            val tieKey = Pair(effStaff, n.midi)
                            if (n.tieStop) {
                                val startEntry = activeTieStarts.remove(tieKey)
                                if (startEntry != null) {
                                    val (sNote, sCoords) = startEntry
                                    val above = if (sNote.noteType == NoteDurationType.WHOLE) sNote.staffPosition >= middleLine else !stemUp
                                    tiePairs.add(RollTiePair(sNote, n, sCoords.first, sCoords.second, noteX, noteY, above, false))
                                } else {
                                    val above = if (n.noteType == NoteDurationType.WHOLE) n.staffPosition >= middleLine else !stemUp
                                    tiePairs.add(RollTiePair(null, n, headerEndX, noteY, noteX, noteY, above, true))
                                }
                            }
                            if (n.tieStart) activeTieStarts[tieKey] = Pair(n, Pair(noteX, noteY))
                        }

                        fun colorForEvent(n: ScoreNote): Color {
                            val evalState = resolveNoteEvalState(n, noteStates, tieRootMap)
                            val base = when (evalState) {
                                NoteEvalState.HIT -> hitColor
                                NoteEvalState.MISSED -> missedColor
                                NoteEvalState.PENDING -> {
                                    val activeHand = n.matchesHand(handSelection, score.hasTwoHands)
                                    if (!activeHand && twoStaves && handSelection != HandSelection.BOTH) inkColor.copy(alpha = 0.35f) else inkColor
                                }
                            }
                            return base.copy(alpha = base.alpha * barAlpha)
                        }

                        for (r in orderedEvents) {
                            if (!r.isRest) continue
                            val effStaff = if (twoStaves) r.staff else 1
                            val rx = playheadX + ((r.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                            val restAlpha = if (!r.matchesHand(handSelection, score.hasTwoHands) && twoStaves && handSelection != HandSelection.BOTH) 0.35f * barAlpha else 0.85f * barAlpha
                            val midPos = if (twoStaves && effStaff == 2) 22 else 34
                            drawSmuflRestGlyph(r.noteType, r.dotted, rx, yForStaffPos(effStaff, midPos), yForStaffPos(effStaff, midPos + 2), lineGap, inkColor.copy(alpha = restAlpha))
                        }

                        for (layout in layouts) {
                            val n = layout.note
                            val color = colorForEvent(n)
                            drawRollLedgerLines(layout.effectiveStaff, twoStaves, n.staffPosition, layout.noteX, noteW, strokeW, inkColor.copy(alpha = 0.78f * barAlpha), ::yForStaffPos)
                            layout.displayedAlter?.let { acc ->
                                drawDesktopAccidentalGlyph(acc, layout.x - noteW * 1.15f - layout.accidentalCol * (lineGap * 0.82f), layout.y, lineGap, color)
                            }
                            drawSmuflNoteheadGlyph(n.noteType, layout.noteX, layout.y, lineGap, color)
                            if (n.dotted) {
                                val dotY = if (n.staffPosition % 2 == 0) layout.y - halfStep * 0.45f else layout.y
                                val headHalfW = if (n.noteType == NoteDurationType.WHOLE) lineGap * SMUF_WHOLE_NOTEHEAD_W_RATIO * 0.5f else noteW * 0.5f
                                drawCircle(color, lineGap * 0.16f, Offset(layout.noteX + headHalfW + lineGap * 0.35f, dotY))
                            }
                        }

                        drawRollStemsAndBeams(m, layouts, twoStaves, lineGap, noteW, strokeW, ::colorForEvent)
                    }

                    if (activeTieStarts.isNotEmpty() && lastVisIdx in 0 until totalMeasures - 1) {
                        for (nn in measures[lastVisIdx + 1].notes) {
                            if (!nn.isRest && nn.tieStop) {
                                val effStaff = if (twoStaves) nn.staff else 1
                                val startEntry = activeTieStarts.remove(Pair(effStaff, nn.midi))
                                if (startEntry != null) {
                                    val (sNote, sCoords) = startEntry
                                    val nx = playheadX + ((nn.startBeat - activeBeat) * pixelsPerBeat).toFloat()
                                    val ny = yForStaffPos(effStaff, nn.staffPosition)
                                    val midLine = if (twoStaves && effStaff == 2) 22 else 34
                                    tiePairs.add(RollTiePair(sNote, nn, sCoords.first, sCoords.second, nx, ny, sNote.staffPosition >= midLine))
                                }
                            }
                        }
                    }

                    for (tie in tiePairs) {
                        val tieColor = when (resolveNoteEvalState(tie.endNote, noteStates, tieRootMap)) {
                            NoteEvalState.HIT -> hitColor
                            NoteEvalState.MISSED -> missedColor
                            NoteEvalState.PENDING -> inkColor.copy(alpha = 0.82f)
                        }
                        val rawStartX = tie.startX + noteW * 0.35f
                        val endX = tie.endX - noteW * 0.35f
                        if (tie.isIncomingStub || rawStartX < headerEndX) {
                            if (endX > headerEndX + lineGap * 0.2f) {
                                drawIncomingTieStub(maxOf(headerEndX + lineGap * 0.08f, endX - lineGap * 1.25f), endX, tie.endY, tie.above, lineGap, strokeW, tieColor)
                            }
                        } else {
                            drawRollTieArc(rawStartX, tie.startY, endX, tie.endY, tie.above, lineGap, strokeW, tieColor)
                        }
                    }
                }

                if (totalMeasures > 0) {
                    val stripH = (h * 0.032f).coerceIn(4f, 9f)
                    val stripY = h - stripH - 4f
                    val stripLeft = headerEndX + lineGap * 0.4f
                    val stripW = (rightMargin - stripLeft).coerceAtLeast(10f)
                    val totalBeatsSafe = score.totalBeats.coerceAtLeast(1.0)
                    drawRoundRect(inkColor.copy(alpha = 0.12f), Offset(stripLeft, stripY), Size(stripW, stripH), CornerRadius(stripH / 2f))
                    val aBeat = measures[clampedStart].startBeat
                    val bBeat = measures[clampedEnd].let { it.startBeat + it.durationBeats }
                    val aX = stripLeft + ((aBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    val bX = stripLeft + ((bBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    drawRoundRect(playheadColor.copy(alpha = 0.38f), Offset(aX, stripY), Size((bX - aX).coerceAtLeast(4f), stripH), CornerRadius(stripH / 2f))
                    val curX = stripLeft + ((activeBeat / totalBeatsSafe).toFloat().coerceIn(0f, 1f)) * stripW
                    drawCircle(playheadColor, stripH * 0.85f, Offset(curX, stripY + stripH / 2f))
                }
            }

            val phTop = staffTopY - lineGap * 0.9f
            val phBottom = staffBottomY + lineGap * 0.9f
            drawLine(playheadColor.copy(alpha = 0.88f), Offset(playheadX, phTop), Offset(playheadX, phBottom), strokeWidth = (strokeW * 1.65f).coerceIn(2.5f, 5f), cap = StrokeCap.Round)
            val ms = lineGap * 0.45f
            val markerPath = Path().apply {
                moveTo(playheadX - ms, phTop - ms * 0.4f)
                lineTo(playheadX + ms, phTop - ms * 0.4f)
                lineTo(playheadX, phTop + ms * 0.7f)
                close()
            }
            drawPath(markerPath, playheadColor)
        }
    }
}

private fun rollKeySigAlterMap(fifths: Int): Map<Char, Int> {
    val clamped = fifths.coerceIn(-7, 7)
    val sharpOrder = charArrayOf('F', 'C', 'G', 'D', 'A', 'E', 'B')
    val flatOrder = charArrayOf('B', 'E', 'A', 'D', 'G', 'C', 'F')
    return when {
        clamped > 0 -> sharpOrder.take(clamped).associateWith { 1 }
        clamped < 0 -> flatOrder.take(-clamped).associateWith { -1 }
        else -> emptyMap()
    }
}

private fun DrawScope.drawRollLedgerLines(
    effectiveStaff: Int,
    twoStaves: Boolean,
    pos: Int,
    centerX: Float,
    noteW: Float,
    strokeW: Float,
    lineColor: Color,
    yForStaffPos: (Int, Int) -> Float
) {
    val halfW = noteW * 0.85f
    if (twoStaves && effectiveStaff == 2) {
        if (pos >= 28) { var lp = 28; while (lp <= pos) { val ly = yForStaffPos(2, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp += 2 } }
        else if (pos <= 16) { var lp = 16; while (lp >= pos) { val ly = yForStaffPos(2, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp -= 2 } }
    } else {
        if (pos >= 40) { var lp = 40; while (lp <= pos) { val ly = yForStaffPos(1, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp += 2 } }
        else if (pos <= 28) { var lp = 28; while (lp >= pos) { val ly = yForStaffPos(1, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp -= 2 } }
    }
}

private fun DrawScope.drawRollStemsAndBeams(
    measure: ScoreMeasure,
    layouts: List<RollNoteLayout>,
    twoStaves: Boolean,
    lineGap: Float,
    noteW: Float,
    strokeW: Float,
    colorForNote: (ScoreNote) -> Color
) {
    if (layouts.isEmpty()) return
    val stemWidth = (strokeW * 1.1f).coerceIn(1.6f, 3.2f)
    val stemLen = lineGap * 3.5f
    val stemOffset = noteW * 0.5f - stemWidth * 0.5f
    val beamThickness = (lineGap * 0.34f).coerceAtLeast(3.0f)
    val beamGap = lineGap * 0.50f
    val beatGroupSpan = if (measure.timeSignature.beats % 3 == 0 && measure.timeSignature.beatType == 8) 1.5 else 1.0

    val byStaffVoice = layouts.groupBy { Pair(it.effectiveStaff, it.note.voice) }
    val restBeatsBySV = measure.notes.filter { it.isRest }.groupBy { Pair(if (twoStaves) it.staff else 1, it.voice) }.mapValues { (_, list) -> list.map { it.startBeat } }

    for ((svKey, svLayouts) in byStaffVoice) {
        val midPos = if (twoStaves && svKey.first == 2) 22 else 34
        val restBeats = restBeatsBySV[svKey].orEmpty()

        data class Anchor(val startBeat: Double, val startBeatInMeasure: Double, val baseX: Float, val firstNote: ScoreNote, val minY: Float, val maxY: Float, val avgPos: Double, val noteType: NoteDurationType, val beamCount: Int)
        val anchors = svLayouts.groupBy { (it.note.startBeat * 1000).toLong() }.values.map { chord ->
            val sorted = chord.sortedBy { it.y }
            val fn = sorted.first().note
            Anchor(fn.startBeat, fn.startBeatInMeasure, sorted.first().x, fn, sorted.first().y, sorted.last().y, (chord.minOf { it.note.staffPosition } + chord.maxOf { it.note.staffPosition }) / 2.0, fn.noteType, when (fn.noteType) { NoteDurationType.EIGHTH -> 1; NoteDurationType.SIXTEENTH -> 2; NoteDurationType.THIRTY_SECOND -> 3; else -> 0 })
        }.sortedBy { it.startBeat }

        var i = 0
        while (i < anchors.size) {
            val a = anchors[i]
            if (a.noteType == NoteDurationType.WHOLE) { i++; continue }
            if (a.beamCount == 0) {
                val up = a.avgPos < midPos
                val sx = if (up) a.baseX + stemOffset else a.baseX - stemOffset
                drawLine(colorForNote(a.firstNote), Offset(sx, if (up) a.maxY - lineGap * 0.16f else a.minY + lineGap * 0.16f), Offset(sx, if (up) a.minY - stemLen else a.maxY + stemLen), strokeWidth = stemWidth, cap = StrokeCap.Round)
                i++; continue
            }

            val group = mutableListOf(a)
            val bucket = floor((a.startBeatInMeasure + 0.001) / beatGroupSpan).toInt()
            var j = i + 1
            while (j < anchors.size) {
                val cand = anchors[j]
                if (cand.beamCount == 0 || floor((cand.startBeatInMeasure + 0.001) / beatGroupSpan).toInt() != bucket) break
                val prev = group.last().startBeat
                if (restBeats.any { rb -> rb > prev + 0.001 && rb < cand.startBeat - 0.001 }) break
                group.add(cand); j++
            }

            if (group.size == 1) {
                val up = a.avgPos < midPos
                val sx = if (up) a.baseX + stemOffset else a.baseX - stemOffset
                val tipY = if (up) a.minY - stemLen else a.maxY + stemLen
                val extra = if (a.beamCount >= 3) (if (up) -lineGap * 0.52f else lineGap * 0.60f) else 0f
                val c = colorForNote(a.firstNote)
                drawLine(c, Offset(sx, if (up) a.maxY - lineGap * 0.16f else a.minY + lineGap * 0.16f), Offset(sx, tipY + extra), strokeWidth = stemWidth, cap = StrokeCap.Round)
                drawSmuflFlagGlyph(sx, tipY, up, a.beamCount, lineGap, stemWidth, c)
            } else {
                val up = group.map { it.avgPos }.average() < midPos
                val x0 = if (up) group.first().baseX + stemOffset else group.first().baseX - stemOffset
                val x1 = if (up) group.last().baseX + stemOffset else group.last().baseX - stemOffset
                val rawY0 = if (up) group.first().minY - stemLen else group.first().maxY + stemLen
                val rawY1 = if (up) group.last().minY - stemLen else group.last().maxY + stemLen
                val dx = (x1 - x0).coerceAtLeast(1f)
                var y0 = rawY0
                var y1 = rawY0 + (rawY1 - rawY0).coerceIn(-lineGap * 1.4f, lineGap * 1.4f)
                val minClear = lineGap * 2.45f
                for (g in group) {
                    val sx = if (up) g.baseX + stemOffset else g.baseX - stemOffset
                    val t = ((sx - x0) / dx).coerceIn(0f, 1f)
                    val by = y0 + (y1 - y0) * t
                    if (up && by > g.minY - minClear) { val s = by - (g.minY - minClear); y0 -= s; y1 -= s }
                    else if (!up && by < g.maxY + minClear) { val s = (g.maxY + minClear) - by; y0 += s; y1 += s }
                }
                for (g in group) {
                    val sx = if (up) g.baseX + stemOffset else g.baseX - stemOffset
                    val t = ((sx - x0) / dx).coerceIn(0f, 1f)
                    drawLine(colorForNote(g.firstNote), Offset(sx, if (up) g.maxY - lineGap * 0.16f else g.minY + lineGap * 0.16f), Offset(sx, y0 + (y1 - y0) * t), strokeWidth = stemWidth, cap = StrokeCap.Round)
                }
                val maxBeams = group.maxOf { it.beamCount }
                val dirSign = if (up) 1f else -1f
                val beamColor = colorForNote(group.first().firstNote)
                for (level in 0 until maxBeams) {
                    val offY = level * beamGap * dirSign
                    if (level == 0) {
                        drawLine(beamColor, Offset(x0, y0 + offY), Offset(x1, y1 + offY), strokeWidth = beamThickness, cap = StrokeCap.Butt)
                    } else {
                        var idx = 0
                        while (idx < group.size) {
                            if (group[idx].beamCount <= level) { idx++; continue }
                            var endRun = idx
                            while (endRun + 1 < group.size && group[endRun + 1].beamCount > level) endRun++
                            val xs = if (up) group[idx].baseX + stemOffset else group[idx].baseX - stemOffset
                            val xe = if (idx == endRun) (if (idx == 0) xs + noteW * 0.85f else xs - noteW * 0.85f) else (if (up) group[endRun].baseX + stemOffset else group[endRun].baseX - stemOffset)
                            val ts = ((xs - x0) / dx).coerceIn(0f, 1f)
                            val te = ((xe - x0) / dx).coerceIn(0f, 1f)
                            drawLine(colorForNote(group[idx].firstNote), Offset(xs, y0 + (y1 - y0) * ts + offY), Offset(xe, y0 + (y1 - y0) * te + offY), strokeWidth = beamThickness * 0.88f, cap = StrokeCap.Butt)
                            idx = endRun + 1
                        }
                    }
                }
            }
            i = j
        }
    }
}

private fun DrawScope.drawRollTieArc(startX: Float, startY: Float, endX: Float, endY: Float, above: Boolean, lineGap: Float, strokeW: Float, color: Color) {
    val span = (endX - startX).coerceAtLeast(lineGap * 0.8f)
    val dir = if (above) -1f else 1f
    val lift = (span * 0.22f).coerceIn(lineGap * 0.65f, lineGap * 1.6f) * dir
    val yOff = lineGap * 0.45f * dir
    val path = Path().apply {
        moveTo(startX, startY + yOff)
        quadraticTo((startX + endX) / 2f, (startY + endY) / 2f + yOff + lift, endX, endY + yOff)
    }
    drawPath(path, color, style = Stroke(width = (strokeW * 1.3f).coerceAtLeast(2.0f), cap = StrokeCap.Round))
}
