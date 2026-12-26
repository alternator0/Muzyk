package pl.muzyk.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreNote

// Bravura SMuFL font metrics: unitsPerEm = 1000, 1 staff space (lineGap) = 250 units.
internal const val SMUF_UNITS_PER_LINE_GAP = 250f
internal const val SMUF_NOTEHEAD_W_RATIO = 295f / 250f
internal const val SMUF_WHOLE_NOTEHEAD_W_RATIO = 422f / 250f

internal fun DrawScope.drawSmuflNoteheadGlyph(
    noteType: NoteDurationType,
    centerX: Float,
    centerY: Float,
    lineGap: Float,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val glyph: MusicGlyph
    val wPx: Float
    val hPx = 250f * u
    when (noteType) {
        NoteDurationType.WHOLE -> {
            glyph = MusicGlyphs.wholeNote
            wPx = 422f * u
        }
        NoteDurationType.HALF -> {
            glyph = MusicGlyphs.halfNote
            wPx = 295f * u
        }
        else -> {
            glyph = MusicGlyphs.quarterNote
            wPx = 295f * u
        }
    }
    drawMusicGlyph(glyph, left = centerX - wPx / 2f, top = centerY - hPx / 2f, size = Size(wPx, hPx), color = color)
}

internal fun DrawScope.drawSmuflRestGlyph(
    noteType: NoteDurationType,
    dotted: Boolean,
    x: Float,
    middleLineY: Float,
    fourthLineY: Float,
    lineGap: Float,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val glyph: MusicGlyph
    val wPx: Float
    val hPx: Float
    val topY: Float
    when (noteType) {
        NoteDurationType.WHOLE -> {
            glyph = MusicGlyphs.restWhole
            wPx = 282f * u; hPx = 144f * u; topY = fourthLineY - 9f * u
        }
        NoteDurationType.HALF -> {
            glyph = MusicGlyphs.restHalf
            wPx = 282f * u; hPx = 144f * u; topY = middleLineY - 142f * u
        }
        NoteDurationType.QUARTER -> {
            glyph = MusicGlyphs.restQuarter
            wPx = 269f * u; hPx = 748f * u; topY = middleLineY - 373f * u
        }
        NoteDurationType.EIGHTH -> {
            glyph = MusicGlyphs.restEighth
            wPx = 247f * u; hPx = 425f * u; topY = middleLineY - 174f * u
        }
        NoteDurationType.SIXTEENTH -> {
            glyph = MusicGlyphs.restSixteenth
            wPx = 320f * u; hPx = 679f * u; topY = middleLineY - 179f * u
        }
        NoteDurationType.THIRTY_SECOND -> {
            glyph = MusicGlyphs.restThirtySecond
            wPx = 363f * u; hPx = 926f * u; topY = middleLineY - 426f * u
        }
    }

    drawMusicGlyph(glyph, left = x - wPx / 2f, top = topY, size = Size(wPx, hPx), color = color)

    if (dotted) {
        drawCircle(
            color = color,
            radius = lineGap * 0.16f,
            center = Offset(x + wPx * 0.5f + lineGap * 0.35f, middleLineY - lineGap * 0.48f)
        )
    }
}

internal fun DrawScope.drawSmuflFlagGlyph(
    stemX: Float,
    tipY: Float,
    stemUp: Boolean,
    flagCount: Int,
    lineGap: Float,
    stemWidth: Float,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val glyph: MusicGlyph
    val wUnits: Float
    val hUnits: Float
    val originYUnits: Float

    when {
        stemUp && flagCount == 1 -> {
            glyph = MusicGlyphs.flag8thUp; wUnits = 264f; hUnits = 819f; originYUnits = 9f
        }
        !stemUp && flagCount == 1 -> {
            glyph = MusicGlyphs.flag8thDown; wUnits = 306f; hUnits = 822f; originYUnits = 808f
        }
        stemUp && flagCount == 2 -> {
            glyph = MusicGlyphs.flag16thUp; wUnits = 279f; hUnits = 815f; originYUnits = 2f
        }
        !stemUp && flagCount == 2 -> {
            glyph = MusicGlyphs.flag16thDown; wUnits = 291f; hUnits = 821f; originYUnits = 812f
        }
        stemUp && flagCount >= 3 -> {
            glyph = MusicGlyphs.flag32ndUp; wUnits = 261f; hUnits = 961f; originYUnits = 149f
        }
        else -> {
            glyph = MusicGlyphs.flag32ndDown; wUnits = 273f; hUnits = 984f; originYUnits = 812f
        }
    }

    drawMusicGlyph(
        glyph = glyph,
        left = stemX - stemWidth * 0.5f,
        top = tipY - originYUnits * u,
        size = Size(wUnits * u, hUnits * u),
        color = color
    )
}

