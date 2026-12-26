import Combine
import Foundation
import SwiftUI

enum MuzykScreen: Equatable {
    case profilePicker
    case levelsMap
    case extrasVault
    case customSongs
    case songPlay
    case settings
    case stats
}

@MainActor
final class MuzykViewModel: ObservableObject {
    @Published var screen: MuzykScreen = .levelsMap
    @Published var catalog: CatalogData = CatalogData()
    @Published var customSongs: [SongEntry] = []
    @Published var isImportingCustom: Bool = false
    @Published var customImportMessage: String? = nil
    @Published var levels: [LevelComputedState] = []
    @Published var extrasVaultUnlocked: Bool = false
    @Published var progressBySongId: [String: SongProgress] = [:]

    // Profiles & Settings
    @Published var profiles: [UserProfile] = []
    @Published var activeProfileId: Int64 = 1
    @Published var profilesDisabled: Bool = false
    @Published var metronomeSettings: MetronomeSettings = MetronomeSettings()
    @Published var timingCalibration: TimingCalibrationSettings = TimingCalibrationSettings()
    @Published var calibrationUi: CalibrationUiState = CalibrationUiState()
    @Published var selectedThemeId: String = "classic_light"
    @Published var themeCatalogView: ThemeCatalogView = MuzykThemeCatalog.visibleThemesForStars(0)
    @Published var remoteCatalogUrl: String = ""
    @Published var isSyncingCatalog: Bool = false
    @Published var syncStatusMessage: String? = nil
    @Published var githubUpdateRepo: String = ""
    @Published var appUpdateUi: AppUpdateUiState = AppUpdateUiState()
    @Published var hiddenStats: HiddenStats = HiddenStats()

    @Published var bannerMessage: String? = nil

    // MIDI & Audio
    @Published var midiStatus: MidiStatus = MidiStatus()
    @Published var audioState: AudioPlayerState = AudioPlayerState()

    // Active SongPlay state
    @Published var activeScore: ParsedScore? = nil
    @Published var playMode: PlayMode = .practice
    @Published var selectedHand: HandSelection = .both
    @Published var bpmScale: Float = 1.0
    @Published var songMetronomeVolume: Float = 0.70
    @Published var isSessionPlaying: Bool = false
    @Published var practiceMeasureIndex: Int = 0
    @Published var previewMeasureIndex: Int = 0
    @Published var previewBeat: Double = 0.0
    @Published var startMeasureIndex: Int = 0
    @Published var endMeasureIndex: Int = 0
    @Published var loopEnabled: Bool = false
    @Published var noteStates: [Int: NoteEvalState] = [:]
    @Published var performanceResult: PerformanceResult? = nil

    var activeProfile: UserProfile? {
        profiles.first(where: { $0.id == activeProfileId }) ?? profiles.first
    }

    var currentPalette: MuzykPalette {
        MuzykPalette(def: MuzykThemeCatalog.findById(selectedThemeId))
    }

    private let db = MuzykDatabase()
    private let catalogRepo = CatalogRepository()
    private let audioEngine = PianoAudioEngine()
    private lazy var audioPlayer = SongAudioPlayer(engine: audioEngine)
    private let playTimeTracker = PlayTimeTracker()
    private var midiManager: MidiInputManager?

    private var activeEvaluator: PerformanceEvaluator?
    private var practiceAcceptingInput: Bool = false
    private var normalAcceptingInput: Bool = false
    private var screenBeforePlay: MuzykScreen = .levelsMap
    private var screenBeforeSettings: MuzykScreen = .levelsMap
    private var cancellables = Set<AnyCancellable>()
    private var playTimeFlushTimer: Timer?
    private var calibrationTask: Task<Void, Never>?
    private var calibrationGreenNanos: UInt64 = 0

    init() {
        loadInitialState()
        applyMetronomeSettingsToEngine(db.metronomeSettings)

        audioPlayer.$state
            .receive(on: DispatchQueue.main)
            .sink { [weak self] aState in
                guard let self = self else { return }
                self.audioState = aState
                if self.screen == .songPlay {
                    self.isSessionPlaying = aState.isPlaying || (self.playMode == .practice && self.practiceAcceptingInput)
                }
            }
            .store(in: &cancellables)

        let manager = MidiInputManager(
            onNoteOn: { [weak self] midi, vel in
                Task { @MainActor in
                    self?.handleMidiNoteOn(midi: midi, velocity: vel)
                }
            },
            onNoteOff: { _ in },
            onSustainChanged: { _ in }
        )
        manager.$status
            .receive(on: DispatchQueue.main)
            .sink { [weak self] st in
                self?.midiStatus = st
            }
            .store(in: &cancellables)
        self.midiManager = manager
        let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
            || ProcessInfo.processInfo.arguments.contains("-UITesting")
        manager.start(enableNetworkBridge: !isRunningTests)

        startPlayTimeFlushLoop()

        // Silent background catalog sync if configured (does NOT send notifications or check app updates).
        let savedUrl = db.remoteCatalogBaseUrl
        if !isRunningTests && savedUrl.hasPrefix("http") {
            Task {
                await self.syncRemoteCatalogAsync()
            }
        }
    }

