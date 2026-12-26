package pl.muzyk.app.engine

import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.PerformanceResult
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.model.ScoreNote
import pl.muzyk.app.model.SongProgress
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class TrainingStep(
    val measureIndex: Int,
    val startBeat: Double,
    val notes: List<ScoreNote>,
    val requiredMidis: Set<Int>
)

data class TrainingSnapshot(
    val currentMeasureIndex: Int,
    val endMeasureIndex: Int,
    val currentStepIndexInMeasure: Int,
    val totalStepsInMeasure: Int,
    val currentStepRequiredMidis: Set<Int>,
    val satisfiedMidisInCurrentStep: Set<Int>,
    val noteStates: Map<Int, NoteEvalState>,
    val completedMeasuresCount: Int,
    val isFinished: Boolean
)

data class NormalSnapshot(
    val noteStates: Map<Int, NoteEvalState>,
    val hitCount: Int,
    val missedCount: Int,
    val pendingCount: Int,
    val totalTargetNotes: Int,
    val extraWrongHits: Int,
    val currentPercent: Int
)

data class CalibrationResult(
    val medianMs: Long,
    val avgMs: Long,
    val recommendedToleranceMs: Int
)

object CalibrationCalculator {
    fun computeFromTrialsMs(trialsMs: List<Long>): CalibrationResult {
        val cleaned = trialsMs.map { it.coerceIn(60L, 800L) }.sorted()
        if (cleaned.isEmpty()) return CalibrationResult(240L, 240L, 240)
        val mid = cleaned.size / 2
        val median = if (cleaned.size % 2 == 1) cleaned[mid] else (cleaned[mid - 1] + cleaned[mid]) / 2L
        val avg = cleaned.sum() / cleaned.size
        val recommended = (median * 0.90).roundToInt().coerceIn(200, 380)
        return CalibrationResult(median, avg, recommended)
    }
}

