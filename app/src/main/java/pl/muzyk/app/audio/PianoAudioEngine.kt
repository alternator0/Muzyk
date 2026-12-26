package pl.muzyk.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

enum class MuzykSeqCueKind {
    COUNT_IN,
    METRONOME,
    PIANO_NOTE,
    EARLY_INPUT_READY,
    COUNT_IN_FINISHED
}

data class MuzykSeqCue(
    val beat: Double,
    val priority: Int = 0,
    val kind: MuzykSeqCueKind,
    val midi: Int = 0,
    val velocity: Int = 84,
    val durationBeats: Double = 1.0,
    val accent: Boolean = false,
    val countInNumber: Int = 0
)

class MuzykSeqProgram(
    val startBeat: Double,
    val loopStartBeat: Double,
    val endBeat: Double,
    val loopSection: Boolean,
    val initialBpm: Double,
    cues: List<MuzykSeqCue>,
    val onCountInBeat: ((Int) -> Unit)? = null,
    val onEarlyInputReady: (() -> Unit)? = null,
    val onCountInFinished: (() -> Unit)? = null,
    val onFinished: (() -> Unit)? = null
) {
    val sortedCues: Array<MuzykSeqCue> =
        cues.sortedWith(compareBy<MuzykSeqCue> { it.beat }.thenBy { it.priority }).toTypedArray()
}

/**
 * Polyphonic multi-sampled Salamander Yamaha C5 Concert Grand Piano + Sample-Accurate Metronome Sequencer
 * running on a single low-latency 44.1 kHz AudioTrack streaming mixer thread.
 *
 * Adapted from Akordy's PianoSynthesizer:
 * - Zero coroutine delay() jitter: metronome clicks & piano notes are triggered down to the exact PCM sample
 * - Never pauses/flushes AudioTrack while a sequencer program is active (eliminates cold-start HAL jitter!)
 * - Latency-compensated heard-beat clock keeps scrolling notes, metronome audio, and MIDI evaluation locked
 * - Separate `metronomeVolume` (during playback) and `countInVolume` (mandatory 4-beat intro!)
 */
class PianoAudioEngine(context: Context? = null) {

    private val sampleRate = 44100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler: Handler? = try {
        Looper.getMainLooper()?.let { Handler(it) }
    } catch (_: Throwable) {
        null
    }

    private data class SampleZone(val rootMidi: Int, val sampleRate: Int, val pcm: ShortArray)

    private val pianoRootMidis = listOf(36, 39, 42, 45, 48, 51, 54, 57, 60, 63, 66, 69, 72, 75, 78, 81, 84)
    private val pianoZones = ConcurrentHashMap<Int, SampleZone>()

    // Pre-rendered metronome clicks: [style 0..2][0=beat, 1=accent]
    private val metronomeClicks: Array<Array<ShortArray>> = Array(3) { style ->
        arrayOf(
            renderMetronomeClick(style, accent = false),
            renderMetronomeClick(style, accent = true)
        )
    }

    @Volatile var enabled: Boolean = true
    @Volatile var pianoVolume: Float = 0.90f
    @Volatile var metronomeVolume: Float = 0.70f
    @Volatile var countInVolume: Float = 0.85f
    @Volatile var clickStyle: Int = 0
    @Volatile private var released = false
    @Volatile private var liveSustainDown = false

    private class ActiveVoice(
        val pcm: ShortArray,
        val rate: Double = 1.0,
        var pos: Double = 0.0,
        var delaySamples: Int = 0,
        val gain: Float = 1f,
        val lpAlpha: Float = 1.0f,
        var lpState: Float = 0f,
        val maxSamples: Int = 0,
        var elapsedSamples: Int = 0,
        val attackLength: Int = 180,
        @Volatile var releasing: Boolean = false,
        var releasePos: Int = 0,
        val releaseLength: Int = 4600
    )

