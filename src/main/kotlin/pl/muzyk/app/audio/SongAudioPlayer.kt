package pl.muzyk.app.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.ParsedScore

data class AudioPlayerState(
    val activeSongId: String? = null,
    val isPlaying: Boolean = false,
    val isCountIn: Boolean = false,
    /** 1..4 during the mandatory 4-beat count-in, 0 otherwise. */
    val countInBeat: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentBeat: Double = 0.0
)

/**
 * Sample-accurate audio player driven directly by `PianoAudioEngine`'s 44.1 kHz audio-thread sequencer.
 * Zero coroutine delay() scheduling jitter for metronome clicks or piano playback!
 */
class SongAudioPlayer(
    private val engine: PianoAudioEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private var uiTickerJob: Job? = null
    private var loadedScore: ParsedScore? = null

    @Volatile private var activeBpmScale: Float = 1f
    @Volatile private var activeBaseBpm: Int = 96

    /** Smooth 60 FPS latency-compensated beat getter directly from the audio clock! */
    fun liveBeatNow(): Double {
        return if (engine.isSequencerRunning()) {
            engine.getHeardBeatNow()
        } else {
            _state.value.currentBeat
        }
    }

    /**
     * Starts or resumes "Odtwarzacz" (or in-song Listen mode) for a ParsedScore.
     */
    fun playListen(
        score: ParsedScore,
        startBeat: Double = 0.0,
        endBeat: Double = score.totalBeats,
        bpmScale: Float = 1.0f,
        loopSection: Boolean = false,
        onFinished: (() -> Unit)? = null
    ) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        activeBpmScale = bpmScale.coerceIn(0.4f, 1.5f)
        val clampedStart = startBeat.coerceIn(0.0, score.totalBeats)
        val clampedEnd = endBeat.coerceIn(clampedStart + 0.25, score.totalBeats)
        val durMs = score.beatToMs(score.totalBeats, activeBpmScale)

        val cues = score.playableNotes
            .filter { it.startBeat in (clampedStart - 1e-4)..(clampedEnd + 1e-4) }
            .map { n ->
                MuzykSeqCue(
                    beat = n.startBeat,
                    priority = 2,
                    kind = MuzykSeqCueKind.PIANO_NOTE,
                    midi = n.midi,
                    velocity = if (n.staff == 1) 88 else 74,
                    durationBeats = n.durationBeats
                )
            }

        _state.value = AudioPlayerState(
            activeSongId = score.songId,
            isPlaying = true,
            isCountIn = false,
            countInBeat = 0,
            positionMs = score.beatToMs(clampedStart, activeBpmScale),
            durationMs = durMs,
            currentBeat = clampedStart
        )

        val program = MuzykSeqProgram(
            startBeat = clampedStart,
            loopStartBeat = clampedStart,
            endBeat = clampedEnd,
            loopSection = loopSection,
            initialBpm = score.baseBpm * activeBpmScale.toDouble(),
            cues = cues,
            onFinished = {
                stopUiTicker()
                _state.update { it.copy(isPlaying = false, isCountIn = false, countInBeat = 0, currentBeat = clampedEnd) }
                onFinished?.invoke()
            }
        )
        engine.startSequencer(program)
        startUiTicker(score, minBeatForTickCallback = Double.MAX_VALUE, onBeatTick = null)
    }

    /**
     * Plays the mandatory 4-beat count-in via sample-accurate PCM scheduling
     * (ALWAYS audible via `countInVolume`, updating `countInBeat` 1..4),
     * then invokes `onCountInFinished` (for Practice mode) OR continues straight into steady-tempo Normal mode!
     */
    fun startWithCountIn(
        score: ParsedScore,
        startBeat: Double,
        endBeat: Double,
        bpmScale: Float,
        playAccompanimentForOtherHand: HandSelection?,
        withMetronome: Boolean,
        loopSection: Boolean,
        runSteadyClockAfterCountIn: Boolean,
        onEarlyInputReady: (() -> Unit)? = null,
        onCountInFinished: () -> Unit = {},
        onBeatTick: ((currentBeat: Double) -> Unit)? = null,
        onFinished: (() -> Unit)? = null
    ) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        activeBpmScale = bpmScale.coerceIn(0.4f, 1.5f)
        val clampedStart = startBeat.coerceIn(0.0, score.totalBeats)
        val clampedEnd = endBeat.coerceIn(clampedStart + 0.25, score.totalBeats)
        val durMs = score.beatToMs(score.totalBeats, activeBpmScale)

        if (!runSteadyClockAfterCountIn) {
            // Practice mode: 4-beat count-in ONLY, then invoke onCountInFinished()
            val cues = (1..4).map { beatNum ->
                MuzykSeqCue(
                    beat = (beatNum - 1).toDouble(),
                    priority = 0,
                    kind = MuzykSeqCueKind.COUNT_IN,
                    accent = (beatNum == 1),
                    countInNumber = beatNum
                )
            }
            _state.value = AudioPlayerState(
                activeSongId = score.songId,
                isPlaying = true,
                isCountIn = true,
                countInBeat = 0,
                positionMs = score.beatToMs(clampedStart, activeBpmScale),
                durationMs = durMs,
                currentBeat = clampedStart
            )
            val program = MuzykSeqProgram(
                startBeat = 0.0,
                loopStartBeat = 0.0,
                endBeat = 4.0,
                loopSection = false,
                initialBpm = score.baseBpm * activeBpmScale.toDouble(),
                cues = cues,
                onCountInBeat = { beatNum ->
                    _state.update { it.copy(isCountIn = true, countInBeat = beatNum) }
                },
                onFinished = {
                    _state.update { it.copy(isPlaying = false, isCountIn = false, countInBeat = 0) }
                    onCountInFinished()
                }
            )
            engine.startSequencer(program)
            return
        }

        // Normal mode: seamless 4-beat lead-in directly into the steady-tempo song inside one audio stream!
        val leadInStartBeat = clampedStart - 4.0
        val cues = mutableListOf<MuzykSeqCue>()

        for (beatNum in 1..4) {
            cues.add(
                MuzykSeqCue(
                    beat = leadInStartBeat + (beatNum - 1),
                    priority = 0,
                    kind = MuzykSeqCueKind.COUNT_IN,
                    accent = (beatNum == 1),
                    countInNumber = beatNum
                )
            )
        }
        cues.add(
            MuzykSeqCue(
                beat = clampedStart - 1.0,
                priority = 1,
                kind = MuzykSeqCueKind.EARLY_INPUT_READY
            )
        )
        cues.add(
            MuzykSeqCue(
                beat = clampedStart,
                priority = 0,
                kind = MuzykSeqCueKind.COUNT_IN_FINISHED
            )
        )

        if (withMetronome) {
            buildMetronomeBeats(score, clampedStart, clampedEnd).forEach { (beat, isDownbeat) ->
                cues.add(
                    MuzykSeqCue(
                        beat = beat,
                        priority = 1,
                        kind = MuzykSeqCueKind.METRONOME,
                        accent = isDownbeat
                    )
                )
            }
        }

        if (playAccompanimentForOtherHand != null && score.hasTwoHands) {
            val accompanimentNotes = when (playAccompanimentForOtherHand) {
                HandSelection.RIGHT -> score.playableNotes.filter { it.staff == 2 }
                HandSelection.LEFT -> score.playableNotes.filter { it.staff == 1 }
                HandSelection.BOTH -> emptyList()
            }
            accompanimentNotes
                .filter { it.startBeat in (clampedStart - 1e-4)..(clampedEnd + 1e-4) }
                .forEach { n ->
                    cues.add(
                        MuzykSeqCue(
                            beat = n.startBeat,
                            priority = 2,
                            kind = MuzykSeqCueKind.PIANO_NOTE,
                            midi = n.midi,
                            velocity = 64,
                            durationBeats = n.durationBeats
                        )
                    )
                }
        }

        _state.value = AudioPlayerState(
            activeSongId = score.songId,
            isPlaying = true,
            isCountIn = true,
            countInBeat = 0,
            positionMs = score.beatToMs(clampedStart, activeBpmScale),
            durationMs = durMs,
            currentBeat = leadInStartBeat
        )

        val program = MuzykSeqProgram(
            startBeat = leadInStartBeat,
            loopStartBeat = clampedStart,
            endBeat = clampedEnd,
            loopSection = loopSection,
            initialBpm = score.baseBpm * activeBpmScale.toDouble(),
            cues = cues,
            onCountInBeat = { beatNum ->
                _state.update { it.copy(isCountIn = true, countInBeat = beatNum) }
            },
            onEarlyInputReady = {
                onEarlyInputReady?.invoke()
            },
            onCountInFinished = {
                _state.update { it.copy(isCountIn = false, countInBeat = 0) }
                onCountInFinished()
            },
            onFinished = {
                stopUiTicker()
                _state.update { it.copy(isPlaying = false, isCountIn = false, countInBeat = 0, currentBeat = clampedEnd) }
                onFinished?.invoke()
            }
        )
        engine.startSequencer(program)
        startUiTicker(score, minBeatForTickCallback = clampedStart - 1.0, onBeatTick = onBeatTick)
    }

    /** Moves the paused playhead immediately to `beat` (e.g. when scrubbing start bar or opening a song). */
    fun setPositionBeat(score: ParsedScore, beat: Double, bpmScale: Float = 1.0f) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        val clampedScale = bpmScale.coerceIn(0.4f, 1.5f)
        activeBpmScale = clampedScale
        val clamped = beat.coerceIn(0.0, score.totalBeats)
        _state.value = AudioPlayerState(
            activeSongId = score.songId,
            isPlaying = false,
            isCountIn = false,
            countInBeat = 0,
            positionMs = score.beatToMs(clamped, clampedScale),
            durationMs = score.beatToMs(score.totalBeats, clampedScale),
            currentBeat = clamped
        )
    }

    /** Seeks Odtwarzacz to a new position (0..durationMs) and continues playing if active. */
    fun seekListenToMs(score: ParsedScore, targetMs: Long) {
        val wasPlaying = _state.value.isPlaying && _state.value.activeSongId == score.songId
        val beat = score.msToBeat(targetMs, activeBpmScale)
        if (wasPlaying) {
            playListen(score, startBeat = beat, bpmScale = activeBpmScale)
        } else {
            loadedScore = score
            _state.value = AudioPlayerState(
                activeSongId = score.songId,
                isPlaying = false,
                positionMs = targetMs.coerceIn(0L, score.beatToMs(score.totalBeats, activeBpmScale)),
                durationMs = score.beatToMs(score.totalBeats, activeBpmScale),
                currentBeat = beat
            )
        }
    }

    fun updateBpmScale(newScale: Float) {
        val clamped = newScale.coerceIn(0.4f, 1.5f)
        activeBpmScale = clamped
        engine.updateSequencerBpm(activeBaseBpm * clamped.toDouble())
    }

    fun stop() {
        stopUiTicker()
        engine.stopSequencer()
        _state.update {
            it.copy(isPlaying = false, isCountIn = false, countInBeat = 0)
        }
    }

    private fun startUiTicker(
        score: ParsedScore,
        minBeatForTickCallback: Double,
        onBeatTick: ((Double) -> Unit)?
    ) {
        stopUiTicker()
        uiTickerJob = scope.launch {
            while (isActive && engine.isSequencerRunning()) {
                val heardBeat = engine.getHeardBeatNow()
                val scaleNow = activeBpmScale
                val posMs = if (heardBeat >= 0.0) score.beatToMs(heardBeat, scaleNow) else 0L
                val durMs = score.beatToMs(score.totalBeats, scaleNow)
                _state.update {
                    it.copy(
                        isPlaying = true,
                        positionMs = posMs,
                        durationMs = durMs,
                        currentBeat = heardBeat
                    )
                }
                if (heardBeat >= minBeatForTickCallback) {
                    onBeatTick?.invoke(heardBeat)
                }
                delay(16L)
            }
        }
    }

    private fun stopUiTicker() {
        uiTickerJob?.cancel()
        uiTickerJob = null
    }

    companion object {
        /**
         * Returns exact `(quarterBeat, isDownbeat)` metronome click positions inside `[startBeat, endBeat)`.
         * Compound meters like `6/8` click gracefully on dotted-quarter beats (step = 1.5),
         * while simple meters (`2/4`, `3/4`, `4/4`) click every quarter note (step = 1.0).
         */
        fun buildMetronomeBeats(
            score: ParsedScore,
            startBeat: Double,
            endBeat: Double
        ): List<Pair<Double, Boolean>> {
            val result = mutableListOf<Pair<Double, Boolean>>()
            for (m in score.measures) {
                val mEnd = m.startBeat + m.durationBeats
                if (mEnd <= startBeat + 1e-6 || m.startBeat >= endBeat - 1e-6) continue
                val step = if (m.timeSignature.beatType == 8 && m.timeSignature.beats % 3 == 0) 1.5 else 1.0
                var offset = 0.0
                while (offset < m.durationBeats - 1e-6) {
                    val absBeat = m.startBeat + offset
                    if (absBeat >= startBeat - 1e-6 && absBeat < endBeat - 1e-6) {
                        result.add(absBeat to (offset < 1e-4))
                    }
                    offset += step
                }
            }
            return result
        }
    }
}
