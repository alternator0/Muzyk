package pl.muzyk.app.ui.components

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
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreMeasure
import pl.muzyk.app.model.ScoreNote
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
    val textMeasurer = rememberTextMeasurer()

    val safeCurrentIdx = if (score.measures.isNotEmpty()) currentMeasureIndex.coerceIn(0, score.measures.lastIndex) else 0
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
                animationSpec = tween(durationMs, easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f))
            )
        } else {
            animMeasurePos.snapTo(safeCurrentIdx.toFloat())
        }
    }

    Surface(modifier = modifier, shape = MaterialTheme.shapes.large, color = surfaceColor, tonalElevation = 1.dp) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(score, isPlaying, onScrubMeasure) {
                    if (isPlaying || latestOnScrubMeasure == null || score.measures.isEmpty()) return@pointerInput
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
                            val targetIdx = (dragStartIdx - cumulativePx / slotW).roundToInt().coerceIn(0, score.measures.lastIndex)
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
            val minLG = (if (twoStaves) 9.dp else 11.dp).toPx()
            val maxLG = (if (twoStaves) 16.dp else 20.dp).toPx()
            val lineGap = (if (twoStaves) h / 15.8f else h / 9.8f).coerceIn(minLG, maxLG)
            val halfStep = lineGap / 2f
            val strokeW = (lineGap * 0.095f).coerceIn(1.6f, 3.8f)

            val trebleTopPos = 38
            val bassTopPos = 26
            val systemSpan = if (twoStaves) lineGap * 10.8f else lineGap * 4.0f
            val trebleTopY = ((h - systemSpan) / 2f).coerceAtLeast(lineGap * 2.2f)
            val bassTopY = trebleTopY + lineGap * 6.8f

            fun yForStaffPos(staff: Int, pos: Int): Float =
                if (twoStaves && staff == 2) bassTopY + (bassTopPos - pos) * halfStep
                else trebleTopY + (trebleTopPos - pos) * halfStep

            fun drawCenteredText(text: String, cx: Float, cy: Float, style: TextStyle) {
                val res = textMeasurer.measure(text, style = style)
                drawText(res, topLeft = Offset(cx - res.size.width / 2f, cy - res.size.height / 2f))
            }

            val leftMargin = (w * 0.024f).coerceAtLeast(12f)
            val rightMargin = (w - leftMargin).coerceAtLeast(leftMargin + 40f)
            val staffTopY = trebleTopY
            val staffBottomY = if (twoStaves) bassTopY + 4 * lineGap else trebleTopY + 4 * lineGap

            val measures = score.measures
            val totalMeasures = measures.size
            val activeMeasure: ScoreMeasure? = if (totalMeasures > 0) measures[safeCurrentIdx] else null
            val clampedStart = if (totalMeasures > 0) startMeasureIndex.coerceIn(0, totalMeasures - 1) else 0
            val clampedEnd = if (totalMeasures > 0) endMeasureIndex.coerceIn(clampedStart, totalMeasures - 1) else -1

            val headerFifths = (activeMeasure?.fifths ?: score.initialFifths).coerceIn(-7, 7)
            val headerTimeSig = activeMeasure?.timeSignature ?: score.initialTimeSignature

            val trebleH = lineGap * 6.5f
            val trebleW = trebleH * (15.186f / 40.768f)
            val bassH = lineGap * 3.5f
            val bassW = bassH * (18f / 20f)
            val clefX = leftMargin + lineGap * 0.55f
            val clefMaxW = if (twoStaves) maxOf(trebleW, bassW) else trebleW

            val absFifths = abs(headerFifths)
            val keySigStartX = clefX + clefMaxW + lineGap * 0.6f
            val keySigStepX = lineGap * 0.60f
            val keySigEndX = if (absFifths > 0) keySigStartX + absFifths * keySigStepX + lineGap * 0.35f else keySigStartX
            val timeSigW = lineGap * 1.45f
            val timeSigX = keySigEndX + timeSigW * 0.5f
            val headerEndX = (keySigEndX + timeSigW + lineGap * 0.7f).coerceAtMost(w * 0.42f)

            val animPos = animMeasurePos.value
            val usableWidth = (rightMargin - headerEndX).coerceAtLeast(lineGap * 6f)
            val showPreviewLayout = w >= 440.dp.toPx() && totalMeasures > 1
            val barWidth = if (showPreviewLayout) usableWidth * 0.68f else usableWidth

            val staffEndX = if (activeMeasure != null) {
                minOf(rightMargin, headerEndX + ((totalMeasures - 1) - animPos + 1f) * barWidth).coerceAtLeast(headerEndX)
            } else rightMargin

            for (i in 0..4) {
                val y = trebleTopY + i * lineGap
                drawLine(inkColor.copy(alpha = 0.76f), Offset(leftMargin, y), Offset(staffEndX, y), strokeWidth = strokeW)
            }
            if (twoStaves) {
                for (i in 0..4) {
                    val y = bassTopY + i * lineGap
                    drawLine(inkColor.copy(alpha = 0.76f), Offset(leftMargin, y), Offset(staffEndX, y), strokeWidth = strokeW)
                }
            }
            drawLine(inkColor, Offset(leftMargin, staffTopY), Offset(leftMargin, staffBottomY), strokeWidth = strokeW * 1.85f, cap = StrokeCap.Round)

            drawMusicGlyph(MusicGlyphs.trebleClef, clefX, trebleTopY - lineGap * 1.05f, Size(trebleW, trebleH), inkColor)
            if (twoStaves) {
                drawMusicGlyph(MusicGlyphs.bassClef, clefX, bassTopY + lineGap * 0.05f, Size(bassW, bassH), inkColor)
            }
            drawDesktopKeySignature(headerFifths, keySigStartX, keySigStepX, lineGap, twoStaves, ::yForStaffPos, inkColor)

            val tsStyle = TextStyle(color = inkColor, fontSize = (lineGap * 1.85f).coerceAtLeast(13f).toSp(), fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            drawCenteredText(headerTimeSig.beats.toString(), timeSigX, trebleTopY + lineGap * 1.0f, tsStyle)
            drawCenteredText(headerTimeSig.beatType.toString(), timeSigX, trebleTopY + lineGap * 3.0f, tsStyle)
            if (twoStaves) {
                drawCenteredText(headerTimeSig.beats.toString(), timeSigX, bassTopY + lineGap * 1.0f, tsStyle)
                drawCenteredText(headerTimeSig.beatType.toString(), timeSigX, bassTopY + lineGap * 3.0f, tsStyle)
            }

            if (activeMeasure == null) return@Canvas
            val noteW = lineGap * SMUF_NOTEHEAD_W_RATIO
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
                return when {
                    !outOfRange -> base
                    mIdx == safeCurrentIdx && !isPlaying -> base * 0.72f
                    else -> base * 0.42f
                }
            }

            clipRect(left = headerEndX, top = 0f, right = rightMargin, bottom = h) {
                val minVisIdx = (floor(animPos).toInt() - 1).coerceAtLeast(0)
                val maxVisIdx = (ceil(animPos).toInt() + 2).coerceAtMost(totalMeasures - 1)
                val allVisibleLayouts = mutableListOf<PracticeNoteLayout>()

                for (mIdx in minVisIdx..maxVisIdx) {
                    val measure = measures[mIdx]
                    val barLeftX = headerEndX + (mIdx.toFloat() - animPos) * barWidth
                    val barRightX = barLeftX + barWidth
                    val barAlpha = alphaForMeasure(mIdx)
                    if (barAlpha <= 0.01f || barRightX < headerEndX - noteW || barLeftX > rightMargin + noteW) continue

                    val contentStartX = barLeftX + lineGap * 1.45f
                    val contentSpan = (barRightX - lineGap * 1.0f - contentStartX).coerceAtLeast(lineGap * 2f)
                    val barBeats = measure.durationBeats.coerceAtLeast(0.25)

                    val numRes = textMeasurer.measure(
                        measure.displayNumber.toString(),
                        style = TextStyle(color = inkColor.copy(alpha = 0.68f * barAlpha), fontSize = (lineGap * 0.85f).coerceAtLeast(11f).toSp(), fontWeight = FontWeight.Bold)
                    )
                    drawText(numRes, topLeft = Offset(barLeftX + lineGap * 0.35f, staffTopY - lineGap * 0.75f - numRes.size.height))

                    val keyAlters = practiceKeySigAlterMap(measure.fifths)
                    val measureAccMem = mutableMapOf<Pair<Int, Int>, Int>()
                    val ordered = measure.notes.sortedWith(compareBy<ScoreNote> { it.startBeat }.thenBy { if (twoStaves) it.staff else 1 }.thenBy { it.staffPosition })
                    val chordGroups = ordered.filter { !it.isRest }.groupBy { Triple(if (twoStaves) it.staff else 1, it.voice, (it.startBeat * 1000).toLong()) }

                    val secondOffsetMap = mutableMapOf<Int, Boolean>()
                    val accDisplayMap = mutableMapOf<Int, Int?>()
                    val accColMap = mutableMapOf<Int, Int>()
                    val chordStemUpMap = mutableMapOf<Int, Boolean>()

                    for ((gk, gNotes) in chordGroups) {
                        val effStaff = gk.first
                        val midLine = if (twoStaves && effStaff == 2) 22 else 34
                        val sortedPos = gNotes.sortedBy { it.staffPosition }
                        val stemUp = ((sortedPos.first().staffPosition + sortedPos.last().staffPosition) / 2.0) < midLine
                        var prevPos: Int? = null
                        var prevOff = false
                        for (n in sortedPos) {
                            val off = prevPos != null && abs(n.staffPosition - prevPos) == 1 && !prevOff
                            secondOffsetMap[n.id] = off
                            chordStemUpMap[n.id] = stemUp
                            prevPos = n.staffPosition
                            prevOff = off

                            val memKey = Pair(effStaff, n.staffPosition)
                            val activeAlter = measureAccMem[memKey] ?: (keyAlters[n.step] ?: 0)
                            accDisplayMap[n.id] = if (n.tieStop && n.alter == activeAlter) null
                            else if (n.alter != activeAlter) { measureAccMem[memKey] = n.alter; n.alter }
                            else null
                        }
                        val lastPosInCol = mutableListOf<Int>()
                        for (n in sortedPos) {
                            if (accDisplayMap[n.id] != null) {
                                var col = 0
                                while (col < lastPosInCol.size && abs(n.staffPosition - lastPosInCol[col]) <= 4) col++
                                if (col == lastPosInCol.size) lastPosInCol.add(n.staffPosition) else lastPosInCol[col] = n.staffPosition
                                accColMap[n.id] = col
                            }
                        }
                    }

                    fun xForBeat(beatInBar: Double): Float = contentStartX + (beatInBar / barBeats).toFloat().coerceIn(0f, 0.96f) * contentSpan
                    fun colorForNote(n: ScoreNote): Color {
                        val base = if (!isPlaying) inkColor else when (resolveNoteEvalState(n, noteStates, tieRootMap)) {
                            NoteEvalState.HIT -> hitColor
                            NoteEvalState.MISSED -> missedColor
                            NoteEvalState.PENDING -> if (!n.matchesHand(handSelection, score.hasTwoHands) && twoStaves && handSelection != HandSelection.BOTH) inkColor.copy(alpha = 0.35f) else inkColor
                        }
                        return base.copy(alpha = base.alpha * barAlpha)
                    }

                    val layouts = mutableListOf<PracticeNoteLayout>()
                    for (n in ordered) {
                        if (n.isRest) continue
                        val effStaff = if (twoStaves) n.staff else 1
                        val baseX = xForBeat(n.startBeatInMeasure)
                        val midLine = if (twoStaves && effStaff == 2) 22 else 34
                        val stemUp = chordStemUpMap[n.id] ?: (n.staffPosition < midLine)
                        val shift = if (secondOffsetMap[n.id] == true) (if (stemUp) noteW * 0.94f else -noteW * 0.94f) else 0f
                        layouts.add(PracticeNoteLayout(n, effStaff, baseX, yForStaffPos(effStaff, n.staffPosition), baseX + shift, stemUp, accDisplayMap[n.id], accColMap[n.id] ?: 0))
                    }
                    allVisibleLayouts.addAll(layouts)

                    for (r in ordered) {
                        if (!r.isRest) continue
                        val effStaff = if (twoStaves) r.staff else 1
                        val rx = xForBeat(r.startBeatInMeasure)
                        val rAlpha = if (isPlaying && !r.matchesHand(handSelection, score.hasTwoHands) && twoStaves && handSelection != HandSelection.BOTH) 0.35f * barAlpha else 0.85f * barAlpha
                        val midPos = if (twoStaves && effStaff == 2) 22 else 34
                        drawSmuflRestGlyph(r.noteType, r.dotted, rx, yForStaffPos(effStaff, midPos), yForStaffPos(effStaff, midPos + 2), lineGap, inkColor.copy(alpha = rAlpha))
                    }

                    for (layout in layouts) {
                        val n = layout.note
                        val color = colorForNote(n)
                        drawPracticeLedgerLines(layout.effectiveStaff, twoStaves, n.staffPosition, layout.noteX, noteW, strokeW, inkColor.copy(alpha = 0.78f * barAlpha), ::yForStaffPos)
                        layout.displayedAlter?.let { acc ->
                            drawDesktopAccidentalGlyph(acc, layout.x - noteW * 1.15f - layout.accidentalCol * (lineGap * 0.82f), layout.y, lineGap, color)
                        }
                        drawSmuflNoteheadGlyph(n.noteType, layout.noteX, layout.y, lineGap, color)
                        if (n.dotted) {
                            val dotY = if (n.staffPosition % 2 == 0) layout.y - halfStep * 0.45f else layout.y
                            val hw = if (n.noteType == NoteDurationType.WHOLE) lineGap * SMUF_WHOLE_NOTEHEAD_W_RATIO * 0.5f else noteW * 0.5f
                            drawCircle(color, lineGap * 0.16f, Offset(layout.noteX + hw + lineGap * 0.35f, dotY))
                        }
                    }

                    drawPracticeStemsAndBeams(measure, layouts, twoStaves, lineGap, noteW, strokeW, ::colorForNote)

                    if (mIdx == totalMeasures - 1) {
                        drawLine(inkColor.copy(alpha = 0.75f * barAlpha), Offset(barRightX - lineGap * 0.35f, staffTopY), Offset(barRightX - lineGap * 0.35f, staffBottomY), strokeWidth = strokeW)
                        drawLine(inkColor.copy(alpha = 0.92f * barAlpha), Offset(barRightX, staffTopY), Offset(barRightX, staffBottomY), strokeWidth = strokeW * 2.1f)
                    } else {
                        val nextA = if (mIdx + 1 < totalMeasures) alphaForMeasure(mIdx + 1) else 0f
                        drawLine(inkColor.copy(alpha = (0.72f * maxOf(barAlpha, nextA)).coerceIn(0f, 0.85f)), Offset(barRightX, staffTopY), Offset(barRightX, staffBottomY), strokeWidth = strokeW * 1.3f)
                    }

                    if (drawMarkers) {
                        val badgeW = lineGap * 1.25f
                        val badgeH = lineGap * 1.12f
                        val badgeY = (staffTopY - lineGap * 2.15f).coerceAtLeast(4f)
                        val badgeFontSp = (lineGap * 0.76f).coerceAtLeast(11f).toSp()
                        if (mIdx == clampedStart) {
                            drawLine(loopStartColor, Offset(barLeftX + strokeW, staffTopY - lineGap * 0.9f), Offset(barLeftX + strokeW, staffBottomY + lineGap * 0.6f), strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f), cap = StrokeCap.Round)
                            drawRoundRect(loopStartColor, Offset(barLeftX + strokeW, badgeY), Size(badgeW, badgeH), CornerRadius(badgeH * 0.25f))
                            drawCenteredText("A", barLeftX + strokeW + badgeW / 2f, badgeY + badgeH / 2f, TextStyle(color = Color.White, fontSize = badgeFontSp, fontWeight = FontWeight.Bold))
                        }
                        if (mIdx == clampedEnd) {
                            drawLine(loopEndColor, Offset(barRightX - strokeW, staffTopY - lineGap * 0.9f), Offset(barRightX - strokeW, staffBottomY + lineGap * 0.6f), strokeWidth = (strokeW * 2.1f).coerceIn(3f, 6f), cap = StrokeCap.Round)
                            val bLeft = (barRightX - strokeW - badgeW).coerceAtLeast(headerEndX)
                            drawRoundRect(loopEndColor, Offset(bLeft, badgeY), Size(badgeW, badgeH), CornerRadius(badgeH * 0.25f))
                            drawCenteredText("B", bLeft + badgeW / 2f, badgeY + badgeH / 2f, TextStyle(color = Color(0xFF111827), fontSize = badgeFontSp, fontWeight = FontWeight.Bold))
                        }
                    }
                }

                // Ties across visible bars
                val pendingStarts = mutableMapOf<Pair<Int, Int>, PracticeNoteLayout>()
                for (layout in allVisibleLayouts.sortedBy { it.note.startBeat }) {
                    val n = layout.note
                    val key = Pair(layout.effectiveStaff, n.midi)
                    if (n.tieStop) {
                        val s = pendingStarts.remove(key)
                        val st = if (isPlaying) resolveNoteEvalState(n, noteStates, tieRootMap) else NoteEvalState.PENDING
                        val endA = alphaForMeasure(n.measureIndex)
                        val tieA = if (s != null) maxOf(alphaForMeasure(s.note.measureIndex), endA) else endA
                        val tieCol = when (st) {
                            NoteEvalState.HIT -> hitColor.copy(alpha = tieA)
                            NoteEvalState.MISSED -> missedColor.copy(alpha = tieA)
                            NoteEvalState.PENDING -> inkColor.copy(alpha = (0.85f * tieA).coerceIn(0f, 1f))
                        }
                        val endX = layout.noteX - noteW * 0.35f
                        val above = if (s != null) {
                            val midLine = if (twoStaves && s.effectiveStaff == 2) 22 else 34
                            if (s.note.noteType == NoteDurationType.WHOLE) s.note.staffPosition >= midLine else !s.stemUp
                        } else {
                            val midLine = if (twoStaves && layout.effectiveStaff == 2) 22 else 34
                            if (n.noteType == NoteDurationType.WHOLE) n.staffPosition >= midLine else !layout.stemUp
                        }
                        if (s != null && (s.noteX + noteW * 0.35f) >= headerEndX - noteW * 0.2f) {
                            drawPracticeTieArc(s.noteX + noteW * 0.35f, s.y, endX, layout.y, above, lineGap, strokeW, tieCol)
                        } else if (endX > headerEndX + lineGap * 0.15f) {
                            drawIncomingTieStub(maxOf(headerEndX + lineGap * 0.08f, endX - lineGap * 1.25f), endX, layout.y, above, lineGap, strokeW, tieCol)
                        }
                    }
                    if (n.tieStart) pendingStarts[key] = layout
                }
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

private fun DrawScope.drawPracticeLedgerLines(effectiveStaff: Int, twoStaves: Boolean, pos: Int, centerX: Float, noteW: Float, strokeW: Float, lineColor: Color, yForStaffPos: (Int, Int) -> Float) {
    val halfW = noteW * 0.85f
    if (twoStaves && effectiveStaff == 2) {
        if (pos >= 28) { var lp = 28; while (lp <= pos) { val ly = yForStaffPos(2, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp += 2 } }
        else if (pos <= 16) { var lp = 16; while (lp >= pos) { val ly = yForStaffPos(2, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp -= 2 } }
    } else {
        if (pos >= 40) { var lp = 40; while (lp <= pos) { val ly = yForStaffPos(1, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp += 2 } }
        else if (pos <= 28) { var lp = 28; while (lp >= pos) { val ly = yForStaffPos(1, lp); drawLine(lineColor, Offset(centerX - halfW, ly), Offset(centerX + halfW, ly), strokeWidth = strokeW * 1.15f); lp -= 2 } }
    }
}

private fun DrawScope.drawPracticeStemsAndBeams(measure: ScoreMeasure, layouts: List<PracticeNoteLayout>, twoStaves: Boolean, lineGap: Float, noteW: Float, strokeW: Float, colorForNote: (ScoreNote) -> Color) {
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

private fun DrawScope.drawPracticeTieArc(startX: Float, startY: Float, endX: Float, endY: Float, above: Boolean, lineGap: Float, strokeW: Float, color: Color) {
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