    private class ActiveSequencerState(val program: MuzykSeqProgram) {
        var currentBeat: Double = program.startBeat
        var nextCueIndex: Int = 0
        var finishing: Boolean = false
        var tailSamplesRemaining: Int = 0
        @Volatile var stopped: Boolean = false
    }

    @Volatile private var activeSeq: ActiveSequencerState? = null
    @Volatile private var seqBpm: Double = 96.0
    @Volatile private var lastHeardBeat: Double = 0.0
    @Volatile private var lastHeardNanos: Long = 0L
    @Volatile private var lastHeardBpm: Double = 96.0
    @Volatile private var minHeardBeat: Double = 0.0
    @Volatile private var maxHeardBeat: Double = Double.MAX_VALUE

    private val pendingVoices = ConcurrentLinkedQueue<ActiveVoice>()
    private val liveNoteVoices = ConcurrentHashMap<Int, MutableList<ActiveVoice>>()
    private val sustainedNotes = ConcurrentHashMap.newKeySet<Int>()
    private val wakeLock = ReentrantLock()
    private val wakeCondition = wakeLock.newCondition()

    @Volatile private var mixerStarted = false

    init {
        if (context != null) {
            val appCtx = context.applicationContext
            scope.launch {
                for (m in pianoRootMidis) {
                    loadAssetWav(appCtx, "samples/piano/p_$m.wav")?.let { pcm ->
                        pianoZones[m] = SampleZone(m, 32000, pcm)
                    }
                }
            }
        }
    }

    private fun postUi(block: () -> Unit) {
        val h = mainHandler
        if (h != null) h.post(block) else block()
    }

    // ==================== SAMPLE-ACCURATE SEQUENCER API ====================

    fun startSequencer(program: MuzykSeqProgram) {
        if (released) return
        stopSequencer()
        val initialBpm = program.initialBpm.coerceIn(30.0, 260.0)
        seqBpm = initialBpm
        minHeardBeat = minOf(program.startBeat, program.loopStartBeat)
        maxHeardBeat = program.endBeat
        lastHeardBeat = program.startBeat
        lastHeardNanos = System.nanoTime()
        lastHeardBpm = initialBpm

        val state = ActiveSequencerState(program)
        activeSeq = state
        ensureMixerRunning()
        wakeLock.withLock { wakeCondition.signalAll() }
    }

    fun updateSequencerBpm(bpm: Double) {
        seqBpm = bpm.coerceIn(30.0, 260.0)
    }

    fun stopSequencer() {
        val prev = activeSeq
        if (prev != null) {
            prev.stopped = true
            activeSeq = null
        }
        stopAllNotes()
    }

    fun isSequencerRunning(): Boolean = activeSeq?.let { !it.stopped } == true

    fun getHeardBeatNow(): Double {
        if (!isSequencerRunning()) return lastHeardBeat
        val deltaSec = ((System.nanoTime() - lastHeardNanos) / 1_000_000_000.0).coerceIn(0.0, 0.030)
        return (lastHeardBeat + deltaSec * (lastHeardBpm / 60.0)).coerceIn(minHeardBeat, maxHeardBeat)
    }

    // ==================== DIRECT NOTE & METRONOME API ====================

    fun playNote(midi: Int, durationMs: Int = 900, velocity: Int = 88) {
        if (!enabled || released || pianoVolume <= 0.01f) return
        buildPianoVoice(midi, velocity, durationMs, pianoVolume * 0.86f)?.let { enqueueVoice(it) }
    }

    fun playLiveNoteOn(midi: Int, velocity: Int) {
        if (!enabled || released) return
        liveNoteVoices[midi]?.forEach { it.releasing = true }
        val v = buildPianoVoice(midi, velocity, durationMs = 0, gainScale = 0.92f) ?: return
        liveNoteVoices.computeIfAbsent(midi) { mutableListOf() }.apply {
            clear()
            add(v)
        }
        sustainedNotes.remove(midi)
        enqueueVoice(v)
    }

