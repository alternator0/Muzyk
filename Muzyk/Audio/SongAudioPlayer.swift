import Combine
import Foundation

struct AudioPlayerState: Equatable {
    var activeSongId: String? = nil
    var isPlaying: Bool = false
    var isCountIn: Bool = false
    /// 1..4 during the mandatory 4-beat count-in, 0 otherwise.
    var countInBeat: Int = 0
    var positionMs: Int64 = 0
    var durationMs: Int64 = 0
    var currentBeat: Double = 0.0
}

struct MetronomeBeatMark: Equatable {
    let beat: Double
    let isDownbeat: Bool
}

/// Sample-accurate audio player driven by `PianoAudioEngine`'s render-thread sequencer.
final class SongAudioPlayer: ObservableObject {
    private let engine: PianoAudioEngine
    @Published private(set) var state = AudioPlayerState()

    private var uiTimer: Timer?
    private var loadedScore: ParsedScore?
    private var activeBpmScale: Float = 1.0
    private var activeBaseBpm: Int = 96

    init(engine: PianoAudioEngine) {
        self.engine = engine
    }

    deinit {
        stopUiTicker()
    }

    func liveBeatNow() -> Double {
        if engine.isSequencerRunning() {
            return engine.getHeardBeatNow()
        }
        return state.currentBeat
    }

    func playListen(
        score: ParsedScore,
        startBeat: Double = 0.0,
        endBeat: Double? = nil,
        bpmScale: Float = 1.0,
        loopSection: Bool = false,
        onFinished: (() -> Void)? = nil
    ) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        activeBpmScale = max(0.4, min(1.5, bpmScale))
        let clampedStart = max(0.0, min(score.totalBeats, startBeat))
        let rawEnd = endBeat ?? score.totalBeats
        let clampedEnd = max(clampedStart + 0.25, min(score.totalBeats, rawEnd))
        let durMs = score.beatToMs(score.totalBeats, bpmScale: activeBpmScale)

        let cues = score.playableNotes
            .filter { $0.startBeat >= clampedStart - 1e-4 && $0.startBeat <= clampedEnd + 1e-4 }
            .map { n in
                MuzykSeqCue(
                    beat: n.startBeat,
                    priority: 2,
                    kind: .pianoNote,
                    midi: n.midi,
                    velocity: n.staff == 1 ? 88 : 74,
                    durationBeats: n.durationBeats
                )
            }

        state = AudioPlayerState(
            activeSongId: score.songId,
            isPlaying: true,
            isCountIn: false,
            countInBeat: 0,
            positionMs: score.beatToMs(clampedStart, bpmScale: activeBpmScale),
            durationMs: durMs,
            currentBeat: clampedStart
        )

