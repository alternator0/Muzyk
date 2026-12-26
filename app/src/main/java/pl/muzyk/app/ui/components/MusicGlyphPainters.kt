package pl.muzyk.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import pl.muzyk.app.R
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreNote

// Bravura SMuFL font metrics: unitsPerEm = 1000, 1 staff space (lineGap) = 250 units.
internal const val SMUF_UNITS_PER_LINE_GAP = 250f
internal const val SMUF_NOTEHEAD_W_RATIO = 295f / 250f
internal const val SMUF_WHOLE_NOTEHEAD_W_RATIO = 422f / 250f

internal data class MusicNoteRestPainters(
    val wholeNote: Painter,
    val halfNote: Painter,
    val quarterNote: Painter,
    val restWhole: Painter,
    val restHalf: Painter,
    val restQuarter: Painter,
    val restEighth: Painter,
    val restSixteenth: Painter,
    val restThirtySecond: Painter,
    val flag8thUp: Painter,
    val flag8thDown: Painter,
    val flag16thUp: Painter,
    val flag16thDown: Painter,
    val flag32ndUp: Painter,
    val flag32ndDown: Painter
)

@Composable
internal fun rememberMusicNoteRestPainters(): MusicNoteRestPainters {
    val wholeNote = painterResource(R.drawable.ic_music_whole_note)
    val halfNote = painterResource(R.drawable.ic_music_half_note)
    val quarterNote = painterResource(R.drawable.ic_music_quarter_note)
    val restWhole = painterResource(R.drawable.ic_music_rest_whole)
    val restHalf = painterResource(R.drawable.ic_music_rest_half)
    val restQuarter = painterResource(R.drawable.ic_music_rest_quarter)
    val restEighth = painterResource(R.drawable.ic_music_rest_eighth)
    val restSixteenth = painterResource(R.drawable.ic_music_rest_sixteenth)
    val restThirtySecond = painterResource(R.drawable.ic_music_rest_thirty_second)
    val flag8thUp = painterResource(R.drawable.ic_music_flag_8th_up)
    val flag8thDown = painterResource(R.drawable.ic_music_flag_8th_down)
    val flag16thUp = painterResource(R.drawable.ic_music_flag_16th_up)
    val flag16thDown = painterResource(R.drawable.ic_music_flag_16th_down)
    val flag32ndUp = painterResource(R.drawable.ic_music_flag_32nd_up)
    val flag32ndDown = painterResource(R.drawable.ic_music_flag_32nd_down)

    return remember(
        wholeNote,
        halfNote,
        quarterNote,
        restWhole,
        restHalf,
        restQuarter,
        restEighth,
        restSixteenth,
        restThirtySecond,
        flag8thUp,
        flag8thDown,
        flag16thUp,
        flag16thDown,
        flag32ndUp,
        flag32ndDown
    ) {
        MusicNoteRestPainters(
            wholeNote = wholeNote,
            halfNote = halfNote,
            quarterNote = quarterNote,
            restWhole = restWhole,
            restHalf = restHalf,
            restQuarter = restQuarter,
            restEighth = restEighth,
            restSixteenth = restSixteenth,
            restThirtySecond = restThirtySecond,
            flag8thUp = flag8thUp,
            flag8thDown = flag8thDown,
            flag16thUp = flag16thUp,
            flag16thDown = flag16thDown,
            flag32ndUp = flag32ndUp,
            flag32ndDown = flag32ndDown
        )
    }
}

internal fun DrawScope.drawSmuflNoteheadGlyph(
    noteType: NoteDurationType,
    centerX: Float,
    centerY: Float,
    lineGap: Float,
    painters: MusicNoteRestPainters,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val painter: Painter
    val wPx: Float
    val hPx = 250f * u
    when (noteType) {
        NoteDurationType.WHOLE -> {
            painter = painters.wholeNote
            wPx = 422f * u
        }
        NoteDurationType.HALF -> {
            painter = painters.halfNote
            wPx = 295f * u
        }
        else -> {
            painter = painters.quarterNote
            wPx = 295f * u
        }
    }
    translate(left = centerX - wPx / 2f, top = centerY - hPx / 2f) {
        with(painter) {
            draw(size = Size(wPx, hPx), colorFilter = ColorFilter.tint(color))
        }
    }
}