    fun playLiveNoteOff(midi: Int) {
        if (liveSustainDown) {
            sustainedNotes.add(midi)
            return
        }
        liveNoteVoices.remove(midi)?.forEach { it.releasing = true }
    }

    fun setLiveSustain(down: Boolean) {
        liveSustainDown = down
        if (!down) {
            val toRelease = sustainedNotes.toList()
            sustainedNotes.clear()
            toRelease.forEach { midi ->
                liveNoteVoices.remove(midi)?.forEach { it.releasing = true }
            }
        }
    }

    fun stopAllNotes() {
        liveSustainDown = false
        sustainedNotes.clear()
        liveNoteVoices.values.forEach { list -> list.forEach { it.releasing = true } }
        liveNoteVoices.clear()
    }

    /**
     * Plays a metronome click.
     * When `isCountIn = true`, ALWAYS uses `countInVolume` (floor 0.25f) regardless of `metronomeVolume`!
     */
    fun playMetronomeClick(accent: Boolean, isCountIn: Boolean = false) {
        buildMetronomeVoice(accent, isCountIn, delaySamples = 0)?.let { enqueueVoice(it) }
    }

    fun release() {
        released = true
        stopSequencer()
        wakeLock.withLock { wakeCondition.signalAll() }
    }

    private fun buildMetronomeVoice(accent: Boolean, isCountIn: Boolean, delaySamples: Int): ActiveVoice? {
        if (!enabled || released) return null
        val vol = if (isCountIn) countInVolume.coerceIn(0.25f, 1.0f) else metronomeVolume.coerceIn(0f, 1f)
        if (vol <= 0.01f) return null
        val style = clickStyle.coerceIn(0, metronomeClicks.lastIndex)
        val pcm = metronomeClicks[style][if (accent) 1 else 0]
        return ActiveVoice(
            pcm = pcm,
            delaySamples = delaySamples,
            gain = vol * 0.85f,
            attackLength = 16,
            releaseLength = 400
        )
    }

    private fun buildPianoVoice(
        midi: Int,
        velocity: Int,
        durationMs: Int,
        gainScale: Float,
        delaySamples: Int = 0
    ): ActiveVoice? {
        val clampedVel = velocity.coerceIn(1, 127)
        val velNorm = clampedVel / 127.0
        val dynGain = (0.16 + 0.84 * velNorm.pow(1.38)).toFloat() * gainScale
        val lpAlpha = (0.14 + 0.86 * velNorm.pow(1.25)).toFloat().coerceIn(0.14f, 0.99f)
        val maxSamples = if (durationMs > 0) (sampleRate * (durationMs / 1000.0)).toInt() else 0

        val nearestRoot = pianoRootMidis.minByOrNull { abs(it - midi) }
        val zone = nearestRoot?.let { pianoZones[it] }
        if (zone != null) {
            val pitchMul = 2.0.pow((midi - zone.rootMidi) / 12.0)
            val rate = (zone.sampleRate.toDouble() / sampleRate.toDouble()) * pitchMul
            return ActiveVoice(
                pcm = zone.pcm,
                rate = rate,
                delaySamples = delaySamples,
                gain = dynGain * 0.80f,
                lpAlpha = lpAlpha,
                maxSamples = maxSamples,
                attackLength = 200
            )
        }
        val fallback = renderFallbackPiano(midi, durationMs.coerceIn(350, 1500))
        return ActiveVoice(
            pcm = fallback,
            rate = 1.0,
            delaySamples = delaySamples,
            gain = dynGain * 0.72f,
            lpAlpha = lpAlpha,
            attackLength = 120
        )
    }

    private fun enqueueVoice(voice: ActiveVoice) {
        if (released || voice.pcm.isEmpty()) return
        ensureMixerRunning()
        pendingVoices.add(voice)
        wakeLock.withLock { wakeCondition.signalAll() }
    }