    deinit {
        playTimeFlushTimer?.invalidate()
        calibrationTask?.cancel()
        midiManager?.stop()
        audioEngine.release()
    }

    private func loadInitialState() {
        let cat = catalogRepo.loadCatalog()
        let custom = catalogRepo.loadCustomSongs()
        let profs = db.getProfiles()
        let activeId = db.activeProfileId
        let disabled = db.profilesDisabled
        let prog = db.getProgressForProfile(activeId)
        let lvls = ProgressionRules.computeLevelsState(catalog: cat, progressBySongId: prog)
        let totalStars = ProgressionRules.totalStarsEarned(prog)
        let metro = db.metronomeSettings
        let rawTheme = db.selectedThemeId
        let validTheme = MuzykThemeCatalog.isUnlocked(themeId: rawTheme, totalStars: totalStars) ? rawTheme : "classic_light"

        self.catalog = cat
        self.customSongs = custom
        self.levels = lvls
        self.extrasVaultUnlocked = ProgressionRules.isExtrasVaultUnlocked(lvls)
        self.progressBySongId = prog
        self.profiles = profs
        self.activeProfileId = activeId
        self.profilesDisabled = disabled
        self.metronomeSettings = metro
        self.timingCalibration = db.timingCalibration
        self.songMetronomeVolume = metro.defaultVolume
        self.selectedThemeId = validTheme
        self.themeCatalogView = MuzykThemeCatalog.visibleThemesForStars(totalStars)
        self.remoteCatalogUrl = db.remoteCatalogBaseUrl
        self.githubUpdateRepo = db.githubUpdateRepo
        self.hiddenStats = db.computeHiddenStats(profileId: activeId, catalog: cat, customSongs: custom)
        self.screen = db.shouldShowProfilePickerOnStartup() ? .profilePicker : .levelsMap
    }

    private func applyMetronomeSettingsToEngine(_ ms: MetronomeSettings) {
        audioEngine.metronomeVolume = ms.defaultVolume
        audioEngine.countInVolume = ms.countInVolume
        audioEngine.clickStyle = ms.clickStyle
    }

    private func startPlayTimeFlushLoop() {
        playTimeFlushTimer?.invalidate()
        playTimeFlushTimer = Timer.scheduledTimer(withTimeInterval: 15.0, repeats: true) { [weak self] _ in
            Task { @MainActor in
                self?.flushTrackedPlayTime()
            }
        }
    }

    private func flushTrackedPlayTime() {
        guard let songId = playTimeTracker.currentSongId else { return }
        let secs = playTimeTracker.consumeUnflushedSeconds()
        if secs > 0 {
            db.recordActivePlaySeconds(profileId: activeProfileId, songId: songId, activeSeconds: secs)
        }
    }

    private func refreshProfileDerivedState(profileId: Int64? = nil) {
        let targetId = profileId ?? activeProfileId
        let profs = db.getProfiles()
        let prog = db.getProgressForProfile(targetId)
        let lvls = ProgressionRules.computeLevelsState(catalog: catalog, progressBySongId: prog)
        let totalStars = ProgressionRules.totalStarsEarned(prog)
        let savedTheme = db.selectedThemeId
        let validTheme = MuzykThemeCatalog.isUnlocked(themeId: savedTheme, totalStars: totalStars) ? savedTheme : "classic_light"

        self.profiles = profs
        self.activeProfileId = targetId
        self.profilesDisabled = db.profilesDisabled
        self.progressBySongId = prog
        self.levels = lvls
        self.extrasVaultUnlocked = ProgressionRules.isExtrasVaultUnlocked(lvls)
        self.selectedThemeId = validTheme
        self.themeCatalogView = MuzykThemeCatalog.visibleThemesForStars(totalStars)
        self.hiddenStats = db.computeHiddenStats(profileId: targetId, catalog: catalog, customSongs: customSongs)
    }

    // MARK: - Navigation

    func navigateBack() {
        if calibrationUi.active {
            closeCalibrationSession()
            return
        }
        switch screen {
        case .songPlay: exitSongPlay()
        case .stats: screen = .settings
        case .settings: screen = screenBeforeSettings
        case .extrasVault:
            audioPlayer.stop()
            screen = .levelsMap
        case .customSongs:
            audioPlayer.stop()
            screen = .levelsMap
        case .profilePicker:
            screen = .levelsMap
        case .levelsMap:
            break
        }
    }

    func openExtrasVault() {
        audioPlayer.stop()
        screen = .extrasVault
    }

    func openCustomSongs() {
        audioPlayer.stop()
        customImportMessage = nil
        screen = .customSongs
    }

    func dismissCustomImportMessage() {
        customImportMessage = nil
    }

