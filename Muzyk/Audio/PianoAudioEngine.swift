import AVFoundation
import Foundation
import os

enum MuzykSeqCueKind {
    case countIn
    case metronome
    case pianoNote
    case earlyInputReady
    case countInFinished
}

struct MuzykSeqCue {
    let beat: Double
    let priority: Int
    let kind: MuzykSeqCueKind
    let midi: Int
    let velocity: Int
    let durationBeats: Double
    let accent: Bool
    let countInNumber: Int

    init(
        beat: Double,
        priority: Int = 0,
        kind: MuzykSeqCueKind,
        midi: Int = 0,
        velocity: Int = 84,
        durationBeats: Double = 1.0,
        accent: Bool = false,
        countInNumber: Int = 0
    ) {
        self.beat = beat
        self.priority = priority
        self.kind = kind
        self.midi = midi
        self.velocity = velocity
        self.durationBeats = durationBeats
        self.accent = accent
        self.countInNumber = countInNumber
    }
}

final class MuzykSeqProgram {
    let startBeat: Double
    let loopStartBeat: Double
    let endBeat: Double
    let loopSection: Bool
    let initialBpm: Double
    let sortedCues: [MuzykSeqCue]
    let onCountInBeat: ((Int) -> Void)?
    let onEarlyInputReady: (() -> Void)?
    let onCountInFinished: (() -> Void)?
    let onFinished: (() -> Void)?

    init(
        startBeat: Double,
        loopStartBeat: Double,
        endBeat: Double,
        loopSection: Bool,
        initialBpm: Double,
        cues: [MuzykSeqCue],
        onCountInBeat: ((Int) -> Void)? = nil,
        onEarlyInputReady: (() -> Void)? = nil,
        onCountInFinished: (() -> Void)? = nil,
        onFinished: (() -> Void)? = nil
    ) {
        self.startBeat = startBeat
        self.loopStartBeat = loopStartBeat
        self.endBeat = endBeat
        self.loopSection = loopSection
        self.initialBpm = initialBpm
        self.sortedCues = cues.sorted { a, b in
            if a.beat != b.beat { return a.beat < b.beat }
            return a.priority < b.priority
        }
        self.onCountInBeat = onCountInBeat
        self.onEarlyInputReady = onEarlyInputReady
        self.onCountInFinished = onCountInFinished
        self.onFinished = onFinished
    }
}

/// Polyphonic multi-sampled Salamander Yamaha C5 Concert Grand Piano + sample-accurate
/// metronome sequencer running inside an AVAudioEngine + AVAudioSourceNode render callback.
/// Gracefully degrades on headless CI simulators without audio hardware.
final class PianoAudioEngine {

    private let sampleRate: Double = 44_100.0
    private let pianoRootMidis = [36, 39, 42, 45, 48, 51, 54, 57, 60, 63, 66, 69, 72, 75, 78, 81, 84]

    private struct SampleZone {
        let rootMidi: Int
        let sampleRate: Double
        let pcm: [Float]
    }

    private final class ActiveVoice {
        let pcm: [Float]
        let rate: Double
        var pos: Double = 0.0
        var delaySamples: Int
        let gain: Float
        let lpAlpha: Float
        var lpState: Float = 0.0
        let maxSamples: Int
        var elapsedSamples: Int = 0
        let attackLength: Int
        var releasing: Bool = false
        var releasePos: Int = 0
        let releaseLength: Int
        let liveMidi: Int?

        init(
            pcm: [Float],
            rate: Double = 1.0,
            delaySamples: Int = 0,
            gain: Float = 1.0,
            lpAlpha: Float = 1.0,
            maxSamples: Int = 0,
            attackLength: Int = 180,
            releaseLength: Int = 4600,
            liveMidi: Int? = nil
        ) {
            self.pcm = pcm
            self.rate = rate
            self.delaySamples = delaySamples
            self.gain = gain
            self.lpAlpha = lpAlpha
            self.maxSamples = maxSamples
            self.attackLength = attackLength
            self.releaseLength = releaseLength
            self.liveMidi = liveMidi
        }
    }