internal fun DrawScope.drawDesktopKeySignature(
    fifths: Int,
    startX: Float,
    stepX: Float,
    lineGap: Float,
    twoStaves: Boolean,
    yForStaffPos: (Int, Int) -> Float,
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
            drawMusicGlyph(MusicGlyphs.sharp, sx - aw / 2f, yForStaffPos(1, treblePos[i]) - ah / 2f, Size(aw, ah), color)
            if (twoStaves) {
                drawMusicGlyph(MusicGlyphs.sharp, sx - aw / 2f, yForStaffPos(2, bassPos[i]) - ah / 2f, Size(aw, ah), color)
            }
        }
    } else if (clamped < 0) {
        val treblePos = intArrayOf(34, 37, 33, 36, 32, 35, 31)
        val bassPos = intArrayOf(20, 23, 19, 22, 18, 21, 17)
        val ah = lineGap * 1.9f
        val aw = ah * (6f / 13f)
        for (i in 0 until -clamped) {
            val fx = startX + i * stepX
            drawMusicGlyph(MusicGlyphs.flat, fx - aw / 2f, yForStaffPos(1, treblePos[i]) - ah * 0.68f, Size(aw, ah), color)
            if (twoStaves) {
                drawMusicGlyph(MusicGlyphs.flat, fx - aw / 2f, yForStaffPos(2, bassPos[i]) - ah * 0.68f, Size(aw, ah), color)
            }
        }
    }
}

internal fun DrawScope.drawDesktopAccidentalGlyph(
    alter: Int,
    centerX: Float,
    centerY: Float,
    lineGap: Float,
    color: Color
) {
    when {
        alter >= 2 -> {
            val ah = lineGap * 2.0f; val aw = ah * (6f / 19f)
            drawMusicGlyph(MusicGlyphs.sharp, centerX - aw * 1.1f, centerY - ah / 2f, Size(aw, ah), color)
            drawMusicGlyph(MusicGlyphs.sharp, centerX + aw * 0.05f, centerY - ah / 2f, Size(aw, ah), color)
        }
        alter == 1 -> {
            val ah = lineGap * 2.15f; val aw = ah * (6f / 19f)
            drawMusicGlyph(MusicGlyphs.sharp, centerX - aw / 2f, centerY - ah / 2f, Size(aw, ah), color)
        }
        alter == -1 -> {
            val ah = lineGap * 2.05f; val aw = ah * (6f / 13f)
            drawMusicGlyph(MusicGlyphs.flat, centerX - aw / 2f, centerY - ah * 0.68f, Size(aw, ah), color)
        }
        alter <= -2 -> {
            val ah = lineGap * 1.95f; val aw = ah * (6f / 13f)
            drawMusicGlyph(MusicGlyphs.flat, centerX - aw * 1.1f, centerY - ah * 0.68f, Size(aw, ah), color)
            drawMusicGlyph(MusicGlyphs.flat, centerX + aw * 0.05f, centerY - ah * 0.68f, Size(aw, ah), color)
        }
        else -> {
            val ah = lineGap * 2.1f; val aw = ah * (10f / 38f)
            drawMusicGlyph(MusicGlyphs.natural, centerX - aw / 2f, centerY - ah / 2f, Size(aw, ah), color)
        }
    }
}

/**
 * Maps every tied continuation note ID (`tieStop == true`) back to the original attack note ID
 * at the head of its tie chain, including chains that span 3+ notes / multiple barlines.
 */
internal fun buildTieChainRootMap(score: ParsedScore): Map<Int, Int> {
    val rootMap = mutableMapOf<Int, Int>()
    val activeRootByKey = mutableMapOf<Pair<Int, Int>, Int>()
    val ordered = score.allNotes.sortedWith(compareBy<ScoreNote> { it.startBeat }.thenBy { it.id })

    for (n in ordered) {
        if (n.isRest) continue
        val effStaff = if (score.hasTwoHands) n.staff else 1
        val key = Pair(effStaff, n.midi)
        if (n.tieStop) {
            val rootId = activeRootByKey.remove(key)
            if (rootId != null) {
                rootMap[n.id] = rootId
                if (n.tieStart) activeRootByKey[key] = rootId
            }
        } else if (n.tieStart) {
            activeRootByKey[key] = n.id
        }
    }
    return rootMap
}

internal fun resolveNoteEvalState(
    note: ScoreNote,
    noteStates: Map<Int, NoteEvalState>,
    tieRootMap: Map<Int, Int>
): NoteEvalState {
    val effectiveId = if (note.tieStop) (tieRootMap[note.id] ?: note.id) else note.id
    return noteStates[effectiveId] ?: NoteEvalState.PENDING
}

internal fun DrawScope.drawIncomingTieStub(
    startX: Float,
    endX: Float,
    noteY: Float,
    above: Boolean,
    lineGap: Float,
    strokeW: Float,
    color: Color
) {
    val span = (endX - startX).coerceAtLeast(lineGap * 0.45f)
    val dir = if (above) -1f else 1f
    val yOffset = lineGap * 0.45f * dir
    val lift = (span * 0.34f).coerceIn(lineGap * 0.50f, lineGap * 1.15f) * dir
    val path = Path().apply {
        moveTo(startX, noteY + yOffset + lift * 0.55f)
        quadraticTo(startX + span * 0.55f, noteY + yOffset + lift, endX, noteY + yOffset)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = (strokeW * 1.35f).coerceAtLeast(2.0f), cap = StrokeCap.Round)
    )
}