    func openSettings() {
        audioPlayer.stop()
        if screen == .levelsMap || screen == .profilePicker {
            screenBeforeSettings = screen
        } else {
            screenBeforeSettings = .levelsMap
        }
        refreshProfileDerivedState()
        screen = .settings
    }

    func openProfilePicker() {
        audioPlayer.stop()
        screen = .profilePicker
    }

    func openStats() {
        flushTrackedPlayTime()
        hiddenStats = db.computeHiddenStats(profileId: activeProfileId, catalog: catalog, customSongs: customSongs)
        screen = .stats
    }

    func dismissBanner() {
        bannerMessage = nil
    }

    // MARK: - Odtwarzacz (Preview Audio on All Songs)

    func togglePreviewSong(_ song: SongEntry) {
        if audioState.activeSongId == song.id && audioState.isPlaying {
            audioPlayer.stop()
            return
        }
        Task {
            guard let score = try? catalogRepo.loadSongScore(song) else { return }
            let resumeBeat: Double
            if audioState.activeSongId == song.id && audioState.currentBeat < score.totalBeats - 0.25 {
                resumeBeat = audioState.currentBeat
            } else {
                resumeBeat = 0.0
            }
            audioPlayer.playListen(score: score, startBeat: resumeBeat, bpmScale: 1.0)
        }
    }

    func seekPreviewSongMs(_ song: SongEntry, targetMs: Int64) {
        Task {
            guard let score = try? catalogRepo.loadSongScore(song) else { return }
            audioPlayer.seekListenToMs(score: score, targetMs: targetMs)
        }
    }

    // MARK: - Song Play

    func openSong(_ song: SongEntry, initialMode: PlayMode = .practice) {
        audioPlayer.stop()
        switch screen {
        case .extrasVault: screenBeforePlay = .extrasVault
        case .customSongs: screenBeforePlay = .customSongs
        default: screenBeforePlay = .levelsMap
        }

        Task {
            guard let score = try? catalogRepo.loadSongScore(song) else { return }
            let evaluator = PerformanceEvaluator(score: score)
            evaluator.configureTiming(
                earlyWindowMs: timingCalibration.effectiveEarlyWindowMs,
                lateWindowMs: timingCalibration.effectiveLateWindowMs,
                timingOffsetMs: Int64(timingCalibration.timingOffsetMs)
            )
            self.activeEvaluator = evaluator
            let defaultHand: HandSelection = score.hasTwoHands ? .both : .right
            let lastMeasure = max(0, score.measures.count - 1)
            let trainingSnap = initialMode == .practice ? evaluator.startTraining(hand: defaultHand, startMeasureIndex: 0, endMeasureIndex: lastMeasure) : nil
            self.practiceAcceptingInput = (initialMode == .practice)
            self.normalAcceptingInput = false

            let initialNotes: [Int: NoteEvalState]
            switch initialMode {
            case .practice: initialNotes = trainingSnap?.noteStates ?? [:]
            case .normal: initialNotes = evaluator.startNormal(hand: defaultHand, bpmScale: 1.0, startMeasureIndex: 0, endMeasureIndex: lastMeasure).noteStates
            case .listen: initialNotes = [:]
            }

            let metroVol = metronomeSettings.defaultVolume
            audioEngine.metronomeVolume = metroVol
            audioPlayer.setPositionBeat(score: score, beat: 0.0, bpmScale: 1.0)
            playTimeTracker.start(songId: song.id)

            self.activeScore = score
            self.playMode = initialMode
            self.selectedHand = defaultHand
            self.bpmScale = 1.0
            self.songMetronomeVolume = metroVol
            self.practiceMeasureIndex = trainingSnap?.currentMeasureIndex ?? 0
            self.previewMeasureIndex = trainingSnap?.currentMeasureIndex ?? 0
            self.previewBeat = 0.0
            self.startMeasureIndex = 0
            self.endMeasureIndex = lastMeasure
            self.loopEnabled = false
            self.noteStates = initialNotes
            self.performanceResult = nil
            self.isSessionPlaying = (initialMode == .practice)
            self.screen = .songPlay
        }
    }

    func exitSongPlay() {
        stopPlaybackInternal()
        flushTrackedPlayTime()
        playTimeTracker.reset()
        activeEvaluator = nil
        refreshProfileDerivedState()
        activeScore = nil
        isSessionPlaying = false
        performanceResult = nil
        screen = screenBeforePlay
    }

    func liveBeatNow() -> Double {
        audioPlayer.liveBeatNow()
    }

