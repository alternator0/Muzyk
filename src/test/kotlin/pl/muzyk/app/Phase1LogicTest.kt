package pl.muzyk.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.muzyk.app.audio.MuzykSeqCue
import pl.muzyk.app.audio.MuzykSeqCueKind
import pl.muzyk.app.audio.MuzykSeqProgram
import pl.muzyk.app.audio.SongAudioPlayer
import pl.muzyk.app.data.AppUpdateManager
import pl.muzyk.app.data.CatalogRepository
import pl.muzyk.app.engine.CalibrationCalculator
import pl.muzyk.app.engine.PerformanceEvaluator
import pl.muzyk.app.engine.PlayTimeTracker
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.ConfettiKind
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.NoteDurationType
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.ScoreMeasure
import pl.muzyk.app.model.ScoreNote
import pl.muzyk.app.model.SongEntry
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.model.TimeSignature
import pl.muzyk.app.musicxml.MusicXmlParser
import pl.muzyk.app.ui.components.buildTieChainRootMap
import pl.muzyk.app.ui.components.resolveNoteEvalState
import pl.muzyk.app.ui.theme.MuzykThemeRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class Phase1LogicTest {

    private fun assetsCatalogDir(): File {
        val candidates = listOf(
            File("src/main/resources/catalog"),
            File("/mnt/dane/Muzyk/src/main/resources/catalog")
        )
        return candidates.first { it.exists() }
    }

    private fun loadCatalog(): CatalogData {
        val json = File(assetsCatalogDir(), "catalog.json").readText(Charsets.UTF_8)
        return CatalogRepository.parseCatalogJson(json)
    }

    private fun loadScore(relativePath: String, songId: String): ParsedScore {
        val xmlFile = File(assetsCatalogDir(), relativePath)
        return MusicXmlParser.parseBytes(
            bytes = xmlFile.readBytes(),
            fileName = relativePath,
            songId = songId
        )
    }

    private data class SpecNote(
        val measureIndex: Int,
        val staff: Int = 1,
        val beatInMeasure: Double,
        val midi: Int,
        val isRest: Boolean = false,
        val tieStart: Boolean = false,
        val tieStop: Boolean = false,
        val durationBeats: Double = 1.0
    )

    private fun buildTestScore(
        songId: String = "lvl03_01",
        bpm: Int = 60,
        hasTwoHands: Boolean = true,
        measureCount: Int = 4,
        beatsPerMeasure: Int = 4,
        specs: List<SpecNote>
    ): ParsedScore {
        val msPerBeat = 60_000.0 / bpm
        val timeSig = TimeSignature(beats = beatsPerMeasure, beatType = 4)
        val notesByMeasure = specs.groupBy { it.measureIndex }
        val allNotes = mutableListOf<ScoreNote>()
        val measures = mutableListOf<ScoreMeasure>()
        var nextId = 1

        for (m in 0 until measureCount) {
            val mStartBeat = m * beatsPerMeasure.toDouble()
            val mStartMs = (mStartBeat * msPerBeat).toLong()
            val mDurationMs = (beatsPerMeasure * msPerBeat).toLong()
            val mNotes = notesByMeasure[m].orEmpty().map { spec ->
                val globalBeat = mStartBeat + spec.beatInMeasure
                ScoreNote(
                    id = nextId++,
                    measureIndex = m,
                    staff = spec.staff,
                    voice = spec.staff,
                    isRest = spec.isRest,
                    midi = if (spec.isRest) -1 else spec.midi,
                    startBeatInMeasure = spec.beatInMeasure,
                    startBeat = globalBeat,
                    durationBeats = spec.durationBeats,
                    startTimeMs = (globalBeat * msPerBeat).toLong(),
                    durationMs = (spec.durationBeats * msPerBeat).toLong(),
                    noteType = NoteDurationType.QUARTER,
                    tieStart = spec.tieStart,
                    tieStop = spec.tieStop
                )
            }
            allNotes.addAll(mNotes)
            measures.add(
                ScoreMeasure(
                    index = m,
                    displayNumber = m + 1,
                    originalMeasureNumber = m + 1,
                    fifths = 0,
                    timeSignature = timeSig,
                    bpm = bpm,
                    startBeat = mStartBeat,
                    durationBeats = beatsPerMeasure.toDouble(),
                    startTimeMs = mStartMs,
                    durationMs = mDurationMs,
                    notes = mNotes
                )
            )
        }

        val totalBeats = measureCount * beatsPerMeasure.toDouble()
        return ParsedScore(
            songId = songId,
            title = "Test Score",
            composer = "Test",
            baseBpm = bpm,
            hasTwoHands = hasTwoHands,
            initialFifths = 0,
            initialTimeSignature = timeSig,
            measures = measures,
            allNotes = allNotes,
            totalBeats = totalBeats,
            totalDurationMs = (totalBeats * msPerBeat).toLong()
        )
    }

    // -------------------------------------------------------------------------
    // 1. PerformanceEvaluator — Training mode
    // -------------------------------------------------------------------------

    @Test
    fun trainingModeGroupsChordsIgnoresWrongKeysAndAdvancesBars() {
        val score = buildTestScore(
            hasTwoHands = false,
            measureCount = 2,
            specs = listOf(
                // Measure 0, step 0: single note C4 (60)
                SpecNote(measureIndex = 0, beatInMeasure = 0.0, midi = 60),
                // Measure 0, step 1: 3-note chord (E4=64, G4=67, C5=72) with tiny beat offset <= 0.02
                SpecNote(measureIndex = 0, beatInMeasure = 1.0, midi = 64),
                SpecNote(measureIndex = 0, beatInMeasure = 1.01, midi = 67),
                SpecNote(measureIndex = 0, beatInMeasure = 1.0, midi = 72),
                // Measure 1, step 0: single note D4 (62)
                SpecNote(measureIndex = 1, beatInMeasure = 0.0, midi = 62)
            )
        )
        val evaluator = PerformanceEvaluator(score)
        var snap = evaluator.startTraining(HandSelection.RIGHT)

        assertFalse(snap.isFinished)
        assertEquals(0, snap.currentMeasureIndex)
        assertEquals(0, snap.currentStepIndexInMeasure)
        assertEquals(2, snap.totalStepsInMeasure)
        assertEquals(setOf(60), snap.currentStepRequiredMidis)

        // Wrong key does not advance step or fail
        snap = evaluator.onTrainingNoteOn(61)
        assertEquals(0, snap.currentMeasureIndex)
        assertEquals(0, snap.currentStepIndexInMeasure)
        assertTrue(snap.satisfiedMidisInCurrentStep.isEmpty())

        // Correct single note advances to chord step
        snap = evaluator.onTrainingNoteOn(60)
        assertEquals(0, snap.currentMeasureIndex)
        assertEquals(1, snap.currentStepIndexInMeasure)
        assertEquals(setOf(64, 67, 72), snap.currentStepRequiredMidis)

        // Partial chord notes + wrong key keep us on step 1 until all 3 pitches are played
        snap = evaluator.onTrainingNoteOn(64)
        assertEquals(1, snap.currentStepIndexInMeasure)
        assertEquals(setOf(64), snap.satisfiedMidisInCurrentStep)

        snap = evaluator.onTrainingNoteOn(65) // wrong key
        assertEquals(1, snap.currentStepIndexInMeasure)
        assertEquals(setOf(64), snap.satisfiedMidisInCurrentStep)

        snap = evaluator.onTrainingNoteOn(72)
        assertEquals(1, snap.currentStepIndexInMeasure)
        assertEquals(setOf(64, 72), snap.satisfiedMidisInCurrentStep)

        // Final pitch in chord completes bar 0 and automatically advances to bar 1
        snap = evaluator.onTrainingNoteOn(67)
        assertEquals(1, snap.currentMeasureIndex)
        assertEquals(0, snap.currentStepIndexInMeasure)
        assertEquals(1, snap.completedMeasuresCount)
        assertEquals(setOf(62), snap.currentStepRequiredMidis)
        assertTrue(snap.satisfiedMidisInCurrentStep.isEmpty())

        // Completing bar 1 finishes Training
        snap = evaluator.onTrainingNoteOn(62)
        assertTrue(snap.isFinished)
        assertEquals(2, snap.completedMeasuresCount)
        assertTrue(snap.noteStates.values.all { it == NoteEvalState.HIT })
    }

    @Test
    fun trainingModeSkipsEmptyBarsForSelectedHandAndSkipsTieStops() {
        val score = buildTestScore(
            hasTwoHands = true,
            measureCount = 4,
            specs = listOf(
                // Bar 0: only LH (staff 2) -> empty for RIGHT
                SpecNote(measureIndex = 0, staff = 2, beatInMeasure = 0.0, midi = 48),
                // Bar 1: RH note tied into Bar 2 (tieStart in bar 1, tieStop in bar 2)
                SpecNote(measureIndex = 1, staff = 1, beatInMeasure = 0.0, midi = 64, tieStart = true),
                // Bar 2: only tieStop on RH -> empty playable attacks for RIGHT
                SpecNote(measureIndex = 2, staff = 1, beatInMeasure = 0.0, midi = 64, tieStop = true),
                // Bar 3: RH note G4 (67)
                SpecNote(measureIndex = 3, staff = 1, beatInMeasure = 0.0, midi = 67)
            )
        )
        val evaluator = PerformanceEvaluator(score)
        var snap = evaluator.startTraining(HandSelection.RIGHT)

        // Skips empty bar 0 directly to bar 1
        assertEquals(1, snap.currentMeasureIndex)
        assertEquals(setOf(64), snap.currentStepRequiredMidis)
        assertEquals(2, snap.noteStates.size) // only bar 1 and bar 3 RH notes

        // Playing bar 1 skips bar 2 (tieStop-only) directly to bar 3
        snap = evaluator.onTrainingNoteOn(64)
        assertEquals(3, snap.currentMeasureIndex)
        assertEquals(setOf(67), snap.currentStepRequiredMidis)

        snap = evaluator.onTrainingNoteOn(67)
        assertTrue(snap.isFinished)

        // Also verify real MusicXML asset lvl05_03.musicxml excludes tieStop notes
        val polana = loadScore("songs/lvl05_03.musicxml", "lvl05_03")
        assertTrue(polana.allNotes.any { it.tieStop })
        val polanaEval = PerformanceEvaluator(polana)
        val targetsBoth = polanaEval.targetNotesFor(HandSelection.BOTH, 0, polana.measures.lastIndex)
        assertTrue("tieStop notes must be excluded from targets", targetsBoth.none { it.tieStop })
        assertEquals(polana.playableNotes.size, targetsBoth.size)
    }

    @Test
    fun trainingModeHandFilteringOnTwoHandMusicXmlScores() {
        val walc = loadScore("songs/lvl03_01.musicxml", "lvl03_01")
        val eval = PerformanceEvaluator(walc)
        val lastIdx = walc.measures.lastIndex

        val rhNotes = eval.targetNotesFor(HandSelection.RIGHT, 0, lastIdx)
        val lhNotes = eval.targetNotesFor(HandSelection.LEFT, 0, lastIdx)
        val bothNotes = eval.targetNotesFor(HandSelection.BOTH, 0, lastIdx)

        assertTrue(rhNotes.isNotEmpty())
        assertTrue(lhNotes.isNotEmpty())
        assertTrue(rhNotes.all { it.staff == 1 })
        assertTrue(lhNotes.all { it.staff == 2 })
        assertEquals(rhNotes.size + lhNotes.size, bothNotes.size)

        // In lvl03_01 bar 0, RH starts with E4 (64) and LH starts with C3 (48) on beat 0 -> grouped into 1 step in BOTH
        val snapBoth = eval.startTraining(HandSelection.BOTH)
        assertEquals(0, snapBoth.currentMeasureIndex)
        assertEquals(setOf(64, 48), snapBoth.currentStepRequiredMidis)

        val snapLeft = eval.startTraining(HandSelection.LEFT)
        assertEquals(0, snapLeft.currentMeasureIndex)
        assertEquals(setOf(48), snapLeft.currentStepRequiredMidis)

        val snapRight = eval.startTraining(HandSelection.RIGHT)
        assertEquals(0, snapRight.currentMeasureIndex)
        assertEquals(setOf(64), snapRight.currentStepRequiredMidis)
    }

    @Test
    fun trainingJumpToMeasureClampsResetsClearsAndFinishedIsSafeNoOp() {
        val score = buildTestScore(
            hasTwoHands = true,
            measureCount = 5,
            specs = listOf(
                SpecNote(measureIndex = 0, staff = 1, beatInMeasure = 0.0, midi = 60),
                SpecNote(measureIndex = 1, staff = 1, beatInMeasure = 0.0, midi = 62),
                // Bar 2: empty for RIGHT (LH only)
                SpecNote(measureIndex = 2, staff = 2, beatInMeasure = 0.0, midi = 48),
                // Bar 3: chord on RIGHT
                SpecNote(measureIndex = 3, staff = 1, beatInMeasure = 0.0, midi = 64),
                SpecNote(measureIndex = 3, staff = 1, beatInMeasure = 0.0, midi = 67)
                // Bar 4: completely empty
            )
        )
        val evaluator = PerformanceEvaluator(score)
        evaluator.startTraining(HandSelection.RIGHT)

        // Complete bar 0 and bar 1, then partially satisfy bar 3 chord
        evaluator.onTrainingNoteOn(60)
        evaluator.onTrainingNoteOn(62)
        var snap = evaluator.onTrainingNoteOn(64)
        assertEquals(3, snap.currentMeasureIndex)
        assertEquals(setOf(64), snap.satisfiedMidisInCurrentStep)

        // Jump to bar 1: bar 0 remains HIT, bars >= 1 reset to PENDING, partial chord cleared
        snap = evaluator.jumpTrainingToMeasure(1)
        assertFalse(snap.isFinished)
        assertEquals(1, snap.currentMeasureIndex)
        assertEquals(0, snap.currentStepIndexInMeasure)
        assertTrue(snap.satisfiedMidisInCurrentStep.isEmpty())
        assertEquals(1, snap.completedMeasuresCount)
        val bar0NoteId = score.measures[0].notes.first().id
        val bar1NoteId = score.measures[1].notes.first().id
        val bar3NoteIds = score.measures[3].notes.map { it.id }
        assertEquals(NoteEvalState.HIT, snap.noteStates[bar0NoteId])
        assertEquals(NoteEvalState.PENDING, snap.noteStates[bar1NoteId])
        assertTrue(bar3NoteIds.all { snap.noteStates[it] == NoteEvalState.PENDING })

        // Jump below range clamps to 0 and resets bar 0 as well
        snap = evaluator.jumpTrainingToMeasure(-10)
        assertEquals(0, snap.currentMeasureIndex)
        assertEquals(NoteEvalState.PENDING, snap.noteStates[bar0NoteId])
        assertEquals(0, snap.completedMeasuresCount)

        // Jump onto empty bar 2 skips forward to bar 3
        snap = evaluator.jumpTrainingToMeasure(2)
        assertEquals(3, snap.currentMeasureIndex)
        assertEquals(setOf(64, 67), snap.currentStepRequiredMidis)

        // Jump past last non-empty bar (onto empty bar 4 / clamped 99 -> 4) finishes safely
        snap = evaluator.jumpTrainingToMeasure(99)
        assertTrue(snap.isFinished)

        // Re-jump to bar 3, finish normally, and verify onTrainingNoteOn is a safe no-op when finished
        evaluator.jumpTrainingToMeasure(3)
        evaluator.onTrainingNoteOn(64)
        val finishedSnap = evaluator.onTrainingNoteOn(67)
        assertTrue(finishedSnap.isFinished)

        val afterNoOp = evaluator.onTrainingNoteOn(60)
        assertEquals(finishedSnap, afterNoOp)
    }

    // -------------------------------------------------------------------------
    // 2. PerformanceEvaluator — Normal mode
    // -------------------------------------------------------------------------

    @Test
    fun normalModeMatchesWithinHitWindowAndTracksExtraWrongHits() {
        // 60 BPM -> 1 beat = 1000 ms, so beat 1.0 = 1000 ms; ±200 ms window is [800 ms, 1200 ms]
        val score = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 2,
            specs = listOf(
                SpecNote(measureIndex = 0, beatInMeasure = 1.0, midi = 60), // 1000 ms
                SpecNote(measureIndex = 0, beatInMeasure = 2.0, midi = 62), // 2000 ms
                SpecNote(measureIndex = 1, beatInMeasure = 0.0, midi = 64), // 4000 ms
                SpecNote(measureIndex = 1, beatInMeasure = 1.0, midi = 65)  // 5000 ms
            )
        )
        val evaluator = PerformanceEvaluator(score)
        assertEquals(200L, evaluator.hitWindowMs)
        // Verify hitWindowMs coercion bounds 180L..220L
        assertEquals(180L, PerformanceEvaluator(score, hitWindowMs = 50L).hitWindowMs)
        assertEquals(220L, PerformanceEvaluator(score, hitWindowMs = 500L).hitWindowMs)

        evaluator.startNormal(HandSelection.RIGHT)

        // Just outside early boundary (-201 ms -> beat 0.799) -> fails to hit, increments extraWrongHits
        var snap = evaluator.onNormalNoteOn(midi = 60, playheadBeat = 0.799)
        assertEquals(0, snap.hitCount)
        assertEquals(1, snap.extraWrongHits)

        // Exact early boundary (-200 ms -> beat 0.800) -> succeeds!
        snap = evaluator.onNormalNoteOn(midi = 60, playheadBeat = 0.800)
        assertEquals(1, snap.hitCount)
        assertEquals(1, snap.extraWrongHits)

        // Exact late boundary (+200 ms -> beat 2.200) -> succeeds!
        snap = evaluator.onNormalNoteOn(midi = 62, playheadBeat = 2.200)
        assertEquals(2, snap.hitCount)
        assertEquals(1, snap.extraWrongHits)

        // Just outside late boundary (+201 ms -> beat 4.201) -> fails to hit, increments extraWrongHits
        snap = evaluator.onNormalNoteOn(midi = 64, playheadBeat = 4.201)
        assertEquals(2, snap.hitCount)
        assertEquals(2, snap.extraWrongHits)

        // Wrong pitch inside window -> fails to hit, increments extraWrongHits
        snap = evaluator.onNormalNoteOn(midi = 70, playheadBeat = 5.000)
        assertEquals(2, snap.hitCount)
        assertEquals(3, snap.extraWrongHits)
    }

    @Test
    fun normalModeUpdatePlayheadMarksOverduePendingNotesMissed() {
        val score = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 1,
            specs = listOf(
                SpecNote(measureIndex = 0, beatInMeasure = 1.0, midi = 60), // 1000 ms
                SpecNote(measureIndex = 0, beatInMeasure = 2.0, midi = 62), // 2000 ms
                SpecNote(measureIndex = 0, beatInMeasure = 3.0, midi = 64)  // 3000 ms
            )
        )
        val evaluator = PerformanceEvaluator(score)
        evaluator.startNormal(HandSelection.RIGHT)

        // Hit first note at beat 1.0
        evaluator.onNormalNoteOn(midi = 60, playheadBeat = 1.0)

        // At playhead 2200 ms (beat 2.200), note 2 (2000 + 200 = 2200) is still on the boundary -> not MISSED yet
        var snap = evaluator.updateNormalPlayhead(2.200)
        assertEquals(1, snap.hitCount)
        assertEquals(0, snap.missedCount)
        assertEquals(2, snap.pendingCount)

        // At playhead 2201 ms (beat 2.201), note 2 is overdue -> transitions to MISSED; note 3 stays PENDING
        snap = evaluator.updateNormalPlayhead(2.201)
        assertEquals(1, snap.hitCount)
        assertEquals(1, snap.missedCount)
        assertEquals(1, snap.pendingCount)
        val noteIds = score.playableNotes.map { it.id }
        assertEquals(NoteEvalState.HIT, snap.noteStates[noteIds[0]])
        assertEquals(NoteEvalState.MISSED, snap.noteStates[noteIds[1]])
        assertEquals(NoteEvalState.PENDING, snap.noteStates[noteIds[2]])
    }

    @Test
    fun normalModeGentlePenaltyLowersScoreSmoothlyWithoutZeroingValidHits() {
        // 10 notes total; hit all 10 notes + 4 extra wrong hits (1.0 penalty each) -> (10 - 4) / 10 = 60%
        val specs = (0 until 10).map { idx ->
            SpecNote(measureIndex = idx / 4, beatInMeasure = (idx % 4).toDouble(), midi = 60 + idx)
        }
        val score = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 3,
            specs = specs
        )
        val evaluator = PerformanceEvaluator(score)
        evaluator.startNormal(HandSelection.RIGHT)

        for (note in score.playableNotes) {
            evaluator.onNormalNoteOn(note.midi, note.startBeat)
        }
        val cleanSnap = evaluator.normalSnapshot()
        assertEquals(100, cleanSnap.currentPercent)

        // Add 4 extra wrong hits (1.0 penalty each -> 4 deducted out of 10 -> 60%)
        repeat(4) {
            evaluator.onNormalNoteOn(midi = 99, playheadBeat = 0.0)
        }
        val penalizedSnap = evaluator.normalSnapshot()
        assertEquals(10, penalizedSnap.hitCount)
        assertEquals(4, penalizedSnap.extraWrongHits)
        assertEquals(60, penalizedSnap.currentPercent)
        assertTrue(penalizedSnap.currentPercent in 1..99)

        // Regression: even 1 single extra wrong key on a 250-note song MUST prevent 100% / Gold confetti!
        val bigSpecs = (0 until 250).map { idx ->
            SpecNote(measureIndex = idx / 4, beatInMeasure = (idx % 4).toDouble(), midi = 48 + (idx % 24))
        }
        val bigScore = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 63,
            specs = bigSpecs
        )
        val bigEval = PerformanceEvaluator(bigScore)
        bigEval.startNormal(HandSelection.RIGHT)
        for (note in bigScore.playableNotes) {
            bigEval.onNormalNoteOn(note.midi, note.startBeat)
        }
        bigEval.onNormalNoteOn(midi = 99, playheadBeat = 0.0) // 1 wrong key between real notes
        val bigSnap = bigEval.normalSnapshot()
        assertTrue("Expected < 100% with 1 wrong key, got ${bigSnap.currentPercent}", bigSnap.currentPercent <= 99)
        val bigResult = bigEval.finishNormal(loadCatalog(), emptyMap())
        assertFalse(bigResult.isPerfect100)
        assertTrue(bigResult.confettiKind != ConfettiKind.GOLD)
    }

    @Test
    fun normalModeFinishProducesOfficialAndUnrecordedResultsCorrectly() {
        val catalog = loadCatalog()
        val twoHandScore = buildTestScore(
            songId = "lvl03_01",
            bpm = 60,
            hasTwoHands = true,
            measureCount = 2,
            specs = listOf(
                SpecNote(measureIndex = 0, staff = 1, beatInMeasure = 0.0, midi = 64),
                SpecNote(measureIndex = 0, staff = 2, beatInMeasure = 0.0, midi = 48),
                SpecNote(measureIndex = 1, staff = 1, beatInMeasure = 0.0, midi = 67),
                SpecNote(measureIndex = 1, staff = 2, beatInMeasure = 0.0, midi = 55)
            )
        )
        val evaluator = PerformanceEvaluator(twoHandScore)

        // 1. Official run: BOTH hands, 100% tempo, full range, 100% accuracy -> GOLD confetti, 3 stars
        evaluator.startNormal(HandSelection.BOTH, bpmScale = 1.0f, startMeasureIndex = 0, endMeasureIndex = 1)
        for (note in twoHandScore.playableNotes) {
            evaluator.onNormalNoteOn(note.midi, note.startBeat)
        }
        val officialRes = evaluator.finishNormal(catalog, beforeProgress = emptyMap())
        assertTrue(officialRes.isOfficialRecord)
        assertNull(officialRes.unrecordedReasonPl)
        assertEquals(100, officialRes.percent)
        assertEquals(3, officialRes.starsEarned)
        assertTrue(officialRes.isPerfect100)
        assertEquals(ConfettiKind.GOLD, officialRes.confettiKind)

        // 2. Unrecorded: 1-hand on a 2-hand song -> shows % but unrecorded & ConfettiKind.NONE
        evaluator.startNormal(HandSelection.RIGHT, bpmScale = 1.0f, startMeasureIndex = 0, endMeasureIndex = 1)
        for (note in evaluator.targetNotesFor(HandSelection.RIGHT, 0, 1)) {
            evaluator.onNormalNoteOn(note.midi, note.startBeat)
        }
        val oneHandRes = evaluator.finishNormal(catalog, beforeProgress = emptyMap())
        assertFalse(oneHandRes.isOfficialRecord)
        assertNotNull(oneHandRes.unrecordedReasonPl)
        assertEquals(100, oneHandRes.percent)
        assertEquals(0, oneHandRes.starsEarned)
        assertEquals(ConfettiKind.NONE, oneHandRes.confettiKind)

        // 3. Unrecorded: altered tempo (bpmScale = 0.8f) -> shows % but unrecorded & ConfettiKind.NONE
        evaluator.startNormal(HandSelection.BOTH, bpmScale = 0.8f, startMeasureIndex = 0, endMeasureIndex = 1)
        for (note in twoHandScore.playableNotes) {
            evaluator.onNormalNoteOn(note.midi, note.startBeat)
        }
        val slowRes = evaluator.finishNormal(catalog, beforeProgress = emptyMap())
        assertFalse(slowRes.isOfficialRecord)
        assertNotNull(slowRes.unrecordedReasonPl)
        assertEquals(100, slowRes.percent)
        assertEquals(0, slowRes.starsEarned)
        assertEquals(ConfettiKind.NONE, slowRes.confettiKind)

        // 4. Unrecorded: partial range -> marks remaining pending notes MISSED (0% if unhit) & unrecorded
        evaluator.startNormal(HandSelection.BOTH, bpmScale = 1.0f, startMeasureIndex = 0, endMeasureIndex = 0)
        val partialRes = evaluator.finishNormal(catalog, beforeProgress = mapOf("lvl03_01" to SongProgress(1, "lvl03_01", 80, 2)))
        assertFalse(partialRes.isOfficialRecord)
        assertNotNull(partialRes.unrecordedReasonPl)
        assertEquals(ConfettiKind.NONE, partialRes.confettiKind)
        assertEquals(0, evaluator.normalSnapshot().pendingCount)
        assertEquals(2, evaluator.normalSnapshot().missedCount)
    }

    // -------------------------------------------------------------------------
    // 3. PlayTimeTracker
    // -------------------------------------------------------------------------

    @Test
    fun playTimeTrackerAutoPausesAt25sAndTracksActiveSecondsAccurately() {
        var now = 10_000L
        val tracker = PlayTimeTracker(
            inactivityTimeoutMs = PlayTimeTracker.DEFAULT_INACTIVITY_TIMEOUT_MS,
            nowMs = { now }
        )

        tracker.start("lvl01_01")
        assertEquals("lvl01_01", tracker.currentSongId)
        assertTrue(tracker.isTracking)
        assertFalse(tracker.isPausedForInactivity)

        // Advance 10 s and record activity -> 10 s tracked, still active
        now += 10_000L
        tracker.recordActivity()
        assertEquals(10L, tracker.totalTrackedSeconds())
        assertFalse(tracker.isPausedForInactivity)

        // Advance 60 s with NO activity -> caps at 25 s inactivity timeout (total = 10 + 25 = 35 s)
        now += 60_000L
        tracker.tick()
        assertTrue(tracker.isPausedForInactivity)
        assertEquals(35L, tracker.totalTrackedSeconds())

        // Advancing further while paused for inactivity adds nothing
        now += 30_000L
        assertEquals(35L, tracker.totalTrackedSeconds())

        // recordActivity() resumes cleanly without crediting the inactive gap
        tracker.recordActivity()
        assertFalse(tracker.isPausedForInactivity)
        assertTrue(tracker.isTracking)
        assertEquals(35L, tracker.totalTrackedSeconds())

        // Play 5 more seconds -> 40 s total
        now += 5_000L
        assertEquals(40L, tracker.totalTrackedSeconds())
    }

    @Test
    fun playTimeTrackerPauseResumeAndConsumeUnflushedRetainsSubSecondRemainders() {
        var now = 1_000L
        val tracker = PlayTimeTracker(nowMs = { now })

        // resume() before start() is a no-op
        tracker.resume()
        assertFalse(tracker.isTracking)

        tracker.start("lvl01_02")

        // 1,600 ms elapsed -> consume returns 1 s, keeps 600 ms remainder
        now += 1_600L
        assertEquals(1L, tracker.consumeUnflushedSeconds())

        // Pause after another 700 ms (600 + 700 = 1,300 ms -> 1 s flushed, 300 ms kept)
        now += 700L
        tracker.pause()
        assertFalse(tracker.isTracking)
        assertEquals(1L, tracker.consumeUnflushedSeconds())

        // Time while paused is not counted
        now += 20_000L
        assertEquals(0L, tracker.consumeUnflushedSeconds())
        assertEquals(2L, tracker.totalTrackedSeconds()) // 2,300 ms -> 2 s

        // Resume and add 800 ms (300 + 800 = 1,100 ms -> 1 s flushed, 100 ms kept)
        tracker.resume()
        assertTrue(tracker.isTracking)
        now += 800L
        assertEquals(1L, tracker.consumeUnflushedSeconds())
        assertEquals(3L, tracker.totalTrackedSeconds()) // 3,100 ms -> 3 s

        // reset() clears all tracking state
        tracker.reset()
        assertNull(tracker.currentSongId)
        assertFalse(tracker.isTracking)
        assertFalse(tracker.isPausedForInactivity)
        assertEquals(0L, tracker.totalTrackedSeconds())
        assertEquals(0L, tracker.consumeUnflushedSeconds())
    }

    // -------------------------------------------------------------------------
    // 4. Mystery theme visibility (MuzykThemeRules / MuzykThemeCatalog)
    // -------------------------------------------------------------------------

    @Test
    fun mysteryThemesRevealOnlyUnlockedPlusOneLockedAndNeverExposeTotalCount() {
        // 0 stars: 1 unlocked + 1 next locked (needs 3)
        val view0 = MuzykThemeRules.visibleThemesForStars(0)
        assertEquals(1, view0.unlockedThemes.size)
        assertNotNull(view0.nextLockedTheme)
        assertEquals(3, view0.starsNeededForNext)
        val hint0 = MuzykThemeRules.mysteryNextThemeHintPl(view0)
        assertNotNull(hint0)
        assertTrue(hint0!!.contains("3 ★"))
        assertFalse(hint0.contains("10"))
        assertFalse(hint0.contains("/"))

        // Intermediate stars (e.g. 12 stars: unlocks 0, 3, 6, 10 -> 4 unlocked + 1 next locked at 15)
        val view12 = MuzykThemeRules.visibleThemesForStars(12)
        assertEquals(4, view12.unlockedThemes.size)
        assertTrue(view12.unlockedThemes.all { it.requiredStars <= 12 })
        assertNotNull(view12.nextLockedTheme)
        assertEquals(15, view12.nextLockedTheme!!.requiredStars)
        assertEquals(3, view12.starsNeededForNext)
        val hint12 = MuzykThemeRules.mysteryNextThemeHintPl(view12)
        assertNotNull(hint12)
        assertTrue(hint12!!.contains("3 ★"))
        assertFalse(hint12.contains("10"))
        assertFalse(hint12.contains("/"))

        // Intermediate just below final theme (e.g. 64 stars: 9 unlocked + 1 next locked at 65)
        val view64 = MuzykThemeRules.visibleThemesForStars(64)
        assertEquals(9, view64.unlockedThemes.size)
        assertNotNull(view64.nextLockedTheme)
        assertEquals(1, view64.starsNeededForNext)
        val hint64 = MuzykThemeRules.mysteryNextThemeHintPl(view64)
        assertNotNull(hint64)
        assertFalse(hint64!!.contains("10"))
        assertFalse(hint64.contains("/"))

        // Max stars (>= 65): all unlocked, no next locked theme, hint is null
        val viewMax = MuzykThemeRules.visibleThemesForStars(65)
        assertEquals(10, viewMax.unlockedThemes.size)
        assertNull(viewMax.nextLockedTheme)
        assertEquals(0, viewMax.starsNeededForNext)
        assertNull(MuzykThemeRules.mysteryNextThemeHintPl(viewMax))
    }

    // -------------------------------------------------------------------------
    // 5. Thread-safety concurrency regression tests
    // -------------------------------------------------------------------------

    @Test
    fun performanceEvaluatorConcurrentNormalModeIsThreadSafe() {
        val catalog = loadCatalog()
        val measureCount = 20
        val specs = (0 until measureCount).flatMap { m ->
            listOf(
                SpecNote(measureIndex = m, staff = 1, beatInMeasure = 0.0, midi = 60 + (m % 12)),
                SpecNote(measureIndex = m, staff = 2, beatInMeasure = 0.0, midi = 48 + (m % 12)),
                SpecNote(measureIndex = m, staff = 1, beatInMeasure = 2.0, midi = 64 + (m % 12)),
                SpecNote(measureIndex = m, staff = 2, beatInMeasure = 2.0, midi = 52 + (m % 12))
            )
        }
        val score = buildTestScore(
            songId = "lvl03_01",
            bpm = 60,
            hasTwoHands = true,
            measureCount = measureCount,
            specs = specs
        )
        val evaluator = PerformanceEvaluator(score)
        evaluator.startNormal(HandSelection.BOTH)
        val totalNotes = specs.size

        val errors = ConcurrentLinkedQueue<Throwable>()
        val startGate = CountDownLatch(1)
        val threads = mutableListOf<Thread>()

        // Two note-input threads (matching + extra wrong hits)
        repeat(2) { worker ->
            threads += thread(start = true) {
                try {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    for (m in 0 until measureCount) {
                        val beatBase = m * 4.0
                        if (worker == 0) {
                            evaluator.onNormalNoteOn(60 + (m % 12), beatBase)
                            evaluator.onNormalNoteOn(64 + (m % 12), beatBase + 2.0)
                        } else {
                            evaluator.onNormalNoteOn(48 + (m % 12), beatBase)
                            evaluator.onNormalNoteOn(52 + (m % 12), beatBase + 2.0)
                            evaluator.onNormalNoteOn(99, beatBase + 1.0)
                        }
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }

        // Playhead advancement thread
        threads += thread(start = true) {
            try {
                assertTrue(startGate.await(5, TimeUnit.SECONDS))
                var beat = 0.0
                while (beat <= measureCount * 4.0 + 1.0) {
                    evaluator.updateNormalPlayhead(beat)
                    beat += 0.25
                }
            } catch (t: Throwable) {
                errors.add(t)
            }
        }

        // Snapshot reader threads
        repeat(2) {
            threads += thread(start = true) {
                try {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    repeat(200) {
                        val snap = evaluator.normalSnapshot()
                        assertEquals(totalNotes, snap.totalTargetNotes)
                        assertEquals(totalNotes, snap.noteStates.size)
                        assertEquals(totalNotes, snap.hitCount + snap.missedCount + snap.pendingCount)
                        assertTrue(snap.currentPercent in 0..100)
                        assertTrue(snap.extraWrongHits >= 0)
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }

        startGate.countDown()
        threads.forEach {
            it.join(10_000L)
            assertFalse("Worker thread timed out", it.isAlive)
        }

        assertTrue("Expected zero concurrency exceptions, got: $errors", errors.isEmpty())

        val result = evaluator.finishNormal(catalog, emptyMap())
        val finalSnap = evaluator.normalSnapshot()
        assertEquals(0, finalSnap.pendingCount)
        assertEquals(totalNotes, finalSnap.hitCount + finalSnap.missedCount)
        assertEquals(finalSnap.hitCount, result.hitCount)
        assertEquals(finalSnap.currentPercent, result.percent)
        assertTrue(result.percent in 0..100)
    }

    @Test
    fun playTimeTrackerConcurrentCallsConserveTrackedAndFlushedSeconds() {
        val now = AtomicLong(1_000L)
        val tracker = PlayTimeTracker(
            inactivityTimeoutMs = PlayTimeTracker.DEFAULT_INACTIVITY_TIMEOUT_MS,
            nowMs = { now.get() }
        )
        tracker.start("lvl01_01")

        val errors = ConcurrentLinkedQueue<Throwable>()
        val flushedSecondsTotal = AtomicLong(0L)
        val startGate = CountDownLatch(1)
        val threads = mutableListOf<Thread>()

        // Clock driver thread advancing monotonically in 150ms steps (~30 seconds active)
        threads += thread(start = true) {
            try {
                assertTrue(startGate.await(5, TimeUnit.SECONDS))
                repeat(200) {
                    now.addAndGet(150L)
                    Thread.yield()
                }
            } catch (t: Throwable) {
                errors.add(t)
            }
        }

        // Activity + tick threads
        repeat(2) {
            threads += thread(start = true) {
                try {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    repeat(300) { idx ->
                        if (idx % 2 == 0) tracker.recordActivity() else tracker.tick()
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }

        // Reader + flusher threads
        repeat(2) {
            threads += thread(start = true) {
                try {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    repeat(300) {
                        val flushed = tracker.consumeUnflushedSeconds()
                        assertTrue(flushed >= 0L)
                        flushedSecondsTotal.addAndGet(flushed)
                        val total = tracker.totalTrackedSeconds()
                        assertTrue(total >= flushedSecondsTotal.get())
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }

        startGate.countDown()
        threads.forEach {
            it.join(10_000L)
            assertFalse("Worker thread timed out", it.isAlive)
        }

        assertTrue("Expected zero concurrency exceptions, got: $errors", errors.isEmpty())

        flushedSecondsTotal.addAndGet(tracker.consumeUnflushedSeconds())
        val totalSeconds = tracker.totalTrackedSeconds()
        assertTrue("Expected positive tracked time", totalSeconds > 0L)
        assertEquals(totalSeconds, flushedSecondsTotal.get())
    }

    @Test
    fun calibrationCalculatorAndEarlyLeadInTimingWindowWorkCorrectly() {
        val cal = CalibrationCalculator.computeFromTrialsMs(listOf(220L, 260L, 240L, 250L, 500L))
        assertEquals(250L, cal.medianMs)
        assertEquals(294L, cal.avgMs)
        assertEquals(225, cal.recommendedToleranceMs)

        // Clamping to [200, 380]
        val veryFast = CalibrationCalculator.computeFromTrialsMs(listOf(100L, 120L, 110L, 105L, 115L))
        assertEquals(200, veryFast.recommendedToleranceMs)
        val verySlow = CalibrationCalculator.computeFromTrialsMs(listOf(600L, 650L, 700L, 620L, 680L))
        assertEquals(380, verySlow.recommendedToleranceMs)

        // Early lead-in hit on beat 0 (-0.25 beat at 60 BPM = -250 ms) with +50 ms offset -> -200 ms (inside -300..+240)
        val score = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 2,
            specs = listOf(
                SpecNote(measureIndex = 0, beatInMeasure = 0.0, midi = 60), // 0 ms
                SpecNote(measureIndex = 0, beatInMeasure = 2.0, midi = 62)  // 2000 ms
            )
        )
        val eval = PerformanceEvaluator(score)
        eval.configureTiming(earlyWindowMs = 300L, lateWindowMs = 240L, timingOffsetMs = 50L)
        eval.startNormal(HandSelection.RIGHT)

        var snap = eval.onNormalNoteOn(midi = 60, playheadBeat = -0.25)
        assertEquals("Early beat-1 lead-in hit should be accepted", 1, snap.hitCount)
        assertEquals(0, snap.extraWrongHits)

        // Mid-song early window test with offset = 0: -280 ms accepted, -310 ms rejected
        eval.configureTiming(earlyWindowMs = 300L, lateWindowMs = 240L, timingOffsetMs = 0L)
        snap = eval.onNormalNoteOn(midi = 62, playheadBeat = 1.69) // -310 ms -> rejected
        assertEquals(1, snap.hitCount)
        assertEquals(1, snap.extraWrongHits)

        snap = eval.onNormalNoteOn(midi = 62, playheadBeat = 1.72) // -280 ms -> accepted
        assertEquals(2, snap.hitCount)
        assertEquals(1, snap.extraWrongHits)
    }

    @Test
    fun metronomeBeatsAndSequencerCueSortingMatchMeter() {
        val waltz = loadScore("songs/lvl01_01.musicxml", "lvl01_01") // 3/4
        val waltzBeats = SongAudioPlayer.buildMetronomeBeats(waltz, 0.0, 6.0)
        assertEquals(
            listOf(0.0 to true, 1.0 to false, 2.0 to false, 3.0 to true, 4.0 to false, 5.0 to false),
            waltzBeats
        )

        val ode = loadScore("songs/lvl01_02.musicxml", "lvl01_02") // 4/4
        val odeBeats = SongAudioPlayer.buildMetronomeBeats(ode, 0.0, 5.0)
        assertEquals(
            listOf(0.0 to true, 1.0 to false, 2.0 to false, 3.0 to false, 4.0 to true),
            odeBeats
        )

        val compound = loadScore("songs/lvl07_02.musicxml", "lvl07_02") // 6/8
        val compoundBeats = SongAudioPlayer.buildMetronomeBeats(compound, 0.0, 6.0)
        assertEquals(
            listOf(0.0 to true, 1.5 to false, 3.0 to true, 4.5 to false),
            compoundBeats
        )

        val program = MuzykSeqProgram(
            startBeat = -4.0,
            loopStartBeat = 0.0,
            endBeat = 4.0,
            loopSection = false,
            initialBpm = 96.0,
            cues = listOf(
                MuzykSeqCue(beat = 0.0, priority = 1, kind = MuzykSeqCueKind.METRONOME, accent = true),
                MuzykSeqCue(beat = -1.0, priority = 1, kind = MuzykSeqCueKind.EARLY_INPUT_READY),
                MuzykSeqCue(beat = 0.0, priority = 0, kind = MuzykSeqCueKind.COUNT_IN_FINISHED),
                MuzykSeqCue(beat = -1.0, priority = 0, kind = MuzykSeqCueKind.COUNT_IN, countInNumber = 4),
                MuzykSeqCue(beat = -4.0, priority = 0, kind = MuzykSeqCueKind.COUNT_IN, countInNumber = 1, accent = true)
            )
        )
        assertEquals(MuzykSeqCueKind.COUNT_IN, program.sortedCues[0].kind)
        assertEquals(1, program.sortedCues[0].countInNumber)
        assertEquals(MuzykSeqCueKind.COUNT_IN, program.sortedCues[1].kind)
        assertEquals(4, program.sortedCues[1].countInNumber)
        assertEquals(MuzykSeqCueKind.EARLY_INPUT_READY, program.sortedCues[2].kind)
        assertEquals(MuzykSeqCueKind.COUNT_IN_FINISHED, program.sortedCues[3].kind)
        assertEquals(MuzykSeqCueKind.METRONOME, program.sortedCues[4].kind)
    }

    @Test
    fun customXmlParserHandlesBomZipMagicMultiPartPianoAndPickupMeasure() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <work><work-title>Nokturn Testowy</work-title></work>
              <identification><creator type="composer">Fryderyk Chopin</creator></identification>
              <part-list>
                <score-part id="P1"><part-name>Vocal</part-name></score-part>
                <score-part id="P2"><part-name>Piano</part-name></score-part>
              </part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <note><pitch><step>A</step><octave>4</octave></pitch><duration>4</duration><type>whole</type></note>
                </measure>
              </part>
              <part id="P2">
                <measure number="0" implicit="yes">
                  <attributes>
                    <divisions>1</divisions>
                    <key><fifths>0</fifths></key>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                    <staves>2</staves>
                  </attributes>
                  <direction>
                    <direction-type><metronome><beat-unit>half</beat-unit><per-minute>60</per-minute></metronome></direction-type>
                  </direction>
                  <note><pitch><step>C</step><octave>5</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type><staff>1</staff></note>
                  <backup><duration>1</duration></backup>
                  <note><pitch><step>C</step><octave>3</octave></pitch><duration>1</duration><voice>2</voice><type>quarter</type><staff>2</staff></note>
                </measure>
                <measure number="1">
                  <note><pitch><step>E</step><octave>5</octave></pitch><duration>4</duration><voice>1</voice><type>whole</type><staff>1</staff></note>
                  <backup><duration>4</duration></backup>
                  <note><pitch><step>G</step><octave>3</octave></pitch><duration>4</duration><voice>2</voice><type>whole</type><staff>2</staff></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()

        // Prefix UTF-8 BOM to test BOM stripping
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + xml.toByteArray(Charsets.UTF_8)
        val parsedXml = MusicXmlParser.parseBytes(bomBytes, "test.xml", "custom_1")
        assertEquals("Nokturn Testowy", parsedXml.title)
        assertEquals("Fryderyk Chopin", parsedXml.composer)
        assertTrue("Expected 2-staff Piano part to be selected over Vocal", parsedXml.hasTwoHands)
        assertEquals("Expected half=60 to convert to quarter=120 BPM", 120, parsedXml.baseBpm)
        assertEquals(2, parsedXml.measures.size)
        assertEquals("Pickup measure should be 1 quarter beat long", 1.0, parsedXml.measures[0].durationBeats, 0.001)
        assertEquals(4.0, parsedXml.measures[1].durationBeats, 0.001)

        // Wrap BOM-prefixed XML in ZIP magic MXL archive with non-.mxl extension
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(
                """<?xml version="1.0"?><container><rootfiles><rootfile full-path="score.musicxml"/></rootfiles></container>"""
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("score.musicxml"))
            zos.write(bomBytes)
            zos.closeEntry()
        }
        val parsedZip = MusicXmlParser.parseBytes(baos.toByteArray(), "plik_bez_rozszerzenia", "custom_2")
        assertEquals("Nokturn Testowy", parsedZip.title)
        assertTrue(parsedZip.hasTwoHands)
        assertEquals(1.0, parsedZip.measures[0].durationBeats, 0.001)
    }

    @Test
    fun customCatalogJsonRoundTripPreservesMetadata() {
        val original = listOf(
            SongEntry(
                id = "custom_1001_4242",
                title = "Walc \"Wiosenny\" — ćwicz",
                composer = "Józef Świder",
                file = "custom_songs/files/custom_1001_4242.musicxml",
                defaultBpm = 132,
                durationSec = 95,
                levelNumber = null,
                isExtra = false,
                isCustom = true
            ),
            SongEntry(
                id = "custom_1002_7777",
                title = "Etiuda\\Rewolucyjna",
                composer = "Frédéric Chopin",
                file = "custom_songs/files/custom_1002_7777.mxl",
                defaultBpm = 160,
                durationSec = 152,
                levelNumber = null,
                isExtra = false,
                isCustom = true
            )
        )
        val json = CatalogRepository.serializeCustomCatalogJson(original)
        val restored = CatalogRepository.parseCustomCatalogJson(json)
        assertEquals(original, restored)
    }

    @Test
    fun customSongStarsDoNotSkewThemeUnlockTotalStars() {
        val progress = mapOf(
            "lvl01_01" to SongProgress(1L, "lvl01_01", bestPercent = 95, stars = 3),
            "lvl01_02" to SongProgress(1L, "lvl01_02", bestPercent = 82, stars = 2),
            "custom_1001_1234" to SongProgress(1L, "custom_1001_1234", bestPercent = 100, stars = 3)
        )
        assertEquals(5, ProgressionRules.totalStarsEarned(progress))
    }

    @Test
    fun githubUpdateParseOwnerRepoSupportsSlugsAndUrls() {
        assertEquals("jan" to "Muzyk", AppUpdateManager.parseOwnerRepo("jan/Muzyk"))
        assertEquals("jan" to "Muzyk", AppUpdateManager.parseOwnerRepo("https://github.com/jan/Muzyk"))
        assertEquals("jan" to "Muzyk", AppUpdateManager.parseOwnerRepo("https://github.com/jan/Muzyk.git"))
        assertEquals("jan" to "Muzyk", AppUpdateManager.parseOwnerRepo("https://github.com/jan/Muzyk/releases/latest"))
        assertEquals("jan" to "Muzyk", AppUpdateManager.parseOwnerRepo("https://raw.githubusercontent.com/jan/Muzyk/main/catalog.json"))
        assertNull(AppUpdateManager.parseOwnerRepo(""))
        assertNull(AppUpdateManager.parseOwnerRepo("tylko_jedno_slowo"))
        assertNull(AppUpdateManager.parseOwnerRepo("https://example.com/jan/Muzyk"))
    }

    @Test
    fun githubUpdateVersionComparisonHandlesSemverAndTags() {
        assertTrue(AppUpdateManager.isRemoteNewer("v1.1", "1.0"))
        assertTrue(AppUpdateManager.isRemoteNewer("windows-v1.1", "1.0.0"))
        assertTrue(AppUpdateManager.isRemoteNewer("desktop-v1.1", "1.0.0"))
        assertTrue(AppUpdateManager.isRemoteNewer("v1.0.1", "1.0"))
        assertFalse(AppUpdateManager.isRemoteNewer("windows-v1.0", "1.0.0"))
        assertFalse(AppUpdateManager.isRemoteNewer("desktop-v1.0.0", "1.0.0"))
        assertFalse(AppUpdateManager.isRemoteNewer("v1.0.0", "1.0"))
        assertTrue(AppUpdateManager.isRemoteNewer("1.10", "1.9"))
        assertTrue(AppUpdateManager.isRemoteNewer("v2.0-beta", "1.9"))
        assertFalse(AppUpdateManager.isRemoteNewer("v0.9", "1.0"))
    }

    @Test
    fun githubUpdateReleaseJsonSelectsWindowsMsiAndLinuxDeb() {
        val json = """
            [
              {
                "tag_name": "ios-v1.0",
                "name": "Muzyk iOS 1.0",
                "body": "Wydanie iOS",
                "html_url": "https://github.com/jan/Muzyk/releases/tag/ios-v1.0",
                "assets": [
                  {
                    "name": "Muzyk-iOS.ipa",
                    "browser_download_url": "https://github.com/jan/Muzyk/releases/download/ios-v1.0/Muzyk-iOS.ipa",
                    "size": 3100000
                  }
                ]
              },
              {
                "tag_name": "windows-v1.2",
                "name": "Muzyk Desktop 1.2",
                "body": "Poprawki timingów i płynne przewijanie.",
                "html_url": "https://github.com/jan/Muzyk/releases/tag/windows-v1.2",
                "assets": [
                  {
                    "name": "Muzyk-Windows-1.2.0.msi",
                    "browser_download_url": "https://github.com/jan/Muzyk/releases/download/windows-v1.2/Muzyk-Windows-1.2.0.msi",
                    "size": 52000000
                  },
                  {
                    "name": "Muzyk-Linux-1.2.0-amd64.deb",
                    "browser_download_url": "https://github.com/jan/Muzyk/releases/download/windows-v1.2/Muzyk-Linux-1.2.0-amd64.deb",
                    "size": 48000000
                  },
                  {
                    "name": "Muzyk-Linux-1.2.0-x86_64.tar.gz",
                    "browser_download_url": "https://github.com/jan/Muzyk/releases/download/windows-v1.2/Muzyk-Linux-1.2.0-x86_64.tar.gz",
                    "size": 50000000
                  }
                ]
              }
            ]
        """.trimIndent()

        val winInfo = AppUpdateManager.parseReleasesListJson(json, isLinuxOs = false)
        assertNotNull(winInfo)
        assertEquals("windows-v1.2", winInfo!!.tagName)
        assertEquals("Muzyk Desktop 1.2", winInfo.releaseName)
        assertEquals("Muzyk-Windows-1.2.0.msi", winInfo.assetName)
        assertEquals(
            "https://github.com/jan/Muzyk/releases/download/windows-v1.2/Muzyk-Windows-1.2.0.msi",
            winInfo.assetDownloadUrl
        )
        assertEquals(52000000L, winInfo.assetSizeBytes)

        val linuxInfo = AppUpdateManager.parseReleasesListJson(json, isLinuxOs = true)
        assertNotNull(linuxInfo)
        assertEquals("windows-v1.2", linuxInfo!!.tagName)
        assertEquals("Muzyk-Linux-1.2.0-amd64.deb", linuxInfo.assetName)
        assertEquals(
            "https://github.com/jan/Muzyk/releases/download/windows-v1.2/Muzyk-Linux-1.2.0-amd64.deb",
            linuxInfo.assetDownloadUrl
        )
        assertEquals(48000000L, linuxInfo.assetSizeBytes)
    }

    @Test
    fun tieChainRootMapPropagatesHitAndMissedAcrossMultiBarTies() {
        val score = buildTestScore(
            bpm = 60,
            hasTwoHands = false,
            measureCount = 3,
            specs = listOf(
                SpecNote(measureIndex = 0, staff = 1, beatInMeasure = 0.0, midi = 64, tieStart = true, durationBeats = 4.0),
                SpecNote(measureIndex = 1, staff = 1, beatInMeasure = 0.0, midi = 64, tieStop = true, tieStart = true, durationBeats = 4.0),
                SpecNote(measureIndex = 2, staff = 1, beatInMeasure = 0.0, midi = 64, tieStop = true, durationBeats = 2.0),
                SpecNote(measureIndex = 2, staff = 1, beatInMeasure = 2.0, midi = 67, durationBeats = 2.0)
            )
        )
        val n0 = score.allNotes[0]
        val n1 = score.allNotes[1]
        val n2 = score.allNotes[2]
        val n3 = score.allNotes[3]

        val tieRootMap = buildTieChainRootMap(score)
        assertEquals(n0.id, tieRootMap[n1.id])
        assertEquals(n0.id, tieRootMap[n2.id])
        assertNull(tieRootMap[n0.id])
        assertNull(tieRootMap[n3.id])

        // Training mode: playing root attack colors entire 3-note tie chain HIT immediately
        val eval = PerformanceEvaluator(score)
        eval.startTraining(HandSelection.RIGHT)
        val tSnap = eval.onTrainingNoteOn(64)
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n0, tSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n1, tSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n2, tSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.PENDING, resolveNoteEvalState(n3, tSnap.noteStates, tieRootMap))

        // Normal mode hit: only root attack counted in accuracy (total=2, hit=1), all 3 tied notes HIT
        eval.startNormal(HandSelection.RIGHT, bpmScale = 1.0f)
        val nHitSnap = eval.onNormalNoteOn(midi = 64, playheadBeat = 0.0)
        assertEquals(2, nHitSnap.totalTargetNotes)
        assertEquals(1, nHitSnap.hitCount)
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n0, nHitSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n1, nHitSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.HIT, resolveNoteEvalState(n2, nHitSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.PENDING, resolveNoteEvalState(n3, nHitSnap.noteStates, tieRootMap))

        // Normal mode miss: missing root attack propagates MISSED across all 3 tied notes
        eval.startNormal(HandSelection.RIGHT, bpmScale = 1.0f)
        val nMissSnap = eval.updateNormalPlayhead(playheadBeat = 1.0)
        assertEquals(NoteEvalState.MISSED, resolveNoteEvalState(n0, nMissSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.MISSED, resolveNoteEvalState(n1, nMissSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.MISSED, resolveNoteEvalState(n2, nMissSnap.noteStates, tieRootMap))
        assertEquals(NoteEvalState.PENDING, resolveNoteEvalState(n3, nMissSnap.noteStates, tieRootMap))
    }
}