        let program = MuzykSeqProgram(
            startBeat: clampedStart,
            loopStartBeat: clampedStart,
            endBeat: clampedEnd,
            loopSection: loopSection,
            initialBpm: Double(score.baseBpm) * Double(activeBpmScale),
            cues: cues,
            onFinished: { [weak self] in
                guard let self = self else { return }
                self.stopUiTicker()
                self.state.isPlaying = false
                self.state.isCountIn = false
                self.state.countInBeat = 0
                self.state.currentBeat = clampedEnd
                onFinished?()
            }
        )
        engine.startSequencer(program)
        startUiTicker(score: score, minBeatForTickCallback: .greatestFiniteMagnitude, onBeatTick: nil)
    }

    func startWithCountIn(
        score: ParsedScore,
        startBeat: Double,
        endBeat: Double,
        bpmScale: Float,
        playAccompanimentForOtherHand: HandSelection?,
        withMetronome: Bool,
        loopSection: Bool,
        runSteadyClockAfterCountIn: Bool,
        onEarlyInputReady: (() -> Void)? = nil,
        onCountInFinished: @escaping () -> Void = {},
        onBeatTick: ((Double) -> Void)? = nil,
        onFinished: (() -> Void)? = nil
    ) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        activeBpmScale = max(0.4, min(1.5, bpmScale))
        let clampedStart = max(0.0, min(score.totalBeats, startBeat))
        let clampedEnd = max(clampedStart + 0.25, min(score.totalBeats, endBeat))
        let durMs = score.beatToMs(score.totalBeats, bpmScale: activeBpmScale)

        if !runSteadyClockAfterCountIn {
            let cues = (1...4).map { beatNum in
                MuzykSeqCue(
                    beat: Double(beatNum - 1),
                    priority: 0,
                    kind: .countIn,
                    accent: beatNum == 1,
                    countInNumber: beatNum
                )
            }
            state = AudioPlayerState(
                activeSongId: score.songId,
                isPlaying: true,
                isCountIn: true,
                countInBeat: 0,
                positionMs: score.beatToMs(clampedStart, bpmScale: activeBpmScale),
                durationMs: durMs,
                currentBeat: clampedStart
            )
            let program = MuzykSeqProgram(
                startBeat: 0.0,
                loopStartBeat: 0.0,
                endBeat: 4.0,
                loopSection: false,
                initialBpm: Double(score.baseBpm) * Double(activeBpmScale),
                cues: cues,
                onCountInBeat: { [weak self] beatNum in
                    self?.state.isCountIn = true
                    self?.state.countInBeat = beatNum
                },
                onFinished: { [weak self] in
                    self?.state.isPlaying = false
                    self?.state.isCountIn = false
                    self?.state.countInBeat = 0
                    onCountInFinished()
                }
            )
            engine.startSequencer(program)
            return
        }

        let leadInStartBeat = clampedStart - 4.0
        var cues: [MuzykSeqCue] = []
        for beatNum in 1...4 {
            cues.append(MuzykSeqCue(
                beat: leadInStartBeat + Double(beatNum - 1),
                priority: 0,
                kind: .countIn,
                accent: beatNum == 1,
                countInNumber: beatNum
            ))
        }
        cues.append(MuzykSeqCue(beat: clampedStart - 1.0, priority: 1, kind: .earlyInputReady))
        cues.append(MuzykSeqCue(beat: clampedStart, priority: 0, kind: .countInFinished))

        if withMetronome {
            for mark in Self.buildMetronomeBeats(score: score, startBeat: clampedStart, endBeat: clampedEnd) {
                cues.append(MuzykSeqCue(
                    beat: mark.beat,
                    priority: 1,
                    kind: .metronome,
                    accent: mark.isDownbeat
                ))
            }
        }

        if let hand = playAccompanimentForOtherHand, score.hasTwoHands {
            let accompaniment: [ScoreNote]
            switch hand {
            case .right: accompaniment = score.playableNotes.filter { $0.staff == 2 }
            case .left: accompaniment = score.playableNotes.filter { $0.staff == 1 }
            case .both: accompaniment = []
            }
            for n in accompaniment where n.startBeat >= clampedStart - 1e-4 && n.startBeat <= clampedEnd + 1e-4 {
                cues.append(MuzykSeqCue(
                    beat: n.startBeat,
                    priority: 2,
                    kind: .pianoNote,
                    midi: n.midi,
                    velocity: 64,
                    durationBeats: n.durationBeats
                ))
            }
        }

        state = AudioPlayerState(
            activeSongId: score.songId,
            isPlaying: true,
            isCountIn: true,
            countInBeat: 0,
            positionMs: score.beatToMs(clampedStart, bpmScale: activeBpmScale),
            durationMs: durMs,
            currentBeat: leadInStartBeat
        )

        let program = MuzykSeqProgram(
            startBeat: leadInStartBeat,
            loopStartBeat: clampedStart,
            endBeat: clampedEnd,
            loopSection: loopSection,
            initialBpm: Double(score.baseBpm) * Double(activeBpmScale),
            cues: cues,
            onCountInBeat: { [weak self] beatNum in
                self?.state.isCountIn = true
                self?.state.countInBeat = beatNum
            },
            onEarlyInputReady: {
                onEarlyInputReady?()
            },
            onCountInFinished: { [weak self] in
                self?.state.isCountIn = false
                self?.state.countInBeat = 0
                onCountInFinished()
            },
            onFinished: { [weak self] in
                guard let self = self else { return }
                self.stopUiTicker()
                self.state.isPlaying = false
                self.state.isCountIn = false
                self.state.countInBeat = 0
                self.state.currentBeat = clampedEnd
                onFinished?()
            }
        )
        engine.startSequencer(program)
        startUiTicker(score: score, minBeatForTickCallback: clampedStart - 1.0, onBeatTick: onBeatTick)
    }

    func setPositionBeat(score: ParsedScore, beat: Double, bpmScale: Float = 1.0) {
        stop()
        loadedScore = score
        activeBaseBpm = score.baseBpm
        let clampedScale = max(0.4, min(1.5, bpmScale))
        activeBpmScale = clampedScale
        let clamped = max(0.0, min(score.totalBeats, beat))
        state = AudioPlayerState(
            activeSongId: score.songId,
            isPlaying: false,
            isCountIn: false,
            countInBeat: 0,
            positionMs: score.beatToMs(clamped, bpmScale: clampedScale),
            durationMs: score.beatToMs(score.totalBeats, bpmScale: clampedScale),
            currentBeat: clamped
        )
    }

    func seekListenToMs(score: ParsedScore, targetMs: Int64) {
        let wasPlaying = state.isPlaying && state.activeSongId == score.songId
        let beat = score.msToBeat(targetMs, bpmScale: activeBpmScale)
        if wasPlaying {
            playListen(score: score, startBeat: beat, bpmScale: activeBpmScale)
        } else {
            loadedScore = score
            let dur = score.beatToMs(score.totalBeats, bpmScale: activeBpmScale)
            state = AudioPlayerState(
                activeSongId: score.songId,
                isPlaying: false,
                isCountIn: false,
                countInBeat: 0,
                positionMs: max(0, min(dur, targetMs)),
                durationMs: dur,
                currentBeat: beat
            )
        }
    }

    func updateBpmScale(_ newScale: Float) {
        let clamped = max(0.4, min(1.5, newScale))
        activeBpmScale = clamped
        engine.updateSequencerBpm(Double(activeBaseBpm) * Double(clamped))
    }

    func stop() {
        stopUiTicker()
        engine.stopSequencer()
        state.isPlaying = false
        state.isCountIn = false
        state.countInBeat = 0
    }

    private func startUiTicker(
        score: ParsedScore,
        minBeatForTickCallback: Double,
        onBeatTick: ((Double) -> Void)?
    ) {
        stopUiTicker()
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            let timer = Timer(timeInterval: 1.0 / 60.0, repeats: true) { [weak self] t in
                guard let self = self else { t.invalidate(); return }
                if !self.engine.isSequencerRunning() {
                    t.invalidate()
                    return
                }
                let heardBeat = self.engine.getHeardBeatNow()
                let scaleNow = self.activeBpmScale
                let posMs = heardBeat >= 0.0 ? score.beatToMs(heardBeat, bpmScale: scaleNow) : 0
                let durMs = score.beatToMs(score.totalBeats, bpmScale: scaleNow)
                self.state.isPlaying = true
                self.state.positionMs = posMs
                self.state.durationMs = durMs
                self.state.currentBeat = heardBeat
                if heardBeat >= minBeatForTickCallback {
                    onBeatTick?(heardBeat)
                }
            }
            RunLoop.main.add(timer, forMode: .common)
            self.uiTimer = timer
        }
    }

    private func stopUiTicker() {
        let timer = uiTimer
        uiTimer = nil
        if Thread.isMainThread {
            timer?.invalidate()
        } else {
            DispatchQueue.main.async {
                timer?.invalidate()
            }
        }
    }

    /// Exact `(quarterBeat, isDownbeat)` metronome click positions inside `[startBeat, endBeat)`.
    /// Compound meters like `6/8` click on dotted-quarter beats (step = 1.5); simple meters click every 1.0 beat.
    static func buildMetronomeBeats(
        score: ParsedScore,
        startBeat: Double,
        endBeat: Double
    ) -> [MetronomeBeatMark] {
        var result: [MetronomeBeatMark] = []
        for m in score.measures {
            let mEnd = m.startBeat + m.durationBeats
            if mEnd <= startBeat + 1e-6 || m.startBeat >= endBeat - 1e-6 { continue }
            let step = (m.timeSignature.beatType == 8 && m.timeSignature.beats % 3 == 0) ? 1.5 : 1.0
            var offset = 0.0
            while offset < m.durationBeats - 1e-6 {
                let absBeat = m.startBeat + offset
                if absBeat >= startBeat - 1e-6 && absBeat < endBeat - 1e-6 {
                    result.append(MetronomeBeatMark(beat: absBeat, isDownbeat: offset < 1e-4))
                }
                offset += step
            }
        }
        return result
    }
}