    func setPlayMode(_ mode: PlayMode) {
        stopPlaybackInternal()
        guard let score = activeScore, let eval = activeEvaluator else { return }
        let startBeat = score.measures.indices.contains(startMeasureIndex) ? score.measures[startMeasureIndex].startBeat : 0.0
        audioPlayer.setPositionBeat(score: score, beat: startBeat, bpmScale: bpmScale)
        playMode = mode
        performanceResult = nil

        switch mode {
        case .practice:
            let snap = eval.startTraining(hand: selectedHand, startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex)
            let snapBeat = score.measures.indices.contains(snap.currentMeasureIndex) ? score.measures[snap.currentMeasureIndex].startBeat : startBeat
            practiceAcceptingInput = !snap.isFinished
            normalAcceptingInput = false
            practiceMeasureIndex = snap.currentMeasureIndex
            previewMeasureIndex = snap.currentMeasureIndex
            previewBeat = snapBeat
            noteStates = snap.noteStates
            isSessionPlaying = !snap.isFinished

        case .normal:
            practiceAcceptingInput = false
            let snap = eval.startNormal(hand: selectedHand, bpmScale: bpmScale, startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex)
            previewMeasureIndex = startMeasureIndex
            previewBeat = startBeat
            noteStates = snap.noteStates
            isSessionPlaying = false

        case .listen:
            practiceAcceptingInput = false
            previewMeasureIndex = startMeasureIndex
            previewBeat = startBeat
            noteStates = [:]
            isSessionPlaying = false
        }
    }

    func setHandSelection(_ hand: HandSelection) {
        guard let score = activeScore else { return }
        let effectiveHand: HandSelection = score.hasTwoHands ? hand : .right
        stopPlaybackInternal()
        selectedHand = effectiveHand
        performanceResult = nil

        if let eval = activeEvaluator, playMode == .practice {
            let snap = eval.startTraining(hand: effectiveHand, startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex)
            let snapBeat = score.measures.indices.contains(snap.currentMeasureIndex) ? score.measures[snap.currentMeasureIndex].startBeat : 0.0
            practiceAcceptingInput = !snap.isFinished
            practiceMeasureIndex = snap.currentMeasureIndex
            previewMeasureIndex = snap.currentMeasureIndex
            previewBeat = snapBeat
            noteStates = snap.noteStates
            isSessionPlaying = !snap.isFinished
        } else {
            if let eval = activeEvaluator, playMode == .normal {
                noteStates = eval.startNormal(hand: effectiveHand, bpmScale: bpmScale, startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex).noteStates
            } else {
                noteStates = [:]
            }
            isSessionPlaying = false
        }
    }

    private func measureIndex(forBeat beat: Double, in score: ParsedScore) -> Int {
        guard !score.measures.isEmpty else { return 0 }
        let idx = score.measures.lastIndex(where: { $0.startBeat <= beat + 0.001 }) ?? 0
        return max(0, min(score.measures.count - 1, idx))
    }

    func scrubPreviewBeat(_ beat: Double) {
        guard !isSessionPlaying && !audioState.isPlaying && !audioState.isCountIn else { return }
        guard let score = activeScore, !score.measures.isEmpty else { return }
        let clampedBeat = max(0.0, min(score.totalBeats, beat))
        let mIdx = measureIndex(forBeat: clampedBeat, in: score)
        audioPlayer.setPositionBeat(score: score, beat: clampedBeat, bpmScale: bpmScale)
        previewBeat = clampedBeat
        previewMeasureIndex = mIdx
    }

    func scrubPreviewMeasure(_ idx: Int) {
        guard !isSessionPlaying && !audioState.isPlaying && !audioState.isCountIn else { return }
        guard let score = activeScore, !score.measures.isEmpty else { return }
        let mIdx = max(0, min(score.measures.count - 1, idx))
        let beat = score.measures[mIdx].startBeat
        audioPlayer.setPositionBeat(score: score, beat: beat, bpmScale: bpmScale)
        previewBeat = beat
        previewMeasureIndex = mIdx
    }

    func setLoopStartMeasure(_ idx: Int) {
        guard let score = activeScore, !score.measures.isEmpty else { return }
        stopPlaybackInternal()
        let maxIdx = score.measures.count - 1
        let newStart = max(0, min(maxIdx, idx))
        let newEnd = max(newStart, min(maxIdx, endMeasureIndex))
        let startBeat = score.measures[newStart].startBeat
        audioPlayer.setPositionBeat(score: score, beat: startBeat, bpmScale: bpmScale)
        startMeasureIndex = newStart
        endMeasureIndex = newEnd
        previewMeasureIndex = newStart
        previewBeat = startBeat
        practiceMeasureIndex = newStart
        noteStates = [:]
        performanceResult = nil
        isSessionPlaying = false
    }

    func setLoopEndMeasure(_ idx: Int) {
        guard let score = activeScore, !score.measures.isEmpty else { return }
        stopPlaybackInternal()
        let maxIdx = score.measures.count - 1
        let newEnd = max(0, min(maxIdx, idx))
        let newStart = max(0, min(newEnd, startMeasureIndex))
        let endM = score.measures[newEnd]
        let endFocusBeat = max(endM.startBeat, min(score.totalBeats, endM.startBeat + endM.durationBeats - 2.0))
        audioPlayer.setPositionBeat(score: score, beat: endFocusBeat, bpmScale: bpmScale)
        startMeasureIndex = newStart
        endMeasureIndex = newEnd
        previewMeasureIndex = newEnd
        previewBeat = endFocusBeat
        noteStates = [:]
        performanceResult = nil
        isSessionPlaying = false
    }

