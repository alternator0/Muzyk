package pl.muzyk.app.model

import kotlin.math.roundToLong

enum class ClefKind { TREBLE, BASS }

enum class HandSelection(val labelPl: String) {
    LEFT("Lewa"),
    BOTH("Obie"),
    RIGHT("Prawa")
}

enum class PlayMode(val labelPl: String) {
    PRACTICE("Trening"),
    NORMAL("Normalny"),
    LISTEN("Odsłuch")
}

enum class NoteEvalState {
    PENDING,
    HIT,
    MISSED
}

enum class NoteDurationType {
    WHOLE,
    HALF,
    QUARTER,
    EIGHTH,
    SIXTEENTH,
    THIRTY_SECOND
}

data class TimeSignature(
    val beats: Int = 4,
    val beatType: Int = 4
) {
    /** Number of quarter-note beats per measure (e.g. 4/4 -> 4.0, 3/4 -> 3.0, 6/8 -> 3.0, 2/4 -> 2.0). */
    val quarterBeatsPerMeasure: Double
        get() = beats * (4.0 / beatType.coerceAtLeast(1))

    val label: String get() = "$beats/$beatType"
}

/**
 * Single musical event (note or rest) inside an unrolled, linear score timeline.
 * All beats are normalized to quarter-note units so scrolling, audio, and MIDI evaluation share one clock.
 */
data class ScoreNote(
    val id: Int,
    val measureIndex: Int,
    /** 1 = Right Hand (Treble), 2 = Left Hand (Bass). */
    val staff: Int,
    val voice: Int = 1,
    val isRest: Boolean = false,
    val isChordMember: Boolean = false,
    val step: Char = 'C',
    val alter: Int = 0,
    val octave: Int = 4,
    /** MIDI note number (0..127), or -1 if rest. */
    val midi: Int = -1,
    /** Diatonic staff position (`octave * 7 + letterIndex`, where C4 = 28). */
    val staffPosition: Int = 28,
    val startBeatInMeasure: Double = 0.0,
    val startBeat: Double = 0.0,
    val durationBeats: Double = 1.0,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 500L,
    val noteType: NoteDurationType = NoteDurationType.QUARTER,
    val dotted: Boolean = false,
    val tieStart: Boolean = false,
    val tieStop: Boolean = false
) {
    /** True if this note requires a fresh key strike (not a rest and not the tied continuation of a prior note). */
    val isPlayableAttack: Boolean
        get() = !isRest && !tieStop && midi in 0..127

    fun matchesHand(hand: HandSelection, hasTwoHands: Boolean): Boolean {
        if (!hasTwoHands) return true
        return when (hand) {
            HandSelection.BOTH -> true
            HandSelection.RIGHT -> staff == 1
            HandSelection.LEFT -> staff == 2
        }
    }
}

data class ScoreMeasure(
    val index: Int,
    val displayNumber: Int,
    val originalMeasureNumber: Int,
    val fifths: Int,
    val timeSignature: TimeSignature,
    val bpm: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val startTimeMs: Long,
    val durationMs: Long,
    val notes: List<ScoreNote>
)

data class ParsedScore(
    val songId: String,
    val title: String,
    val composer: String,
    val baseBpm: Int,
    val hasTwoHands: Boolean,
    val initialFifths: Int,
    val initialTimeSignature: TimeSignature,
    val measures: List<ScoreMeasure>,
    val allNotes: List<ScoreNote>,
    val totalBeats: Double,
    val totalDurationMs: Long
) {
    val playableNotes: List<ScoreNote> = allNotes.filter { it.isPlayableAttack }

    val durationSec: Int
        get() = ((totalDurationMs + 500L) / 1000L).toInt().coerceAtLeast(1)

    fun formattedDuration(): String = formatSecondsAsMinSec(durationSec)

    fun playableNotesForHand(hand: HandSelection): List<ScoreNote> =
        playableNotes.filter { it.matchesHand(hand, hasTwoHands) }

    fun playableNotesInRange(
        hand: HandSelection,
        startMeasureIndex: Int,
        endMeasureIndex: Int
    ): List<ScoreNote> = playableNotes.filter {
        it.measureIndex in startMeasureIndex..endMeasureIndex && it.matchesHand(hand, hasTwoHands)
    }

    /** Converts a quarter-note beat position into elapsed ms at the given tempo scale (1.0f = base BPM). */
    fun beatToMs(beat: Double, bpmScale: Float = 1f): Long {
        val scale = bpmScale.coerceIn(0.25f, 2.5f).toDouble()
        if (measures.isEmpty()) return 0L
        val clampedBeat = beat.coerceIn(0.0, totalBeats)
        val m = measures.lastOrNull { it.startBeat <= clampedBeat + 1e-6 } ?: measures.first()
        val deltaBeats = (clampedBeat - m.startBeat).coerceAtLeast(0.0)
        val msPerQuarter = 60_000.0 / m.bpm.coerceAtLeast(30)
        val baseMs = m.startTimeMs + deltaBeats * msPerQuarter
        return (baseMs / scale).roundToLong()
    }

    /** Converts elapsed ms (at `bpmScale`) into quarter-note beat position. */
    fun msToBeat(ms: Long, bpmScale: Float = 1f): Double {
        val scale = bpmScale.coerceIn(0.25f, 2.5f).toDouble()
        if (measures.isEmpty()) return 0.0
        val baseMs = (ms.coerceAtLeast(0L) * scale).coerceAtMost(totalDurationMs.toDouble())
        val m = measures.lastOrNull { it.startTimeMs <= baseMs + 0.5 } ?: measures.first()
        val deltaMs = (baseMs - m.startTimeMs).coerceAtLeast(0.0)
        val msPerQuarter = 60_000.0 / m.bpm.coerceAtLeast(30)
        return (m.startBeat + deltaMs / msPerQuarter).coerceIn(0.0, totalBeats)
    }

    companion object {
        fun formatSecondsAsMinSec(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            val mins = safe / 60
            val secs = safe % 60
            return "$mins:${secs.toString().padStart(2, '0')}"
        }
    }
}