    private final class ActiveSequencerState {
        let program: MuzykSeqProgram
        var currentBeat: Double
        var nextCueIndex: Int = 0
        var finishing: Bool = false
        var tailSamplesRemaining: Int = 0
        var stopped: Bool = false

        init(program: MuzykSeqProgram) {
            self.program = program
            self.currentBeat = program.startBeat
        }
    }

    private let lockPtr: UnsafeMutablePointer<os_unfair_lock_s>
    private var pianoZones: [Int: SampleZone] = [:]
    private let metronomeClicks: [[[Float]]] // [style 0..2][0=beat, 1=accent]
    private var fallbackCache: [Int: [Float]] = [:]

    private var activeVoices: [ActiveVoice] = []
    private var sustainedMidis: Set<Int> = []
    private var liveSustainDown: Bool = false
    private var activeSeq: ActiveSequencerState?
    private var seqBpm: Double = 96.0
    private var lastHeardBeat: Double = 0.0
    private var lastHeardHostTime: UInt64 = 0
    private var lastHeardBpm: Double = 96.0
    private var minHeardBeat: Double = 0.0
    private var maxHeardBeat: Double = .greatestFiniteMagnitude
    private var bufferLatencySec: Double = 0.024

    var enabled: Bool = true
    var pianoVolume: Float = 0.90
    var metronomeVolume: Float = 0.70
    var countInVolume: Float = 0.85
    var clickStyle: Int = 0

    private var engine: AVAudioEngine?
    private var sourceNode: AVAudioSourceNode?
    private var engineStarted: Bool = false
    private var released: Bool = false

    private let machTimebaseNumer: UInt64
    private let machTimebaseDenom: UInt64