class PerformanceEvaluator(
    val score: ParsedScore,
    hitWindowMs: Long = DEFAULT_HIT_WINDOW_MS // 200L, coerced in 180L..220L
) {
    val hitWindowMs: Long = hitWindowMs.coerceIn(MIN_HIT_WINDOW_MS, MAX_HIT_WINDOW_MS)

    companion object {
        const val DEFAULT_HIT_WINDOW_MS: Long = 200L
        const val EXTRA_WRONG_HIT_PENALTY_WEIGHT: Double = 1.0
        const val SIMULTANEOUS_BEAT_EPSILON: Double = 0.02
        private const val MIN_HIT_WINDOW_MS: Long = 180L
        private const val MAX_HIT_WINDOW_MS: Long = 220L
    }

    private val lock = Any()

    // ---- Training mode state ----
    private var trainingHand: HandSelection = HandSelection.BOTH
    private var trainingStartMeasure: Int = 0
    private var trainingEndMeasure: Int = (score.measures.size - 1).coerceAtLeast(0)
    private var trainingStepsByMeasure: Map<Int, List<TrainingStep>> = emptyMap()
    private val trainingNoteStates: MutableMap<Int, NoteEvalState> = linkedMapOf()
    private var trainingCurrentMeasure: Int = 0
    private var trainingCurrentStepIndex: Int = 0
    private val trainingSatisfiedMidis: MutableSet<Int> = linkedSetOf()
    private var trainingFinished: Boolean = true

    // ---- Normal mode state ----
    private var normalHand: HandSelection = HandSelection.BOTH
    private var normalBpmScale: Float = 1.0f
    private var normalStartMeasure: Int = 0
    private var normalEndMeasure: Int = (score.measures.size - 1).coerceAtLeast(0)
    private var normalTargetNotes: List<ScoreNote> = emptyList()
    private val normalNoteStates: MutableMap<Int, NoteEvalState> = linkedMapOf()
    private var extraWrongHits: Int = 0
    private var normalEarlyWindowMs: Long = this.hitWindowMs
    private var normalLateWindowMs: Long = this.hitWindowMs
    private var normalTimingOffsetMs: Long = 0L

    fun configureTiming(
        earlyWindowMs: Long,
        lateWindowMs: Long,
        timingOffsetMs: Long = 0L
    ) = synchronized(lock) {
        normalEarlyWindowMs = earlyWindowMs.coerceIn(180L, 460L)
        normalLateWindowMs = lateWindowMs.coerceIn(180L, 400L)
        normalTimingOffsetMs = timingOffsetMs.coerceIn(-250L, 250L)
    }

    private fun signedBeatToMs(beat: Double, bpmScale: Float): Long {
        if (beat >= 0.0) return score.beatToMs(beat, bpmScale)
        val scale = bpmScale.coerceIn(0.25f, 2.5f).toDouble()
        val msPerQuarter = 60_000.0 / (score.baseBpm.coerceAtLeast(30) * scale)
        return (beat * msPerQuarter).roundToLong()
    }

    // ---- Shared configuration / target filtering ----
    fun targetNotesFor(
        hand: HandSelection,
        startMeasureIndex: Int,
        endMeasureIndex: Int
    ): List<ScoreNote> {
        if (score.measures.isEmpty()) return emptyList()
        val (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endMeasureIndex)
        return score.playableNotes
            .filter { note ->
                note.isPlayableAttack &&
                    note.matchesHand(hand, score.hasTwoHands) &&
                    note.measureIndex in clampedStart..clampedEnd
            }
            .sortedWith(compareBy<ScoreNote> { it.startBeat }.thenBy { it.id })
    }

    // ---- Training Mode (Trening: bar-by-bar) ----
    fun startTraining(
        hand: HandSelection,
        startMeasureIndex: Int = 0,
        endMeasureIndex: Int = (score.measures.size - 1).coerceAtLeast(0)
    ): TrainingSnapshot = synchronized(lock) {
        val (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endMeasureIndex)
        trainingHand = hand
        trainingStartMeasure = clampedStart
        trainingEndMeasure = clampedEnd

        val targetNotes = targetNotesFor(hand, clampedStart, clampedEnd)
        trainingNoteStates.clear()
        for (note in targetNotes) {
            trainingNoteStates[note.id] = NoteEvalState.PENDING
        }

        val notesByMeasure = targetNotes.groupBy { it.measureIndex }
        val stepsMap = linkedMapOf<Int, List<TrainingStep>>()
        for (m in clampedStart..clampedEnd) {
            val measureNotes = notesByMeasure[m].orEmpty()
            if (measureNotes.isNotEmpty()) {
                stepsMap[m] = groupIntoTrainingSteps(m, measureNotes)
            }
        }
        trainingStepsByMeasure = stepsMap

        trainingSatisfiedMidis.clear()
        trainingCurrentStepIndex = 0
        positionTrainingAtOrAfter(clampedStart)
        buildTrainingSnapshotLocked()
    }

    fun jumpTrainingToMeasure(measureIndex: Int): TrainingSnapshot = synchronized(lock) {
        val clampedTarget = measureIndex.coerceIn(trainingStartMeasure, trainingEndMeasure)
        trainingSatisfiedMidis.clear()
        trainingCurrentStepIndex = 0

        for (m in clampedTarget..trainingEndMeasure) {
            val steps = trainingStepsByMeasure[m].orEmpty()
            for (step in steps) {
                for (note in step.notes) {
                    trainingNoteStates[note.id] = NoteEvalState.PENDING
                }
            }
        }

        positionTrainingAtOrAfter(clampedTarget)
        buildTrainingSnapshotLocked()
    }

    /**
     * Processes a MIDI Note-On in Training mode.
     * - Matching a required MIDI in the current step marks matching note(s) in that step HIT.
     * - Wrong keys do NOT advance the step and do NOT interrupt/fail the run.
     * - Completing all required MIDIs of the current step advances to the next step (or next non-empty measure).
     */
    fun onTrainingNoteOn(midi: Int): TrainingSnapshot = synchronized(lock) {
        if (trainingFinished) return@synchronized buildTrainingSnapshotLocked()

        val stepsInMeasure = trainingStepsByMeasure[trainingCurrentMeasure].orEmpty()
        val currentStep = stepsInMeasure.getOrNull(trainingCurrentStepIndex)
            ?: return@synchronized buildTrainingSnapshotLocked()

        if (midi !in currentStep.requiredMidis) {
            return@synchronized buildTrainingSnapshotLocked()
        }

        trainingSatisfiedMidis.add(midi)
        for (note in currentStep.notes) {
            if (note.midi == midi) {
                trainingNoteStates[note.id] = NoteEvalState.HIT
            }
        }

        if (trainingSatisfiedMidis.containsAll(currentStep.requiredMidis)) {
            trainingSatisfiedMidis.clear()
            val nextStepIndex = trainingCurrentStepIndex + 1
            if (nextStepIndex < stepsInMeasure.size) {
                trainingCurrentStepIndex = nextStepIndex
            } else {
                trainingCurrentStepIndex = 0
                val nextMeasure = findNextNonEmptyMeasure(trainingCurrentMeasure + 1)
                if (nextMeasure != null) {
                    trainingCurrentMeasure = nextMeasure
                } else {
                    trainingFinished = true
                }
            }
        }

        buildTrainingSnapshotLocked()
    }

    fun trainingSnapshot(): TrainingSnapshot = synchronized(lock) {
        buildTrainingSnapshotLocked()
    }

    // ---- Normal Mode (Tryb Normalny: real-time steady tempo) ----
    fun startNormal(
        hand: HandSelection,
        bpmScale: Float = 1.0f,
        startMeasureIndex: Int = 0,
        endMeasureIndex: Int = (score.measures.size - 1).coerceAtLeast(0)
    ): NormalSnapshot = synchronized(lock) {
        val (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endMeasureIndex)
        normalHand = hand
        normalBpmScale = bpmScale
        normalStartMeasure = clampedStart
        normalEndMeasure = clampedEnd
        normalTargetNotes = targetNotesFor(hand, clampedStart, clampedEnd)
        normalNoteStates.clear()
        for (note in normalTargetNotes) {
            normalNoteStates[note.id] = NoteEvalState.PENDING
        }
        extraWrongHits = 0
        buildNormalSnapshotLocked()
    }

    /**
     * Processes a MIDI Note-On at `playheadBeat` in Normal mode.
     * - Matches earliest PENDING target note with `note.midi == midi` whose scheduled time
     *   `score.beatToMs(note.startBeat, bpmScale)` is within `±hitWindowMs` of `score.beatToMs(playheadBeat, bpmScale)`.
     * - Marks matched note `HIT`; if no note matches, increments `extraWrongHits` (gentle penalty).
     * - Never interrupts playback.
     */
    fun onNormalNoteOn(midi: Int, playheadBeat: Double): NormalSnapshot = synchronized(lock) {
        val evalTimeMs = signedBeatToMs(playheadBeat, normalBpmScale) + normalTimingOffsetMs
        val matched = normalTargetNotes
            .asSequence()
            .filter { note ->
                val deltaMs = evalTimeMs - score.beatToMs(note.startBeat, normalBpmScale)
                normalNoteStates[note.id] == NoteEvalState.PENDING &&
                    note.midi == midi &&
                    deltaMs in -normalEarlyWindowMs..normalLateWindowMs
            }
            .minWithOrNull(compareBy<ScoreNote> { it.startBeat }.thenBy { it.id })

        if (matched != null) {
            normalNoteStates[matched.id] = NoteEvalState.HIT
        } else {
            extraWrongHits += 1
        }
        buildNormalSnapshotLocked()
    }

    /**
     * Advances playhead and transitions any PENDING target note whose scheduled time + normalLateWindowMs < evalTimeMs
     * to `NoteEvalState.MISSED`.
     */
    fun updateNormalPlayhead(playheadBeat: Double): NormalSnapshot = synchronized(lock) {
        val evalTimeMs = signedBeatToMs(playheadBeat, normalBpmScale) + normalTimingOffsetMs
        for (note in normalTargetNotes) {
            if (normalNoteStates[note.id] == NoteEvalState.PENDING) {
                val noteTimeMs = score.beatToMs(note.startBeat, normalBpmScale)
                if (evalTimeMs > noteTimeMs + normalLateWindowMs) {
                    normalNoteStates[note.id] = NoteEvalState.MISSED
                }
            }
        }
        buildNormalSnapshotLocked()
    }

    /**
     * Marks any remaining PENDING target notes as MISSED and builds the final PerformanceResult
     * via `ProgressionRules.buildPerformanceResult(...)`.
     */
    fun finishNormal(
        catalog: CatalogData,
        beforeProgress: Map<String, SongProgress>
    ): PerformanceResult {
        val snapshot: NormalSnapshot
        val hand: HandSelection
        val bpmScale: Float
        val startMeasure: Int
        val endMeasure: Int
        synchronized(lock) {
            for (note in normalTargetNotes) {
                if (normalNoteStates[note.id] == NoteEvalState.PENDING) {
                    normalNoteStates[note.id] = NoteEvalState.MISSED
                }
            }
            snapshot = buildNormalSnapshotLocked()
            hand = normalHand
            bpmScale = normalBpmScale
            startMeasure = normalStartMeasure
            endMeasure = normalEndMeasure
        }
        return ProgressionRules.buildPerformanceResult(
            catalog = catalog,
            songId = score.songId,
            percent = snapshot.currentPercent,
            hitCount = snapshot.hitCount,
            totalNotes = snapshot.totalTargetNotes,
            extraWrongHits = snapshot.extraWrongHits,
            mode = PlayMode.NORMAL,
            hand = hand,
            hasTwoHands = score.hasTwoHands,
            bpmScale = bpmScale,
            startMeasureIndex = startMeasure,
            endMeasureIndex = endMeasure,
            totalMeasures = score.measures.size,
            beforeProgress = beforeProgress
        )
    }

    fun normalSnapshot(): NormalSnapshot = synchronized(lock) {
        buildNormalSnapshotLocked()
    }

    // ---- Internal helpers ----
    private fun buildTrainingSnapshotLocked(): TrainingSnapshot {
        val stepsInCurrent = if (trainingFinished) {
            emptyList()
        } else {
            trainingStepsByMeasure[trainingCurrentMeasure].orEmpty()
        }
        val currentStep = if (trainingFinished) {
            null
        } else {
            stepsInCurrent.getOrNull(trainingCurrentStepIndex)
        }
        val completedMeasures = countCompletedNonEmptyMeasures()

        return TrainingSnapshot(
            currentMeasureIndex = trainingCurrentMeasure,
            endMeasureIndex = trainingEndMeasure,
            currentStepIndexInMeasure = if (trainingFinished) 0 else trainingCurrentStepIndex,
            totalStepsInMeasure = stepsInCurrent.size,
            currentStepRequiredMidis = currentStep?.requiredMidis?.toSet() ?: emptySet(),
            satisfiedMidisInCurrentStep = if (trainingFinished) emptySet() else trainingSatisfiedMidis.toSet(),
            noteStates = trainingNoteStates.toMap(),
            completedMeasuresCount = completedMeasures,
            isFinished = trainingFinished
        )
    }

    private fun buildNormalSnapshotLocked(): NormalSnapshot {
        var hitCount = 0
        var missedCount = 0
        var pendingCount = 0
        for (state in normalNoteStates.values) {
            when (state) {
                NoteEvalState.HIT -> hitCount += 1
                NoteEvalState.MISSED -> missedCount += 1
                NoteEvalState.PENDING -> pendingCount += 1
            }
        }
        val total = normalTargetNotes.size
        val percent = if (total == 0) {
            if (extraWrongHits == 0) 100 else 0
        } else {
            val raw = (((hitCount - extraWrongHits * EXTRA_WRONG_HIT_PENALTY_WEIGHT) / total.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
            if (hitCount < total || extraWrongHits > 0) minOf(raw, 99) else raw
        }
        return NormalSnapshot(
            noteStates = normalNoteStates.toMap(),
            hitCount = hitCount,
            missedCount = missedCount,
            pendingCount = pendingCount,
            totalTargetNotes = total,
            extraWrongHits = extraWrongHits,
            currentPercent = percent
        )
    }
    private fun clampMeasureRange(startMeasureIndex: Int, endMeasureIndex: Int): Pair<Int, Int> {
        val maxMeasure = (score.measures.size - 1).coerceAtLeast(0)
        val clampedStart = startMeasureIndex.coerceIn(0, maxMeasure)
        val clampedEnd = endMeasureIndex.coerceIn(clampedStart, maxMeasure)
        return clampedStart to clampedEnd
    }

    private fun groupIntoTrainingSteps(measureIndex: Int, notes: List<ScoreNote>): List<TrainingStep> {
        if (notes.isEmpty()) return emptyList()
        val steps = mutableListOf<TrainingStep>()
        var currentGroup = mutableListOf<ScoreNote>()
        var anchorBeat = notes.first().startBeat

        for (note in notes) {
            if (currentGroup.isEmpty()) {
                currentGroup.add(note)
                anchorBeat = note.startBeat
            } else if (abs(note.startBeat - anchorBeat) <= SIMULTANEOUS_BEAT_EPSILON) {
                currentGroup.add(note)
            } else {
                steps.add(
                    TrainingStep(
                        measureIndex = measureIndex,
                        startBeat = anchorBeat,
                        notes = currentGroup.toList(),
                        requiredMidis = currentGroup.map { it.midi }.toSet()
                    )
                )
                currentGroup = mutableListOf(note)
                anchorBeat = note.startBeat
            }
        }
        if (currentGroup.isNotEmpty()) {
            steps.add(
                TrainingStep(
                    measureIndex = measureIndex,
                    startBeat = anchorBeat,
                    notes = currentGroup.toList(),
                    requiredMidis = currentGroup.map { it.midi }.toSet()
                )
            )
        }
        return steps
    }

    private fun findNextNonEmptyMeasure(fromMeasure: Int): Int? {
        for (m in fromMeasure..trainingEndMeasure) {
            if (!trainingStepsByMeasure[m].isNullOrEmpty()) {
                return m
            }
        }
        return null
    }

    private fun positionTrainingAtOrAfter(fromMeasure: Int) {
        val next = findNextNonEmptyMeasure(fromMeasure)
        if (next != null) {
            trainingCurrentMeasure = next
            trainingCurrentStepIndex = 0
            trainingFinished = false
        } else {
            trainingCurrentMeasure = trainingEndMeasure
            trainingCurrentStepIndex = 0
            trainingFinished = true
        }
    }

    private fun countCompletedNonEmptyMeasures(): Int {
        var count = 0
        for ((_, steps) in trainingStepsByMeasure) {
            if (steps.isNotEmpty() && steps.all { step ->
                    step.notes.all { note -> trainingNoteStates[note.id] == NoteEvalState.HIT }
                }
            ) {
                count += 1
            }
        }
        return count
    }
}