    func setLoopEnabled(_ enabled: Bool) {
        if playMode != .practice && (isSessionPlaying || audioState.isPlaying || audioState.isCountIn) {
            stopPlaybackInternal()
        }
        loopEnabled = enabled
    }

    func resetFullRange() {
        guard let score = activeScore, !score.measures.isEmpty else { return }
        stopPlaybackInternal()
        audioPlayer.setPositionBeat(score: score, beat: 0.0, bpmScale: bpmScale)
        startMeasureIndex = 0
        endMeasureIndex = score.measures.count - 1
        loopEnabled = false
        previewMeasureIndex = 0
        previewBeat = 0.0
        practiceMeasureIndex = 0
        noteStates = [:]
        performanceResult = nil
        isSessionPlaying = false
    }

    func setBpmScale(_ scale: Float) {
        let clamped = max(0.4, min(1.5, scale))
        audioPlayer.updateBpmScale(clamped)
        bpmScale = clamped
    }

    func resetBaseTempo() {
        setBpmScale(1.0)
    }

    func setSongMetronomeVolume(_ vol: Float) {
        let clamped = max(0.0, min(1.0, vol))
        audioEngine.metronomeVolume = clamped
        songMetronomeVolume = clamped
    }

    func toggleStartStopSong() {
        if isSessionPlaying || audioState.isPlaying || audioState.isCountIn {
            stopPlaybackInternal()
        } else {
            startCurrentModePlayback()
        }
    }

    func restartSong() {
        stopPlaybackInternal()
        startCurrentModePlayback()
    }

    func dismissPerformanceResult() {
        performanceResult = nil
    }

    private func startCurrentModePlayback() {
        guard let score = activeScore, let eval = activeEvaluator, !score.measures.isEmpty else { return }
        let startM = max(0, min(score.measures.count - 1, startMeasureIndex))
        let endM = max(startM, min(score.measures.count - 1, endMeasureIndex))
        let startBeat = score.measures[startM].startBeat
        let endBeat = score.measures[endM].startBeat + score.measures[endM].durationBeats

        playTimeTracker.recordActivity()
        performanceResult = nil
        previewMeasureIndex = startM
        previewBeat = startBeat

        switch playMode {
        case .listen:
            practiceAcceptingInput = false
            normalAcceptingInput = false
            audioPlayer.playListen(
                score: score, startBeat: startBeat, endBeat: endBeat,
                bpmScale: bpmScale, loopSection: loopEnabled
            )

        case .practice:
            // Practice mode starts IMMEDIATELY with zero count-in!
            audioPlayer.stop()
            normalAcceptingInput = false
            let snap = eval.startTraining(hand: selectedHand, startMeasureIndex: startM, endMeasureIndex: endM)
            let snapBeat = score.measures.indices.contains(snap.currentMeasureIndex) ? score.measures[snap.currentMeasureIndex].startBeat : startBeat
            practiceAcceptingInput = !snap.isFinished
            playTimeTracker.recordActivity()
            practiceMeasureIndex = snap.currentMeasureIndex
            previewMeasureIndex = snap.currentMeasureIndex
            previewBeat = snapBeat
            noteStates = snap.noteStates
            isSessionPlaying = !snap.isFinished

        case .normal:
            // Normal mode keeps MANDATORY 4-beat count-in!
            practiceAcceptingInput = false
            normalAcceptingInput = false
            eval.configureTiming(
                earlyWindowMs: timingCalibration.effectiveEarlyWindowMs,
                lateWindowMs: timingCalibration.effectiveLateWindowMs,
                timingOffsetMs: Int64(timingCalibration.timingOffsetMs)
            )
            let snap = eval.startNormal(hand: selectedHand, bpmScale: bpmScale, startMeasureIndex: startM, endMeasureIndex: endM)
            noteStates = snap.noteStates
            audioPlayer.startWithCountIn(
                score: score,
                startBeat: startBeat,
                endBeat: endBeat,
                bpmScale: bpmScale,
                playAccompanimentForOtherHand: selectedHand,
                withMetronome: true,
                loopSection: loopEnabled,
                runSteadyClockAfterCountIn: true,
                onEarlyInputReady: { [weak self] in
                    self?.normalAcceptingInput = true
                    self?.playTimeTracker.recordActivity()
                },
                onCountInFinished: { [weak self] in
                    self?.normalAcceptingInput = true
                    self?.playTimeTracker.recordActivity()
                },
                onBeatTick: { [weak self] curBeat in
                    guard let self = self else { return }
                    let updated = eval.updateNormalPlayhead(curBeat)
                    self.noteStates = updated.noteStates
                },
                onFinished: { [weak self] in
                    self?.normalAcceptingInput = false
                    self?.finalizeNormalSession()
                }
            )
        }
    }