internal fun DrawScope.drawSmuflRestGlyph(
    noteType: NoteDurationType,
    dotted: Boolean,
    x: Float,
    middleLineY: Float,
    fourthLineY: Float,
    lineGap: Float,
    painters: MusicNoteRestPainters,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val painter: Painter
    val wPx: Float
    val hPx: Float
    val topY: Float
    when (noteType) {
        NoteDurationType.WHOLE -> {
            painter = painters.restWhole
            wPx = 282f * u
            hPx = 144f * u
            topY = fourthLineY - 9f * u
        }
        NoteDurationType.HALF -> {
            painter = painters.restHalf
            wPx = 282f * u
            hPx = 144f * u
            topY = middleLineY - 142f * u
        }
        NoteDurationType.QUARTER -> {
            painter = painters.restQuarter
            wPx = 269f * u
            hPx = 748f * u
            topY = middleLineY - 373f * u
        }
        NoteDurationType.EIGHTH -> {
            painter = painters.restEighth
            wPx = 247f * u
            hPx = 425f * u
            topY = middleLineY - 174f * u
        }
        NoteDurationType.SIXTEENTH -> {
            painter = painters.restSixteenth
            wPx = 320f * u
            hPx = 679f * u
            topY = middleLineY - 179f * u
        }
        NoteDurationType.THIRTY_SECOND -> {
            painter = painters.restThirtySecond
            wPx = 363f * u
            hPx = 926f * u
            topY = middleLineY - 426f * u
        }
    }

    translate(left = x - wPx / 2f, top = topY) {
        with(painter) {
            draw(size = Size(wPx, hPx), colorFilter = ColorFilter.tint(color))
        }
    }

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
    painters: MusicNoteRestPainters,
    color: Color
) {
    val u = lineGap / SMUF_UNITS_PER_LINE_GAP
    val painter: Painter
    val wUnits: Float
    val hUnits: Float
    val originYUnits: Float

    when {
        stemUp && flagCount == 1 -> {
            painter = painters.flag8thUp
            wUnits = 264f
            hUnits = 819f
            originYUnits = 9f
        }
        !stemUp && flagCount == 1 -> {
            painter = painters.flag8thDown
            wUnits = 306f
            hUnits = 822f
            originYUnits = 808f
        }
        stemUp && flagCount == 2 -> {
            painter = painters.flag16thUp
            wUnits = 279f
            hUnits = 815f
            originYUnits = 2f
        }
        !stemUp && flagCount == 2 -> {
            painter = painters.flag16thDown
            wUnits = 291f
            hUnits = 821f
            originYUnits = 812f
        }
        stemUp && flagCount >= 3 -> {
            painter = painters.flag32ndUp
            wUnits = 261f
            hUnits = 961f
            originYUnits = 149f
        }
        else -> {
            painter = painters.flag32ndDown
            wUnits = 273f
            hUnits = 984f
            originYUnits = 812f
        }
    }

    val wPx = wUnits * u
    val hPx = hUnits * u
    translate(
        left = stemX - stemWidth * 0.5f,
        top = tipY - originYUnits * u
    ) {
        with(painter) {
            draw(size = Size(wPx, hPx), colorFilter = ColorFilter.tint(color))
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
                if (n.tieStart) {
                    activeRootByKey[key] = rootId
                }
            }
        } else if (n.tieStart) {
            activeRootByKey[key] = n.id
        }
    }
    return rootMap
}

/**
 * Resolves the display evaluation state of a note, propagating the tie root's HIT/MISSED state
 * across every continuation note in the tie chain without double-counting accuracy.
 */
internal fun resolveNoteEvalState(
    note: ScoreNote,
    noteStates: Map<Int, NoteEvalState>,
    tieRootMap: Map<Int, Int>
): NoteEvalState {
    val effectiveId = if (note.tieStop) (tieRootMap[note.id] ?: note.id) else note.id
    return noteStates[effectiveId] ?: NoteEvalState.PENDING
}

/**
 * Draws an engraved right-half incoming tie stub curving from the left bar/viewport edge
 * into a `tieStop` note whose starting attack is off-screen or in an exited measure.
 */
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
        quadraticTo(
            startX + span * 0.55f,
            noteY + yOffset + lift,
            endX,
            noteY + yOffset
        )
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = (strokeW * 1.35f).coerceAtLeast(2.0f), cap = StrokeCap.Round)
    )
}