    private fun ensureMixerRunning() {
        if (mixerStarted || released) return
        wakeLock.withLock {
            if (mixerStarted || released) return
            mixerStarted = true
            Thread({ runMixerLoop() }, "MuzykAudioMixer").apply {
                priority = Thread.MAX_PRIORITY
                isDaemon = true
                start()
            }
        }
    }

    private fun runMixerLoop() {
        val blockSize = 256
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(blockSize * 4)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, blockSize * 4 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        } catch (_: Exception) {
            mixerStarted = false
            return
        }

        val bufferLatencySec = (track.bufferSizeInFrames.toDouble() / sampleRate.toDouble()).coerceIn(0.015, 0.110)
        val running = ArrayList<ActiveVoice>(48)
        val mix = FloatArray(blockSize)
        val out = ShortArray(blockSize)
        var idleBlocks = 0
        var isPlaying = false

        try {
            while (!released) {
                val seq = activeSeq?.takeIf { !it.stopped }
                if (seq != null) {
                    advanceSequencerBlock(seq, blockSize, bufferLatencySec, track.bufferSizeInFrames) { v ->
                        if (running.size >= 44) running.removeAt(0)
                        running.add(v)
                    }
                }

                while (true) {
                    val v = pendingVoices.poll() ?: break
                    if (running.size >= 44) running.removeAt(0)
                    running.add(v)
                }

                // NEVER pause/flush AudioTrack while a sequencer program is active!
                if (running.isEmpty() && seq == null) {
                    if (isPlaying) {
                        idleBlocks++
                        if (idleBlocks > 30) {
                            track.pause()
                            track.flush()
                            isPlaying = false
                            idleBlocks = 0
                        } else {
                            out.fill(0)
                            track.write(out, 0, blockSize)
                        }
                    } else {
                        wakeLock.withLock {
                            if (pendingVoices.isEmpty() && activeSeq == null && !released) {
                                wakeCondition.await(250, TimeUnit.MILLISECONDS)
                            }
                        }
                    }
                    continue
                }

                idleBlocks = 0
                if (!isPlaying) {
                    track.play()
                    isPlaying = true
                }

                mix.fill(0f)
                var idx = running.size - 1
                while (idx >= 0) {
                    val v = running[idx]
                    val pcm = v.pcm
                    val pcmLast = pcm.size - 1
                    var alive = true

                    for (s in 0 until blockSize) {
                        if (v.delaySamples > 0) {
                            v.delaySamples--
                            continue
                        }
                        val pInt = v.pos.toInt()
                        if (pInt >= pcmLast) {
                            alive = false
                            break
                        }
                        val frac = (v.pos - pInt).toFloat()
                        val rawSample = (pcm[pInt] + (pcm[pInt + 1] - pcm[pInt]) * frac) / 32768f
                        v.lpState += v.lpAlpha * (rawSample - v.lpState)
                        var env = v.gain

                        if (v.elapsedSamples < v.attackLength) {
                            val t = v.elapsedSamples.toFloat() / v.attackLength.toFloat()
                            env *= t * t * (3f - 2f * t)
                        }
                        if (v.maxSamples > 0 && v.elapsedSamples >= v.maxSamples && !v.releasing) {
                            v.releasing = true
                        }
                        if (v.releasing) {
                            val rel = 1f - (v.releasePos.toFloat() / v.releaseLength.toFloat())
                            if (rel <= 0f) {
                                alive = false
                                break
                            }
                            env *= rel * rel
                            v.releasePos++
                        }

                        mix[s] += v.lpState * env
                        v.pos += v.rate
                        v.elapsedSamples++
                    }

                    if (!alive) running.removeAt(idx)
                    idx--
                }

                for (s in 0 until blockSize) {
                    val softClipped = tanh(mix[s].toDouble() * 0.92).toFloat()
                    out[s] = (softClipped * 32700f).toInt().coerceIn(-32768, 32767).toShort()
                }
                track.write(out, 0, blockSize)
            }
        } catch (_: Throwable) {
        } finally {
            try {
                track.stop()
                track.release()
            } catch (_: Throwable) {}
            mixerStarted = false
        }
    }

    private fun advanceSequencerBlock(
        seq: ActiveSequencerState,
        blockSize: Int,
        bufferLatencySec: Double,
        bufferSizeInFrames: Int,
        addVoice: (ActiveVoice) -> Unit
    ) {
        val bpmNow = seqBpm.coerceIn(30.0, 260.0)
        val beatsPerSample = (bpmNow / 60.0) / sampleRate.toDouble()
        val blockBeats = blockSize * beatsPerSample
        val prog = seq.program

        if (!seq.finishing) {
            var remainingBeats = blockBeats
            var sampleOffset = 0
            while (remainingBeats > 1e-12 && !seq.finishing && !seq.stopped) {
                val rangeStart = seq.currentBeat
                val targetEnd = rangeStart + remainingBeats
                if (targetEnd < prog.endBeat) {
                    dispatchCuesInRange(seq, rangeStart, targetEnd, sampleOffset, bpmNow, beatsPerSample, blockSize, addVoice)
                    seq.currentBeat = targetEnd
                    remainingBeats = 0.0
                } else {
                    dispatchCuesInRange(seq, rangeStart, prog.endBeat + 1e-6, sampleOffset, bpmNow, beatsPerSample, blockSize, addVoice)
                    val consumedBeats = (prog.endBeat - rangeStart).coerceAtLeast(0.0)
                    sampleOffset += (consumedBeats / beatsPerSample).toInt()
                    remainingBeats = (remainingBeats - consumedBeats).coerceAtLeast(0.0)

                    if (prog.loopSection && prog.endBeat > prog.loopStartBeat) {
                        seq.currentBeat = prog.loopStartBeat
                        val restartIdx = prog.sortedCues.indexOfFirst { it.beat >= prog.loopStartBeat - 1e-6 }
                        seq.nextCueIndex = if (restartIdx < 0) prog.sortedCues.size else restartIdx
                    } else {
                        seq.currentBeat = prog.endBeat
                        seq.finishing = true
                        seq.tailSamplesRemaining = (bufferSizeInFrames + (sampleRate * 0.18).toInt()).coerceAtLeast(4096)
                        remainingBeats = 0.0
                    }
                }
            }
        } else {
            seq.tailSamplesRemaining -= blockSize
            if (seq.tailSamplesRemaining <= 0) {
                seq.stopped = true
                if (activeSeq === seq) activeSeq = null
                postUi { prog.onFinished?.invoke() }
            }
        }

        val latencyBeats = bufferLatencySec * (bpmNow / 60.0)
        val heard = if (seq.finishing) {
            prog.endBeat
        } else {
            (seq.currentBeat - latencyBeats).coerceIn(minHeardBeat, maxHeardBeat)
        }
        lastHeardBeat = heard
        lastHeardNanos = System.nanoTime()
        lastHeardBpm = bpmNow
    }

    private fun dispatchCuesInRange(
        seq: ActiveSequencerState,
        rangeStart: Double,
        rangeEnd: Double,
        sampleOffset: Int,
        bpmNow: Double,
        beatsPerSample: Double,
        blockSize: Int,
        addVoice: (ActiveVoice) -> Unit
    ) {
        val cues = seq.program.sortedCues
        while (seq.nextCueIndex < cues.size) {
            val cue = cues[seq.nextCueIndex]
            if (cue.beat >= rangeEnd - 1e-9) break
            if (cue.beat >= rangeStart - 1e-9) {
                val offSamples = (sampleOffset + ((cue.beat - rangeStart).coerceAtLeast(0.0) / beatsPerSample).toInt())
                    .coerceIn(0, blockSize - 1)
                dispatchSeqCue(cue, offSamples, bpmNow, seq.program, addVoice)
            }
            seq.nextCueIndex++
        }
    }

    private fun dispatchSeqCue(
        cue: MuzykSeqCue,
        offSamples: Int,
        bpmNow: Double,
        program: MuzykSeqProgram,
        addVoice: (ActiveVoice) -> Unit
    ) {
        when (cue.kind) {
            MuzykSeqCueKind.COUNT_IN -> {
                buildMetronomeVoice(accent = cue.accent, isCountIn = true, delaySamples = offSamples)?.let(addVoice)
                val beatNum = cue.countInNumber
                postUi { program.onCountInBeat?.invoke(beatNum) }
            }
            MuzykSeqCueKind.METRONOME -> {
                buildMetronomeVoice(accent = cue.accent, isCountIn = false, delaySamples = offSamples)?.let(addVoice)
            }
            MuzykSeqCueKind.PIANO_NOTE -> {
                if (enabled && pianoVolume > 0.01f) {
                    val durMs = ((cue.durationBeats * 60_000.0 / bpmNow).roundToInt()).coerceIn(120, 3000)
                    buildPianoVoice(cue.midi, cue.velocity, durMs, pianoVolume * 0.86f, delaySamples = offSamples)
                        ?.let(addVoice)
                }
            }
            MuzykSeqCueKind.EARLY_INPUT_READY -> {
                postUi { program.onEarlyInputReady?.invoke() }
            }
            MuzykSeqCueKind.COUNT_IN_FINISHED -> {
                postUi { program.onCountInFinished?.invoke() }
            }
        }
    }

    private fun renderMetronomeClick(style: Int, accent: Boolean): ShortArray {
        val len = (sampleRate * 0.055).toInt()
        val arr = ShortArray(len)
        val freq = when (style) {
            1 -> if (accent) 920.0 else 680.0
            2 -> if (accent) 1680.0 else 1180.0
            else -> if (accent) 1320.0 else 880.0
        }
        val decay = when (style) {
            1 -> 90.0
            2 -> 42.0
            else -> 68.0
        }
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * decay)
            val body = sin(2.0 * PI * freq * t) + 0.35 * sin(2.0 * PI * freq * 2.02 * t)
            val sample = (body * env * (if (accent) 0.88 else 0.70)).coerceIn(-1.0, 1.0)
            arr[i] = (sample * 32000.0).toInt().toShort()
        }
        return arr
    }

    private fun renderFallbackPiano(midi: Int, durationMs: Int): ShortArray {
        val len = (sampleRate * (durationMs / 1000.0)).toInt().coerceAtLeast(1000)
        val arr = ShortArray(len)
        val freq = 440.0 * 2.0.pow((midi - 69) / 12.0)
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 3.1)
            val wave = 0.62 * sin(2.0 * PI * freq * t) +
                0.26 * sin(2.0 * PI * freq * 2.0 * t) +
                0.12 * sin(2.0 * PI * freq * 3.0 * t)
            arr[i] = ((wave * env).coerceIn(-1.0, 1.0) * 28000.0).toInt().toShort()
        }
        return arr
    }

    private fun loadAssetWav(context: Context, assetPath: String): ShortArray? {
        return try {
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            if (bytes.size <= 44) return null
            var offset = 12
            var dataStart = 44
            var dataSize = bytes.size - 44
            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") {
                    dataStart = offset + 8
                    dataSize = size.coerceAtMost(bytes.size - dataStart)
                    break
                }
                offset += 8 + size + (size and 1)
            }
            val count = dataSize / 2
            val pcm = ShortArray(count)
            val bb = ByteBuffer.wrap(bytes, dataStart, count * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) pcm[i] = bb.short
            pcm
        } catch (_: Throwable) {
            null
        }
    }
}