    private func finalizeNormalSession() {
        guard let score = activeScore, let eval = activeEvaluator else { return }
        let beforeProg = db.getProgressForProfile(activeProfileId)
        let result = eval.finishNormal(catalog: catalog, beforeProgress: beforeProg)

        if result.isOfficialRecord {
            db.recordOfficialAttempt(profileId: activeProfileId, songId: score.songId, percent: result.percent)
            if let newLvl = result.unlockedNewLevelNumber {
                if result.unlockedExtrasVault {
                    bannerMessage = "Odblokowano nowy poziom (Poziom \(newLvl)) oraz schowek Inne!"
                } else {
                    bannerMessage = "Odblokowano nowy poziom! (Poziom \(newLvl))"
                }
            } else if result.unlockedExtrasVault {
                bannerMessage = "Odblokowano schowek Inne!"
            }
        }

        flushTrackedPlayTime()
        refreshProfileDerivedState()
        noteStates = eval.normalSnapshot().noteStates
        performanceResult = result
        isSessionPlaying = false
    }

    private func stopPlaybackInternal() {
        let capturedBeat: Double
        let capturedMeasure: Int
        if let score = activeScore, !score.measures.isEmpty {
            if playMode == .practice {
                capturedMeasure = max(0, min(score.measures.count - 1, practiceMeasureIndex))
                capturedBeat = score.measures[capturedMeasure].startBeat
            } else if audioState.isPlaying {
                capturedBeat = max(0.0, min(score.totalBeats, audioPlayer.liveBeatNow()))
                capturedMeasure = measureIndex(forBeat: capturedBeat, in: score)
            } else {
                capturedBeat = previewBeat
                capturedMeasure = previewMeasureIndex
            }
        } else {
            capturedBeat = previewBeat
            capturedMeasure = previewMeasureIndex
        }

        practiceAcceptingInput = false
        normalAcceptingInput = false
        audioPlayer.stop()
        if let score = activeScore, !score.measures.isEmpty {
            audioPlayer.setPositionBeat(score: score, beat: capturedBeat, bpmScale: bpmScale)
        }
        isSessionPlaying = false
        previewBeat = capturedBeat
        previewMeasureIndex = capturedMeasure
    }

    private func handleMidiNoteOn(midi: Int, velocity: Int) {
        guard velocity > 0 else { return }
        if calibrationUi.active {
            handleCalibrationInput()
            return
        }
        guard screen == .songPlay, let eval = activeEvaluator else { return }
        playTimeTracker.recordActivity()

        switch playMode {
        case .practice:
            guard practiceAcceptingInput else { return }
            let snap = eval.onTrainingNoteOn(midi: midi)
            if snap.isFinished {
                // Auto-loop back to A in Practice mode!
                let restarted = eval.startTraining(hand: selectedHand, startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex)
                let resetBeat = activeScore?.measures.indices.contains(restarted.currentMeasureIndex) == true
                    ? (activeScore?.measures[restarted.currentMeasureIndex].startBeat ?? 0.0)
                    : 0.0
                practiceAcceptingInput = !restarted.isFinished
                practiceMeasureIndex = restarted.currentMeasureIndex
                previewMeasureIndex = restarted.currentMeasureIndex
                previewBeat = resetBeat
                noteStates = restarted.noteStates
                isSessionPlaying = !restarted.isFinished
            } else {
                let snapBeat = activeScore?.measures.indices.contains(snap.currentMeasureIndex) == true
                    ? (activeScore?.measures[snap.currentMeasureIndex].startBeat ?? previewBeat)
                    : previewBeat
                practiceMeasureIndex = snap.currentMeasureIndex
                previewMeasureIndex = snap.currentMeasureIndex
                previewBeat = snapBeat
                noteStates = snap.noteStates
            }

        case .normal:
            guard normalAcceptingInput else { return }
            let snap = eval.onNormalNoteOn(midi: midi, playheadBeat: audioPlayer.liveBeatNow())
            noteStates = snap.noteStates

        case .listen:
            break
        }
    }

    // MARK: - Profiles, Settings, Themes & Sync

    func selectProfile(_ profileId: Int64, goToLevelsMap: Bool = false) {
        flushTrackedPlayTime()
        db.activeProfileId = profileId
        refreshProfileDerivedState(profileId: profileId)
        if goToLevelsMap {
            screen = .levelsMap
        }
    }

    func addProfile(name: String, avatarIndex: Int) {
        let created = db.addProfile(name: name, avatarIndex: avatarIndex)
        db.activeProfileId = created.id
        refreshProfileDerivedState(profileId: created.id)
    }

    func renameProfile(profileId: Int64, newName: String) {
        db.renameProfile(profileId: profileId, newName: newName)
        refreshProfileDerivedState()
    }

    func toggleProfilesDisabled(_ disabled: Bool) {
        // NEVER deletes profile rows!
        db.profilesDisabled = disabled
        refreshProfileDerivedState()
    }