    init(loadSamples: Bool = true) {
        self.lockPtr = .allocate(capacity: 1)
        self.lockPtr.initialize(to: os_unfair_lock_s())

        var info = mach_timebase_info_data_t()
        mach_timebase_info(&info)
        self.machTimebaseNumer = UInt64(max(1, info.numer))
        self.machTimebaseDenom = UInt64(max(1, info.denom))

        self.metronomeClicks = (0..<3).map { style in
            [
                Self.renderMetronomeClick(sampleRate: 44_100.0, style: style, accent: false),
                Self.renderMetronomeClick(sampleRate: 44_100.0, style: style, accent: true)
            ]
        }

        if loadSamples {
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.loadBundledSamples()
            }
        }
    }

    deinit {
        release()
        lockPtr.deinitialize(count: 1)
        lockPtr.deallocate()
    }

    private func withLock<T>(_ body: () -> T) -> T {
        os_unfair_lock_lock(lockPtr)
        defer { os_unfair_lock_unlock(lockPtr) }
        return body()
    }

    private func nowNanos() -> UInt64 {
        let ticks = mach_absolute_time()
        return ticks &* machTimebaseNumer / machTimebaseDenom
    }

    private func loadBundledSamples() {
        var loaded: [Int: SampleZone] = [:]
        for midi in pianoRootMidis {
            let name = "p_\(midi)"
            let url = Bundle.main.url(forResource: name, withExtension: "wav", subdirectory: "Samples/piano")
                ?? Bundle.main.url(forResource: name, withExtension: "wav")
            if let url = url, let data = try? Data(contentsOf: url), let pcm = Self.decodeWavPCM16Mono(data) {
                loaded[midi] = SampleZone(rootMidi: midi, sampleRate: 32_000.0, pcm: pcm)
            }
        }
        if !loaded.isEmpty {
            withLock {
                self.pianoZones = loaded
            }
        }
    }

    private func ensureEngineStarted() {
        if engineStarted || released { return }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
            try? session.setPreferredSampleRate(sampleRate)
            try? session.setPreferredIOBufferDuration(0.0116)
            try session.setActive(true)

            let avEngine = AVAudioEngine()
            guard let format = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1) else {
                return
            }

            let node = AVAudioSourceNode(format: format) { [weak self] _, _, frameCount, audioBufferList -> OSStatus in
                guard let self = self else { return noErr }
                let abl = UnsafeMutableAudioBufferListPointer(audioBufferList)
                guard let outBuf = abl.first, let ptr = outBuf.mData?.assumingMemoryBound(to: Float.self) else {
                    return noErr
                }
                self.renderBlock(out: ptr, frameCount: Int(frameCount))
                return noErr
            }

            avEngine.attach(node)
            avEngine.connect(node, to: avEngine.mainMixerNode, format: format)
            avEngine.prepare()
            try avEngine.start()

            let latency = max(0.015, min(0.110, session.outputLatency + session.ioBufferDuration))
            withLock {
                self.bufferLatencySec = latency
            }
            self.sourceNode = node
            self.engine = avEngine
            self.engineStarted = true
        } catch {
            // Headless CI simulators may lack audio output; fail gracefully without crashing.
            self.engine = nil
            self.sourceNode = nil
            self.engineStarted = false
        }
    }

    // MARK: - Sequencer API

    func startSequencer(_ program: MuzykSeqProgram) {
        if released { return }
        stopSequencer()
        ensureEngineStarted()

        let initialBpm = max(30.0, min(260.0, program.initialBpm))
        let now = nowNanos()
        withLock {
            self.seqBpm = initialBpm
            self.minHeardBeat = min(program.startBeat, program.loopStartBeat)
            self.maxHeardBeat = program.endBeat
            self.lastHeardBeat = program.startBeat
            self.lastHeardHostTime = now
            self.lastHeardBpm = initialBpm
            self.activeSeq = ActiveSequencerState(program: program)
        }
    }

    func updateSequencerBpm(_ bpm: Double) {
        let clamped = max(30.0, min(260.0, bpm))
        withLock {
            self.seqBpm = clamped
        }
    }

    func stopSequencer() {
        withLock {
            if let prev = self.activeSeq {
                prev.stopped = true
                self.activeSeq = nil
            }
            self.liveSustainDown = false
            self.sustainedMidis.removeAll(keepingCapacity: true)
            for v in self.activeVoices where v.liveMidi != nil {
                v.releasing = true
            }
        }
    }

    func isSequencerRunning() -> Bool {
        withLock {
            guard let seq = activeSeq else { return false }
            return !seq.stopped
        }
    }

    func getHeardBeatNow() -> Double {
        let now = nowNanos()
        return withLock {
            guard let seq = activeSeq, !seq.stopped else { return lastHeardBeat }
            let rawDelta = now >= lastHeardHostTime ? Double(now - lastHeardHostTime) / 1_000_000_000.0 : 0.0
            let deltaSec = max(0.0, min(0.030, rawDelta))
            let interpolated = lastHeardBeat + deltaSec * (lastHeardBpm / 60.0)
            return max(minHeardBeat, min(maxHeardBeat, interpolated))
        }
    }

    // MARK: - Direct Note & Metronome API

    func playNote(midi: Int, durationMs: Int = 900, velocity: Int = 88) {
        guard enabled && !released && pianoVolume > 0.01 else { return }
        ensureEngineStarted()
        withLock {
            if let v = buildPianoVoiceLocked(midi: midi, velocity: velocity, durationMs: durationMs, gainScale: pianoVolume * 0.86) {
                enqueueVoiceLocked(v)
            }
        }
    }

    func playLiveNoteOn(midi: Int, velocity: Int) {
        guard enabled && !released else { return }
        ensureEngineStarted()
        withLock {
            for v in activeVoices where v.liveMidi == midi {
                v.releasing = true
            }
            sustainedMidis.remove(midi)
            if let v = buildPianoVoiceLocked(midi: midi, velocity: velocity, durationMs: 0, gainScale: 0.92, liveMidi: midi) {
                enqueueVoiceLocked(v)
            }
        }
    }

    func playLiveNoteOff(midi: Int) {
        withLock {
            if liveSustainDown {
                sustainedMidis.insert(midi)
                return
            }
            for v in activeVoices where v.liveMidi == midi {
                v.releasing = true
            }
        }
    }

    func setLiveSustain(_ down: Bool) {
        withLock {
            liveSustainDown = down
            if !down {
                let toRelease = sustainedMidis
                sustainedMidis.removeAll(keepingCapacity: true)
                for v in activeVoices {
                    if let m = v.liveMidi, toRelease.contains(m) {
                        v.releasing = true
                    }
                }
            }
        }
    }

    func stopAllNotes() {
        withLock {
            liveSustainDown = false
            sustainedMidis.removeAll(keepingCapacity: true)
            for v in activeVoices where v.liveMidi != nil {
                v.releasing = true
            }
        }
    }

    func playMetronomeClick(accent: Bool, isCountIn: Bool = false) {
        guard enabled && !released else { return }
        ensureEngineStarted()
        withLock {
            if let v = buildMetronomeVoiceLocked(accent: accent, isCountIn: isCountIn, delaySamples: 0) {
                enqueueVoiceLocked(v)
            }
        }
    }

    func release() {
        released = true
        stopSequencer()
        engine?.stop()
        engine = nil
        sourceNode = nil
        engineStarted = false
    }

    // MARK: - Audio Render Callback

    private func renderBlock(out: UnsafeMutablePointer<Float>, frameCount: Int) {
        for i in 0..<frameCount { out[i] = 0.0 }
        var uiCallbacks: [() -> Void] = []
        let now = nowNanos()

        withLock {
            if let seq = activeSeq, !seq.stopped {
                advanceSequencerBlockLocked(seq: seq, blockSize: frameCount, nowNanos: now, uiCallbacks: &uiCallbacks)
            }

            if activeVoices.isEmpty { return }

            var idx = activeVoices.count - 1
            while idx >= 0 {
                let v = activeVoices[idx]
                let pcm = v.pcm
                let pcmLast = pcm.count - 1
                if pcmLast <= 0 {
                    activeVoices.remove(at: idx)
                    idx -= 1
                    continue
                }

                var alive = true
                for s in 0..<frameCount {
                    if v.delaySamples > 0 {
                        v.delaySamples -= 1
                        continue
                    }
                    let pInt = Int(v.pos)
                    if pInt >= pcmLast {
                        alive = false
                        break
                    }
                    let frac = Float(v.pos - Double(pInt))
                    let rawSample = pcm[pInt] + (pcm[pInt + 1] - pcm[pInt]) * frac
                    v.lpState += v.lpAlpha * (rawSample - v.lpState)
                    var env = v.gain

                    if v.elapsedSamples < v.attackLength {
                        let t = Float(v.elapsedSamples) / Float(max(1, v.attackLength))
                        env *= t * t * (3.0 - 2.0 * t)
                    }
                    if v.maxSamples > 0 && v.elapsedSamples >= v.maxSamples && !v.releasing {
                        v.releasing = true
                    }
                    if v.releasing {
                        let rel = 1.0 - Float(v.releasePos) / Float(max(1, v.releaseLength))
                        if rel <= 0.0 {
                            alive = false
                            break
                        }
                        env *= rel * rel
                        v.releasePos += 1
                    }

                    out[s] += v.lpState * env
                    v.pos += v.rate
                    v.elapsedSamples += 1
                }

                if !alive {
                    activeVoices.remove(at: idx)
                }
                idx -= 1
            }

            for s in 0..<frameCount {
                out[s] = tanh(out[s] * 0.92)
            }
        }

        if !uiCallbacks.isEmpty {
            DispatchQueue.main.async {
                for cb in uiCallbacks { cb() }
            }
        }
    }

    private func advanceSequencerBlockLocked(
        seq: ActiveSequencerState,
        blockSize: Int,
        nowNanos: UInt64,
        uiCallbacks: inout [() -> Void]
    ) {
        let bpmNow = max(30.0, min(260.0, seqBpm))
        let beatsPerSample = (bpmNow / 60.0) / sampleRate
        let blockBeats = Double(blockSize) * beatsPerSample
        let prog = seq.program

        if !seq.finishing {
            var remainingBeats = blockBeats
            var sampleOffset = 0
            while remainingBeats > 1e-12 && !seq.finishing && !seq.stopped {
                let rangeStart = seq.currentBeat
                let targetEnd = rangeStart + remainingBeats
                if targetEnd < prog.endBeat {
                    dispatchCuesInRangeLocked(
                        seq: seq, rangeStart: rangeStart, rangeEnd: targetEnd,
                        sampleOffset: sampleOffset, bpmNow: bpmNow,
                        beatsPerSample: beatsPerSample, blockSize: blockSize,
                        uiCallbacks: &uiCallbacks
                    )
                    seq.currentBeat = targetEnd
                    remainingBeats = 0.0
                } else {
                    dispatchCuesInRangeLocked(
                        seq: seq, rangeStart: rangeStart, rangeEnd: prog.endBeat + 1e-6,
                        sampleOffset: sampleOffset, bpmNow: bpmNow,
                        beatsPerSample: beatsPerSample, blockSize: blockSize,
                        uiCallbacks: &uiCallbacks
                    )
                    let consumedBeats = max(0.0, prog.endBeat - rangeStart)
                    sampleOffset += Int(consumedBeats / beatsPerSample)
                    remainingBeats = max(0.0, remainingBeats - consumedBeats)

                    if prog.loopSection && prog.endBeat > prog.loopStartBeat {
                        seq.currentBeat = prog.loopStartBeat
                        if let restartIdx = prog.sortedCues.firstIndex(where: { $0.beat >= prog.loopStartBeat - 1e-6 }) {
                            seq.nextCueIndex = restartIdx
                        } else {
                            seq.nextCueIndex = prog.sortedCues.count
                        }
                    } else {
                        seq.currentBeat = prog.endBeat
                        seq.finishing = true
                        seq.tailSamplesRemaining = max(4096, Int((bufferLatencySec + 0.18) * sampleRate))
                        remainingBeats = 0.0
                    }
                }
            }
        } else {
            seq.tailSamplesRemaining -= blockSize
            if seq.tailSamplesRemaining <= 0 {
                seq.stopped = true
                if activeSeq === seq { activeSeq = nil }
                if let onFinished = prog.onFinished {
                    uiCallbacks.append(onFinished)
                }
            }
        }

        let latencyBeats = bufferLatencySec * (bpmNow / 60.0)
        let heard = seq.finishing
            ? prog.endBeat
            : max(minHeardBeat, min(maxHeardBeat, seq.currentBeat - latencyBeats))
        lastHeardBeat = heard
        lastHeardHostTime = nowNanos
        lastHeardBpm = bpmNow
    }

    private func dispatchCuesInRangeLocked(
        seq: ActiveSequencerState,
        rangeStart: Double,
        rangeEnd: Double,
        sampleOffset: Int,
        bpmNow: Double,
        beatsPerSample: Double,
        blockSize: Int,
        uiCallbacks: inout [() -> Void]
    ) {
        let cues = seq.program.sortedCues
        while seq.nextCueIndex < cues.count {
            let cue = cues[seq.nextCueIndex]
            if cue.beat >= rangeEnd - 1e-9 { break }
            if cue.beat >= rangeStart - 1e-9 {
                let rawOff = sampleOffset + Int(max(0.0, cue.beat - rangeStart) / beatsPerSample)
                let offSamples = max(0, min(blockSize - 1, rawOff))
                dispatchSeqCueLocked(cue: cue, offSamples: offSamples, bpmNow: bpmNow, program: seq.program, uiCallbacks: &uiCallbacks)
            }
            seq.nextCueIndex += 1
        }
    }

    private func dispatchSeqCueLocked(
        cue: MuzykSeqCue,
        offSamples: Int,
        bpmNow: Double,
        program: MuzykSeqProgram,
        uiCallbacks: inout [() -> Void]
    ) {
        switch cue.kind {
        case .countIn:
            if let v = buildMetronomeVoiceLocked(accent: cue.accent, isCountIn: true, delaySamples: offSamples) {
                enqueueVoiceLocked(v)
            }
            if let cb = program.onCountInBeat {
                let num = cue.countInNumber
                uiCallbacks.append { cb(num) }
            }

        case .metronome:
            if let v = buildMetronomeVoiceLocked(accent: cue.accent, isCountIn: false, delaySamples: offSamples) {
                enqueueVoiceLocked(v)
            }

        case .pianoNote:
            if enabled && pianoVolume > 0.01 {
                let durMs = max(120, min(3000, Int((cue.durationBeats * 60_000.0 / bpmNow).rounded())))
                if let v = buildPianoVoiceLocked(midi: cue.midi, velocity: cue.velocity, durationMs: durMs, gainScale: pianoVolume * 0.86, delaySamples: offSamples) {
                    enqueueVoiceLocked(v)
                }
            }

        case .earlyInputReady:
            if let cb = program.onEarlyInputReady {
                uiCallbacks.append(cb)
            }

        case .countInFinished:
            if let cb = program.onCountInFinished {
                uiCallbacks.append(cb)
            }
        }
    }

    private func enqueueVoiceLocked(_ voice: ActiveVoice) {
        if activeVoices.count >= 44 {
            activeVoices.removeFirst()
        }
        activeVoices.append(voice)
    }

    private func buildMetronomeVoiceLocked(accent: Bool, isCountIn: Bool, delaySamples: Int) -> ActiveVoice? {
        guard enabled && !released else { return nil }
        let vol = isCountIn ? max(0.25, min(1.0, countInVolume)) : max(0.0, min(1.0, metronomeVolume))
        if vol <= 0.01 { return nil }
        let style = max(0, min(metronomeClicks.count - 1, clickStyle))
        let pcm = metronomeClicks[style][accent ? 1 : 0]
        return ActiveVoice(
            pcm: pcm,
            rate: 1.0,
            delaySamples: delaySamples,
            gain: vol * 0.85,
            lpAlpha: 1.0,
            maxSamples: 0,
            attackLength: 16,
            releaseLength: 400
        )
    }

    private func buildPianoVoiceLocked(
        midi: Int,
        velocity: Int,
        durationMs: Int,
        gainScale: Float,
        delaySamples: Int = 0,
        liveMidi: Int? = nil
    ) -> ActiveVoice? {
        let clampedVel = max(1, min(127, velocity))
        let velNorm = Double(clampedVel) / 127.0
        let dynGain = Float(0.16 + 0.84 * pow(velNorm, 1.38)) * gainScale
        let lpAlpha = max(0.14, min(0.99, Float(0.14 + 0.86 * pow(velNorm, 1.25))))
        let maxSamples = durationMs > 0 ? Int(sampleRate * (Double(durationMs) / 1000.0)) : 0

        if let nearestRoot = pianoRootMidis.min(by: { abs($0 - midi) < abs($1 - midi) }),
           let zone = pianoZones[nearestRoot] {
            let pitchMul = pow(2.0, Double(midi - zone.rootMidi) / 12.0)
            let rate = (zone.sampleRate / sampleRate) * pitchMul
            return ActiveVoice(
                pcm: zone.pcm,
                rate: rate,
                delaySamples: delaySamples,
                gain: dynGain * 0.80,
                lpAlpha: lpAlpha,
                maxSamples: maxSamples,
                attackLength: 200,
                liveMidi: liveMidi
            )
        }

        let pcm: [Float]
        if let cached = fallbackCache[midi] {
            pcm = cached
        } else {
            let rendered = Self.renderFallbackPiano(sampleRate: sampleRate, midi: midi, durationMs: 1200)
            fallbackCache[midi] = rendered
            pcm = rendered
        }
        return ActiveVoice(
            pcm: pcm,
            rate: 1.0,
            delaySamples: delaySamples,
            gain: dynGain * 0.72,
            lpAlpha: lpAlpha,
            maxSamples: maxSamples,
            attackLength: 120,
            liveMidi: liveMidi
        )
    }

    // MARK: - Synthesis & WAV Decoding

    private static func renderMetronomeClick(sampleRate: Double, style: Int, accent: Bool) -> [Float] {
        let len = Int(sampleRate * 0.055)
        var arr = [Float](repeating: 0, count: len)
        let freq: Double
        let decay: Double
        switch style {
        case 1:
            freq = accent ? 920.0 : 680.0
            decay = 90.0
        case 2:
            freq = accent ? 1680.0 : 1180.0
            decay = 42.0
        default:
            freq = accent ? 1320.0 : 880.0
            decay = 68.0
        }
        let amp = accent ? 0.88 : 0.70
        for i in 0..<len {
            let t = Double(i) / sampleRate
            let env = exp(-t * decay)
            let body = sin(2.0 * .pi * freq * t) + 0.35 * sin(2.0 * .pi * freq * 2.02 * t)
            arr[i] = Float(max(-1.0, min(1.0, body * env * amp)))
        }
        return arr
    }

    private static func renderFallbackPiano(sampleRate: Double, midi: Int, durationMs: Int) -> [Float] {
        let len = max(1000, Int(sampleRate * (Double(durationMs) / 1000.0)))
        var arr = [Float](repeating: 0, count: len)
        let freq = 440.0 * pow(2.0, Double(midi - 69) / 12.0)
        for i in 0..<len {
            let t = Double(i) / sampleRate
            let env = exp(-t * 3.1)
            let wave = 0.62 * sin(2.0 * .pi * freq * t) +
                0.26 * sin(2.0 * .pi * freq * 2.0 * t) +
                0.12 * sin(2.0 * .pi * freq * 3.0 * t)
            arr[i] = Float(max(-1.0, min(1.0, wave * env)))
        }
        return arr
    }

    private static func decodeWavPCM16Mono(_ data: Data) -> [Float]? {
        let bytes = [UInt8](data)
        guard bytes.count > 44 else { return nil }
        var offset = 12
        var dataStart = 44
        var dataSize = bytes.count - 44

        while offset + 8 <= bytes.count {
            let id = String(bytes: bytes[offset..<(offset + 4)], encoding: .ascii) ?? ""
            let size = Int(UInt32(bytes[offset + 4]) |
                           (UInt32(bytes[offset + 5]) << 8) |
                           (UInt32(bytes[offset + 6]) << 16) |
                           (UInt32(bytes[offset + 7]) << 24))
            if id == "data" {
                dataStart = offset + 8
                dataSize = min(size, bytes.count - dataStart)
                break
            }
            offset += 8 + size + (size & 1)
        }

        let sampleCount = dataSize / 2
        guard sampleCount > 0 else { return nil }
        var pcm = [Float](repeating: 0, count: sampleCount)
        for i in 0..<sampleCount {
            let lo = UInt16(bytes[dataStart + i * 2])
            let hi = UInt16(bytes[dataStart + i * 2 + 1])
            let sample = Int16(bitPattern: lo | (hi << 8))
            pcm[i] = Float(sample) / 32_768.0
        }
        return pcm
    }
}