    func updateMetronomeSettings(_ settings: MetronomeSettings) {
        db.metronomeSettings = settings
        applyMetronomeSettingsToEngine(settings)
        metronomeSettings = settings
        songMetronomeVolume = settings.defaultVolume
    }

    // MARK: - Calibration (5 Green Flashes)

    func updateTimingCalibration(_ settings: TimingCalibrationSettings) {
        let cleaned = TimingCalibrationSettings(
            hitToleranceMs: max(180, min(400, settings.hitToleranceMs)),
            earlyBonusMs: max(0, min(120, settings.earlyBonusMs)),
            timingOffsetMs: max(-200, min(200, settings.timingOffsetMs)),
            lastMeasuredMedianMs: max(0, settings.lastMeasuredMedianMs)
        )
        db.timingCalibration = cleaned
        activeEvaluator?.configureTiming(
            earlyWindowMs: cleaned.effectiveEarlyWindowMs,
            lateWindowMs: cleaned.effectiveLateWindowMs,
            timingOffsetMs: Int64(cleaned.timingOffsetMs)
        )
        timingCalibration = cleaned
    }

    func resetTimingCalibration() {
        updateTimingCalibration(TimingCalibrationSettings())
    }

    func startCalibrationSession() {
        calibrationTask?.cancel()
        audioPlayer.stop()
        calibrationUi = CalibrationUiState(
            active: true,
            phase: .waitingForGreen,
            currentTrialIndex: 0,
            totalTrials: 5,
            recordedTrialsMs: [],
            lastTrialMs: nil
        )
        scheduleNextCalibrationFlash(trialIndex: 0)
    }

    private func scheduleNextCalibrationFlash(trialIndex: Int) {
        calibrationTask?.cancel()
        calibrationTask = Task { [weak self] in
            let waitNs = UInt64.random(in: 1_100_000_000...2_300_000_000)
            try? await Task.sleep(nanoseconds: waitNs)
            guard !Task.isCancelled, let self = self, self.calibrationUi.active else { return }
            self.calibrationGreenNanos = DispatchTime.now().uptimeNanoseconds
            self.audioEngine.playMetronomeClick(accent: true, isCountIn: true)
            self.calibrationUi.phase = .greenNow
            self.calibrationUi.currentTrialIndex = trialIndex
        }
    }

    func handleCalibrationInput() {
        guard calibrationUi.active else { return }
        switch calibrationUi.phase {
        case .waitingForGreen:
            calibrationTask?.cancel()
            let curIdx = calibrationUi.currentTrialIndex
            calibrationUi.phase = .tooEarly
            calibrationTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 900_000_000)
                guard !Task.isCancelled, let self = self, self.calibrationUi.active else { return }
                self.calibrationUi.phase = .waitingForGreen
                self.scheduleNextCalibrationFlash(trialIndex: curIdx)
            }

        case .greenNow:
            let nowNs = DispatchTime.now().uptimeNanoseconds
            let deltaMs = max(40, min(1200, Int64((nowNs - calibrationGreenNanos) / 1_000_000)))
            var updated = calibrationUi.recordedTrialsMs
            updated.append(deltaMs)
            if updated.count >= calibrationUi.totalTrials {
                let res = CalibrationCalculator.computeFromTrialsMs(updated)
                calibrationUi.phase = .finished
                calibrationUi.recordedTrialsMs = updated
                calibrationUi.lastTrialMs = deltaMs
                calibrationUi.computedMedianMs = res.medianMs
                calibrationUi.computedAvgMs = res.avgMs
                calibrationUi.recommendedToleranceMs = res.recommendedToleranceMs
            } else {
                calibrationUi.phase = .trialRecorded
                calibrationUi.recordedTrialsMs = updated
                calibrationUi.lastTrialMs = deltaMs
                let nextIdx = updated.count
                calibrationTask?.cancel()
                calibrationTask = Task { [weak self] in
                    try? await Task.sleep(nanoseconds: 700_000_000)
                    guard !Task.isCancelled, let self = self, self.calibrationUi.active else { return }
                    self.calibrationUi.phase = .waitingForGreen
                    self.calibrationUi.currentTrialIndex = nextIdx
                    self.scheduleNextCalibrationFlash(trialIndex: nextIdx)
                }
            }

        default:
            break
        }
    }

    func applyCalibrationResult() {
        var cur = timingCalibration
        cur.hitToleranceMs = calibrationUi.recommendedToleranceMs
        cur.lastMeasuredMedianMs = Int(calibrationUi.computedMedianMs)
        updateTimingCalibration(cur)
        closeCalibrationSession()
    }

    func closeCalibrationSession() {
        calibrationTask?.cancel()
        calibrationTask = nil
        calibrationUi = CalibrationUiState(active: false)
    }

    func selectTheme(_ themeId: String) {
        let totalStars = ProgressionRules.totalStarsEarned(progressBySongId)
        guard MuzykThemeCatalog.isUnlocked(themeId: themeId, totalStars: totalStars) else { return }
        db.selectedThemeId = themeId
        selectedThemeId = themeId
    }

    func updateRemoteCatalogUrl(_ url: String) {
        db.remoteCatalogBaseUrl = url
        remoteCatalogUrl = url
    }

    func syncRemoteCatalog() {
        Task { await syncRemoteCatalogAsync() }
    }

    private func syncRemoteCatalogAsync() async {
        guard !isSyncingCatalog else { return }
        isSyncingCatalog = true
        syncStatusMessage = nil
        let result = await catalogRepo.syncFromRemote(baseUrl: remoteCatalogUrl)
        if let newCat = result.catalog {
            catalog = newCat
        } else {
            catalog = catalogRepo.loadCatalog()
        }
        isSyncingCatalog = false
        syncStatusMessage = result.messagePl
        refreshProfileDerivedState()
    }

    // MARK: - Manual GitHub Releases Check (NO background checks, NO notifications)

    func updateGithubUpdateRepo(_ repo: String) {
        db.githubUpdateRepo = repo
        githubUpdateRepo = repo
        if appUpdateUi.phase == .error {
            appUpdateUi = AppUpdateUiState()
        }
    }

    func checkForAppUpdate() {
        guard appUpdateUi.phase != .checking else { return }
        let repo = githubUpdateRepo.isEmpty ? remoteCatalogUrl : githubUpdateRepo
        appUpdateUi = AppUpdateUiState(phase: .checking, statusMessage: "Sprawdzanie najnowszej wersji iOS na GitHub...")
        Task {
            let res = await AppUpdateChecker.checkLatestRelease(repoInput: repo)
            switch res {
            case .failure(let err):
                appUpdateUi = AppUpdateUiState(phase: .error, statusMessage: err.localizedDescription)
            case .success(let info):
                let current = AppUpdateChecker.currentVersionName
                if !AppUpdateChecker.isRemoteNewer(remoteTag: info.tagName, currentVersion: current) {
                    appUpdateUi = AppUpdateUiState(
                        phase: .upToDate,
                        statusMessage: "Masz najnowszą wersję (v\(current)).",
                        latestTag: info.tagName
                    )
                } else {
                    let sizeLabel = AppUpdateChecker.formatSizeMb(info.ipaSizeBytes)
                    let sizeSuffix = sizeLabel.isEmpty ? "" : " (\(sizeLabel))"
                    appUpdateUi = AppUpdateUiState(
                        phase: .updateAvailable,
                        statusMessage: "Dostępna nowa wersja \(info.tagName)\(sizeSuffix). Pobierz .ipa z GitHub Releases i zainstaluj przez SideStore / AltStore / Sideloadly.",
                        latestTag: info.tagName,
                        releasePageUrl: info.htmlUrl,
                        ipaDownloadUrl: info.ipaDownloadUrl
                    )
                }
            }
        }
    }

    // MARK: - Custom MusicXML Import

    func importCustomSongURLs(_ urls: [URL]) {
        guard !urls.isEmpty && !isImportingCustom else { return }
        isImportingCustom = true
        customImportMessage = nil

        Task {
            var addedCount = 0
            var lastTitle = ""
            var lastError: String?

            for url in urls {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                let displayName = url.lastPathComponent
                guard let data = try? Data(contentsOf: url), !data.isEmpty else {
                    lastError = "Nie udało się odczytać pliku „\(displayName)”."
                    continue
                }
                let res = catalogRepo.importCustomSong(data: data, displayName: displayName)
                switch res {
                case .success(let entry):
                    addedCount += 1
                    lastTitle = entry.title
                case .failure(let err):
                    lastError = "Nie udało się wczytać „\(displayName)” (\(err.localizedDescription))."
                }
            }

            let updated = catalogRepo.loadCustomSongs()
            self.customSongs = updated
            self.isImportingCustom = false
            if addedCount == 1 && lastError == nil {
                self.customImportMessage = "Dodano „\(lastTitle)”."
            } else if addedCount > 1 && lastError == nil {
                self.customImportMessage = "Dodano \(addedCount) utworów."
            } else if addedCount > 0, let e = lastError {
                self.customImportMessage = "Dodano \(addedCount) utworów. Błąd: \(e)"
            } else {
                self.customImportMessage = lastError
            }
            self.refreshProfileDerivedState()
        }
    }

    func deleteCustomSong(_ songId: String) {
        if audioState.activeSongId == songId {
            audioPlayer.stop()
        }
        catalogRepo.deleteCustomSong(songId: songId)
        customSongs = catalogRepo.loadCustomSongs()
        customImportMessage = "Usunięto utwór z folderu Własne."
        refreshProfileDerivedState()
    }

    // MARK: - Scene Lifecycle

    func onAppBackgrounded() {
        stopPlaybackInternal()
        closeCalibrationSession()
        flushTrackedPlayTime()
        playTimeTracker.pause()
    }
}
