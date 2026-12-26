package pl.muzyk.app.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.muzyk.app.BuildConfig
import pl.muzyk.app.audio.AudioPlayerState
import pl.muzyk.app.audio.PianoAudioEngine
import pl.muzyk.app.audio.SongAudioPlayer
import pl.muzyk.app.data.AppUpdateManager
import pl.muzyk.app.data.AppUpdatePhase
import pl.muzyk.app.data.AppUpdateUiState
import pl.muzyk.app.data.CatalogRepository
import pl.muzyk.app.data.MuzykDatabase
import java.io.File
import pl.muzyk.app.engine.CalibrationCalculator
import pl.muzyk.app.engine.PerformanceEvaluator
import pl.muzyk.app.engine.PlayTimeTracker
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.midi.MidiInputManager
import pl.muzyk.app.midi.MidiStatus
import pl.muzyk.app.model.CalibrationPhase
import pl.muzyk.app.model.CalibrationUiState
import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.HiddenStats
import pl.muzyk.app.model.LevelComputedState
import pl.muzyk.app.model.MetronomeSettings
import pl.muzyk.app.model.MuzykThemeCatalog
import pl.muzyk.app.model.NoteEvalState
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.PerformanceResult
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.model.SongEntry
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.model.ThemeCatalogView
import pl.muzyk.app.model.TimingCalibrationSettings
import pl.muzyk.app.model.UserProfile
import kotlin.random.Random

enum class MuzykScreen {
    PROFILE_PICKER,
    LEVELS_MAP,
    EXTRAS_VAULT,
    CUSTOM_SONGS,
    SONG_PLAY,
    SETTINGS,
    STATS
}

data class MuzykUiState(
    val screen: MuzykScreen = MuzykScreen.LEVELS_MAP,
    val catalog: CatalogData = CatalogData(),
    val customSongs: List<SongEntry> = emptyList(),
    val isImportingCustom: Boolean = false,
    val customImportMessage: String? = null,
    val levels: List<LevelComputedState> = emptyList(),
    val extrasVaultUnlocked: Boolean = false,
    val progressBySongId: Map<String, SongProgress> = emptyMap(),

    // Profiles & Settings
    val profiles: List<UserProfile> = emptyList(),
    val activeProfileId: Long = 1L,
    val profilesDisabled: Boolean = false,
    val metronomeSettings: MetronomeSettings = MetronomeSettings(),
    val timingCalibration: TimingCalibrationSettings = TimingCalibrationSettings(),
    val calibrationUi: CalibrationUiState = CalibrationUiState(),
    val selectedThemeId: String = "classic_light",
    val themeCatalogView: ThemeCatalogView = MuzykThemeCatalog.visibleThemesForStars(0),
    val remoteCatalogUrl: String = "",
    val isSyncingCatalog: Boolean = false,
    val syncStatusMessage: String? = null,
    val githubUpdateRepo: String = "",
    val appUpdateUi: AppUpdateUiState = AppUpdateUiState(),
    val hiddenStats: HiddenStats = HiddenStats(),

    // Top unlock banner on LevelsMapScreen ("Odblokowano nowy poziom!")
    val bannerMessage: String? = null,

    // MIDI & Audio player state
    val midiStatus: MidiStatus = MidiStatus(),
    val audioState: AudioPlayerState = AudioPlayerState(),

    // Active SongPlayScreen state
    val activeScore: ParsedScore? = null,
    val playMode: PlayMode = PlayMode.PRACTICE,
    val selectedHand: HandSelection = HandSelection.BOTH,
    val bpmScale: Float = 1.0f,
    val songMetronomeVolume: Float = 0.70f,
    val isSessionPlaying: Boolean = false,
    val practiceMeasureIndex: Int = 0,
    val previewMeasureIndex: Int = 0,
    val previewBeat: Double = 0.0,
    val startMeasureIndex: Int = 0,
    val endMeasureIndex: Int = 0,
    val loopEnabled: Boolean = false,
    val noteStates: Map<Int, NoteEvalState> = emptyMap(),
    val performanceResult: PerformanceResult? = null
) {
    val activeProfile: UserProfile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}

class MuzykViewModel(application: Application) : AndroidViewModel(application) {

    private val db = MuzykDatabase(application)
    private val catalogRepo = CatalogRepository(application)
    private val appUpdateManager = AppUpdateManager(application)
    private val audioEngine = PianoAudioEngine(application)
    private val audioPlayer = SongAudioPlayer(audioEngine)
    private val playTimeTracker = PlayTimeTracker()

    private val midiManager = MidiInputManager(
        context = application,
        onNoteOn = { midi, velocity -> handleMidiNoteOn(midi, velocity) },
        onNoteOff = { _ -> },
        onSustainChanged = { _ -> }
    )

    private var activeEvaluator: PerformanceEvaluator? = null
    private var practiceAcceptingInput: Boolean = false
    private var normalAcceptingInput: Boolean = false
    private var screenBeforePlay: MuzykScreen = MuzykScreen.LEVELS_MAP
    private var screenBeforeSettings: MuzykScreen = MuzykScreen.LEVELS_MAP
    private var playTimeFlushJob: Job? = null
    private var calibrationJob: Job? = null
    @Volatile private var calibrationGreenNanos: Long = 0L

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<MuzykUiState> = _uiState.asStateFlow()

    init {
        applyMetronomeSettingsToEngine(db.metronomeSettings)

        viewModelScope.launch {
            midiManager.status.collect { status ->
                _uiState.update { it.copy(midiStatus = status) }
            }
        }
        viewModelScope.launch {
            audioPlayer.state.collect { aState ->
                _uiState.update { st ->
                    val playingInSong = st.screen == MuzykScreen.SONG_PLAY &&
                        (aState.isPlaying || (st.playMode == PlayMode.PRACTICE && practiceAcceptingInput))
                    st.copy(
                        audioState = aState,
                        isSessionPlaying = playingInSong
                    )
                }
            }
        }

        midiManager.start(enableNetworkBridge = true)
        startPlayTimeFlushLoop()

        // Silent background catalog sync if user configured a GitHub URL
        val savedUrl = db.remoteCatalogBaseUrl
        if (savedUrl.startsWith("http")) {
            syncRemoteCatalog()
        }
    }

    private fun buildInitialState(): MuzykUiState {
        val catalog = catalogRepo.loadCatalog()
        val customSongs = catalogRepo.loadCustomSongs()
        val profiles = db.getProfiles()
        val activeId = db.activeProfileId
        val disabled = db.profilesDisabled
        val progress = db.getProgressForProfile(activeId)
        val levels = ProgressionRules.computeLevelsState(catalog, progress)
        val totalStars = ProgressionRules.totalStarsEarned(progress)
        val metro = db.metronomeSettings
        val rawTheme = db.selectedThemeId
        val validTheme = if (MuzykThemeCatalog.isUnlocked(rawTheme, totalStars)) rawTheme else "classic_light"
        val startScreen = if (db.shouldShowProfilePickerOnStartup()) {
            MuzykScreen.PROFILE_PICKER
        } else {
            MuzykScreen.LEVELS_MAP
        }

        return MuzykUiState(
            screen = startScreen,
            catalog = catalog,
            customSongs = customSongs,
            levels = levels,
            extrasVaultUnlocked = ProgressionRules.isExtrasVaultUnlocked(levels),
            progressBySongId = progress,
            profiles = profiles,
            activeProfileId = activeId,
            profilesDisabled = disabled,
            metronomeSettings = metro,
            timingCalibration = db.timingCalibration,
            songMetronomeVolume = metro.defaultVolume,
            selectedThemeId = validTheme,
            themeCatalogView = MuzykThemeCatalog.visibleThemesForStars(totalStars),
            remoteCatalogUrl = db.remoteCatalogBaseUrl,
            githubUpdateRepo = db.githubUpdateRepo,
            hiddenStats = db.computeHiddenStats(activeId, catalog, customSongs)
        )
    }

    private fun applyMetronomeSettingsToEngine(ms: MetronomeSettings) {
        audioEngine.metronomeVolume = ms.defaultVolume
        audioEngine.countInVolume = ms.countInVolume
        audioEngine.clickStyle = ms.clickStyle
    }

    private fun startPlayTimeFlushLoop() {
        playTimeFlushJob?.cancel()
        playTimeFlushJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                flushTrackedPlayTime()
            }
        }
    }

    private fun flushTrackedPlayTime() {
        val songId = playTimeTracker.currentSongId ?: return
        val secs = playTimeTracker.consumeUnflushedSeconds()
        if (secs > 0L) {
            db.recordActivePlaySeconds(_uiState.value.activeProfileId, songId, secs)
        }
    }

    private fun refreshProfileDerivedState(profileId: Long = _uiState.value.activeProfileId) {
        val catalog = _uiState.value.catalog
        val profiles = db.getProfiles()
        val progress = db.getProgressForProfile(profileId)
        val levels = ProgressionRules.computeLevelsState(catalog, progress)
        val totalStars = ProgressionRules.totalStarsEarned(progress)
        val savedTheme = db.selectedThemeId
        val validTheme = if (MuzykThemeCatalog.isUnlocked(savedTheme, totalStars)) savedTheme else "classic_light"

        _uiState.update {
            it.copy(
                profiles = profiles,
                activeProfileId = profileId,
                profilesDisabled = db.profilesDisabled,
                progressBySongId = progress,
                levels = levels,
                extrasVaultUnlocked = ProgressionRules.isExtrasVaultUnlocked(levels),
                selectedThemeId = validTheme,
                themeCatalogView = MuzykThemeCatalog.visibleThemesForStars(totalStars),
                hiddenStats = db.computeHiddenStats(profileId, catalog, it.customSongs)
            )
        }
    }

    // ==================== NAVIGATION ====================

    fun navigateBack() {
        if (_uiState.value.calibrationUi.active) {
            closeCalibrationSession()
            return
        }
        val cur = _uiState.value.screen
        when (cur) {
            MuzykScreen.SONG_PLAY -> exitSongPlay()
            MuzykScreen.STATS -> _uiState.update { it.copy(screen = MuzykScreen.SETTINGS) }
            MuzykScreen.SETTINGS -> _uiState.update { it.copy(screen = screenBeforeSettings) }
            MuzykScreen.EXTRAS_VAULT -> {
                audioPlayer.stop()
                _uiState.update { it.copy(screen = MuzykScreen.LEVELS_MAP) }
            }
            MuzykScreen.CUSTOM_SONGS -> {
                audioPlayer.stop()
                _uiState.update { it.copy(screen = MuzykScreen.LEVELS_MAP) }
            }
            MuzykScreen.PROFILE_PICKER -> {
                _uiState.update { it.copy(screen = MuzykScreen.LEVELS_MAP) }
            }
            MuzykScreen.LEVELS_MAP -> Unit
        }
    }

    fun openExtrasVault() {
        audioPlayer.stop()
        _uiState.update { it.copy(screen = MuzykScreen.EXTRAS_VAULT) }
    }

    fun openCustomSongs() {
        audioPlayer.stop()
        _uiState.update {
            it.copy(
                screen = MuzykScreen.CUSTOM_SONGS,
                customImportMessage = null
            )
        }
    }

    fun dismissCustomImportMessage() {
        _uiState.update { it.copy(customImportMessage = null) }
    }

    fun openSettings() {
        audioPlayer.stop()
        screenBeforeSettings = _uiState.value.screen.takeIf {
            it == MuzykScreen.LEVELS_MAP || it == MuzykScreen.PROFILE_PICKER
        } ?: MuzykScreen.LEVELS_MAP
        refreshProfileDerivedState()
        _uiState.update { it.copy(screen = MuzykScreen.SETTINGS) }
    }

    fun openProfilePicker() {
        audioPlayer.stop()
        _uiState.update { it.copy(screen = MuzykScreen.PROFILE_PICKER) }
    }

    fun openStats() {
        flushTrackedPlayTime()
        val st = _uiState.value
        _uiState.update {
            it.copy(
                hiddenStats = db.computeHiddenStats(st.activeProfileId, st.catalog, st.customSongs),
                screen = MuzykScreen.STATS
            )
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    // ==================== ODTWARZACZ (PREVIEW AUDIO ON ALL SONGS) ====================

    fun togglePreviewSong(song: SongEntry) {
        val curAudio = _uiState.value.audioState
        if (curAudio.activeSongId == song.id && curAudio.isPlaying) {
            audioPlayer.stop()
            return
        }
        viewModelScope.launch {
            val score = runCatching { catalogRepo.loadSongScore(song) }.getOrNull() ?: return@launch
            val resumeBeat = if (curAudio.activeSongId == song.id && curAudio.currentBeat < score.totalBeats - 0.25) {
                curAudio.currentBeat
            } else {
                0.0
            }
            audioPlayer.playListen(score = score, startBeat = resumeBeat, bpmScale = 1.0f)
        }
    }

    fun seekPreviewSongMs(song: SongEntry, targetMs: Long) {
        viewModelScope.launch {
            val score = runCatching { catalogRepo.loadSongScore(song) }.getOrNull() ?: return@launch
            audioPlayer.seekListenToMs(score, targetMs)
        }
    }

    // ==================== SONG PLAY SCREEN ====================

    fun openSong(song: SongEntry, initialMode: PlayMode = PlayMode.PRACTICE) {
        audioPlayer.stop()
        screenBeforePlay = when (_uiState.value.screen) {
            MuzykScreen.EXTRAS_VAULT -> MuzykScreen.EXTRAS_VAULT
            MuzykScreen.CUSTOM_SONGS -> MuzykScreen.CUSTOM_SONGS
            else -> MuzykScreen.LEVELS_MAP
        }
        viewModelScope.launch {
            val score = runCatching { catalogRepo.loadSongScore(song) }.getOrNull() ?: return@launch
            val evaluator = PerformanceEvaluator(score)
            val cal = _uiState.value.timingCalibration
            evaluator.configureTiming(
                earlyWindowMs = cal.effectiveEarlyWindowMs,
                lateWindowMs = cal.effectiveLateWindowMs,
                timingOffsetMs = cal.timingOffsetMs.toLong()
            )
            activeEvaluator = evaluator
            val defaultHand = if (score.hasTwoHands) HandSelection.BOTH else HandSelection.RIGHT
            val lastMeasure = (score.measures.size - 1).coerceAtLeast(0)
            val trainingSnap = if (initialMode == PlayMode.PRACTICE) {
                evaluator.startTraining(defaultHand, 0, lastMeasure)
            } else {
                null
            }
            practiceAcceptingInput = (initialMode == PlayMode.PRACTICE)
            normalAcceptingInput = false

            val noteStates = when (initialMode) {
                PlayMode.PRACTICE -> trainingSnap?.noteStates.orEmpty()
                PlayMode.NORMAL -> evaluator.startNormal(defaultHand, 1.0f, 0, lastMeasure).noteStates
                PlayMode.LISTEN -> emptyMap()
            }
            val metroVol = _uiState.value.metronomeSettings.defaultVolume
            audioEngine.metronomeVolume = metroVol
            audioPlayer.setPositionBeat(score, 0.0, 1.0f)

            playTimeTracker.start(song.id)

            _uiState.update {
                it.copy(
                    screen = MuzykScreen.SONG_PLAY,
                    activeScore = score,
                    playMode = initialMode,
                    selectedHand = defaultHand,
                    bpmScale = 1.0f,
                    songMetronomeVolume = metroVol,
                    isSessionPlaying = (initialMode == PlayMode.PRACTICE),
                    practiceMeasureIndex = trainingSnap?.currentMeasureIndex ?: 0,
                    previewMeasureIndex = trainingSnap?.currentMeasureIndex ?: 0,
                    previewBeat = 0.0,
                    startMeasureIndex = 0,
                    endMeasureIndex = lastMeasure,
                    loopEnabled = false,
                    noteStates = noteStates,
                    performanceResult = null
                )
            }
        }
    }

    fun exitSongPlay() {
        stopPlaybackInternal()
        flushTrackedPlayTime()
        playTimeTracker.reset()
        activeEvaluator = null
        refreshProfileDerivedState()
        _uiState.update {
            it.copy(
                screen = screenBeforePlay,
                activeScore = null,
                isSessionPlaying = false,
                performanceResult = null
            )
        }
    }

    fun liveBeatNow(): Double = audioPlayer.liveBeatNow()

    fun setPlayMode(mode: PlayMode) {
        stopPlaybackInternal()
        val st = _uiState.value
        val score = st.activeScore ?: return
        val eval = activeEvaluator ?: return
        val startBeat = score.measures.getOrNull(st.startMeasureIndex)?.startBeat ?: 0.0
        audioPlayer.setPositionBeat(score, startBeat, st.bpmScale)
        when (mode) {
            PlayMode.PRACTICE -> {
                val snap = eval.startTraining(st.selectedHand, st.startMeasureIndex, st.endMeasureIndex)
                val snapBeat = score.measures.getOrNull(snap.currentMeasureIndex)?.startBeat ?: startBeat
                practiceAcceptingInput = !snap.isFinished
                normalAcceptingInput = false
                _uiState.update {
                    it.copy(
                        playMode = mode,
                        practiceMeasureIndex = snap.currentMeasureIndex,
                        previewMeasureIndex = snap.currentMeasureIndex,
                        previewBeat = snapBeat,
                        noteStates = snap.noteStates,
                        performanceResult = null,
                        isSessionPlaying = !snap.isFinished
                    )
                }
            }
            PlayMode.NORMAL -> {
                practiceAcceptingInput = false
                val noteStates = eval.startNormal(st.selectedHand, st.bpmScale, st.startMeasureIndex, st.endMeasureIndex).noteStates
                _uiState.update {
                    it.copy(
                        playMode = mode,
                        previewMeasureIndex = st.startMeasureIndex,
                        previewBeat = startBeat,
                        noteStates = noteStates,
                        performanceResult = null,
                        isSessionPlaying = false
                    )
                }
            }
            PlayMode.LISTEN -> {
                practiceAcceptingInput = false
                _uiState.update {
                    it.copy(
                        playMode = mode,
                        previewMeasureIndex = st.startMeasureIndex,
                        previewBeat = startBeat,
                        noteStates = emptyMap(),
                        performanceResult = null,
                        isSessionPlaying = false
                    )
                }
            }
        }
    }

    fun setHandSelection(hand: HandSelection) {
        val st = _uiState.value
        val score = st.activeScore ?: return
        val effectiveHand = if (!score.hasTwoHands) HandSelection.RIGHT else hand
        stopPlaybackInternal()
        val eval = activeEvaluator
        if (eval != null && st.playMode == PlayMode.PRACTICE) {
            val snap = eval.startTraining(effectiveHand, st.startMeasureIndex, st.endMeasureIndex)
            val snapBeat = score.measures.getOrNull(snap.currentMeasureIndex)?.startBeat ?: 0.0
            practiceAcceptingInput = !snap.isFinished
            _uiState.update {
                it.copy(
                    selectedHand = effectiveHand,
                    practiceMeasureIndex = snap.currentMeasureIndex,
                    previewMeasureIndex = snap.currentMeasureIndex,
                    previewBeat = snapBeat,
                    noteStates = snap.noteStates,
                    performanceResult = null,
                    isSessionPlaying = !snap.isFinished
                )
            }
        } else {
            val noteStates = if (eval != null && st.playMode == PlayMode.NORMAL) {
                eval.startNormal(effectiveHand, st.bpmScale, st.startMeasureIndex, st.endMeasureIndex).noteStates
            } else emptyMap()
            _uiState.update {
                it.copy(
                    selectedHand = effectiveHand,
                    noteStates = noteStates,
                    performanceResult = null,
                    isSessionPlaying = false
                )
            }
        }
    }

    private fun measureIndexForBeat(score: ParsedScore, beat: Double): Int {
        if (score.measures.isEmpty()) return 0
        val idx = score.measures.indexOfLast { it.startBeat <= beat + 0.001 }
        return idx.coerceIn(0, score.measures.lastIndex)
    }

    /**
     * Stopped-only free preview scrubbing across the entire song.
     * NEVER mutates the A-B loop range (`startMeasureIndex` / `endMeasureIndex`).
     */
    fun scrubPreviewBeat(beat: Double) {
        val st = _uiState.value
        if (st.isSessionPlaying || st.audioState.isPlaying || st.audioState.isCountIn) return
        val score = st.activeScore ?: return
        if (score.measures.isEmpty()) return
        val clampedBeat = beat.coerceIn(0.0, score.totalBeats)
        val mIdx = measureIndexForBeat(score, clampedBeat)
        audioPlayer.setPositionBeat(score, clampedBeat, st.bpmScale)
        _uiState.update {
            it.copy(
                previewBeat = clampedBeat,
                previewMeasureIndex = mIdx
            )
        }
    }

    fun scrubPreviewMeasure(measureIndex: Int) {
        val st = _uiState.value
        if (st.isSessionPlaying || st.audioState.isPlaying || st.audioState.isCountIn) return
        val score = st.activeScore ?: return
        if (score.measures.isEmpty()) return
        val mIdx = measureIndex.coerceIn(0, score.measures.lastIndex)
        val beat = score.measures[mIdx].startBeat
        audioPlayer.setPositionBeat(score, beat, st.bpmScale)
        _uiState.update {
            it.copy(
                previewBeat = beat,
                previewMeasureIndex = mIdx
            )
        }
    }

    fun setLoopStartMeasure(measureIndex: Int) {
        val st = _uiState.value
        val score = st.activeScore ?: return
        if (score.measures.isEmpty()) return
        stopPlaybackInternal()
        val maxIdx = score.measures.lastIndex
        val newStart = measureIndex.coerceIn(0, maxIdx)
        val newEnd = st.endMeasureIndex.coerceIn(newStart, maxIdx)
        val startBeat = score.measures[newStart].startBeat
        audioPlayer.setPositionBeat(score, startBeat, st.bpmScale)
        _uiState.update {
            it.copy(
                startMeasureIndex = newStart,
                endMeasureIndex = newEnd,
                previewMeasureIndex = newStart,
                previewBeat = startBeat,
                practiceMeasureIndex = newStart,
                noteStates = emptyMap(),
                performanceResult = null,
                isSessionPlaying = false
            )
        }
    }

    fun setLoopEndMeasure(measureIndex: Int) {
        val st = _uiState.value
        val score = st.activeScore ?: return
        if (score.measures.isEmpty()) return
        stopPlaybackInternal()
        val maxIdx = score.measures.lastIndex
        val newEnd = measureIndex.coerceIn(0, maxIdx)
        val newStart = st.startMeasureIndex.coerceIn(0, newEnd)
        val endM = score.measures[newEnd]
        val endFocusBeat = (endM.startBeat + endM.durationBeats - 2.0)
            .coerceAtLeast(endM.startBeat)
            .coerceIn(0.0, score.totalBeats)
        audioPlayer.setPositionBeat(score, endFocusBeat, st.bpmScale)
        _uiState.update {
            it.copy(
                startMeasureIndex = newStart,
                endMeasureIndex = newEnd,
                previewMeasureIndex = newEnd,
                previewBeat = endFocusBeat,
                noteStates = emptyMap(),
                performanceResult = null,
                isSessionPlaying = false
            )
        }
    }

    fun setLoopEnabled(enabled: Boolean) {
        val st = _uiState.value
        if (st.playMode != PlayMode.PRACTICE && (st.isSessionPlaying || st.audioState.isPlaying || st.audioState.isCountIn)) {
            stopPlaybackInternal()
        }
        _uiState.update { it.copy(loopEnabled = enabled) }
    }

    fun resetFullRange() {
        val st = _uiState.value
        val score = st.activeScore ?: return
        if (score.measures.isEmpty()) return
        stopPlaybackInternal()
        val maxIdx = score.measures.lastIndex
        audioPlayer.setPositionBeat(score, 0.0, st.bpmScale)
        _uiState.update {
            it.copy(
                startMeasureIndex = 0,
                endMeasureIndex = maxIdx,
                loopEnabled = false,
                previewMeasureIndex = 0,
                previewBeat = 0.0,
                practiceMeasureIndex = 0,
                noteStates = emptyMap(),
                performanceResult = null,
                isSessionPlaying = false
            )
        }
    }

    fun setBpmScale(scale: Float) {
        val clamped = scale.coerceIn(0.4f, 1.5f)
        audioPlayer.updateBpmScale(clamped)
        _uiState.update { it.copy(bpmScale = clamped) }
    }

    fun resetBaseTempo() {
        setBpmScale(1.0f)
    }

    fun setSongMetronomeVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        audioEngine.metronomeVolume = clamped
        _uiState.update { it.copy(songMetronomeVolume = clamped) }
    }

    fun toggleStartStopSong() {
        val st = _uiState.value
        if (st.isSessionPlaying || st.audioState.isPlaying || st.audioState.isCountIn) {
            stopPlaybackInternal()
        } else {
            startCurrentModePlayback()
        }
    }

    fun restartSong() {
        stopPlaybackInternal()
        startCurrentModePlayback()
    }

    fun dismissPerformanceResult() {
        _uiState.update { it.copy(performanceResult = null) }
    }

    private fun startCurrentModePlayback() {
        val st = _uiState.value
        val score = st.activeScore ?: return
        val eval = activeEvaluator ?: return
        if (score.measures.isEmpty()) return

        val startM = st.startMeasureIndex.coerceIn(0, score.measures.lastIndex)
        val endM = st.endMeasureIndex.coerceIn(startM, score.measures.lastIndex)
        val startBeat = score.measures[startM].startBeat
        val endBeat = score.measures[endM].let { it.startBeat + it.durationBeats }

        playTimeTracker.recordActivity()
        _uiState.update {
            it.copy(
                performanceResult = null,
                previewMeasureIndex = startM,
                previewBeat = startBeat
            )
        }

        when (st.playMode) {
            PlayMode.LISTEN -> {
                practiceAcceptingInput = false
                normalAcceptingInput = false
                audioPlayer.playListen(
                    score = score,
                    startBeat = startBeat,
                    endBeat = endBeat,
                    bpmScale = st.bpmScale,
                    loopSection = st.loopEnabled
                )
            }
            PlayMode.PRACTICE -> {
                audioPlayer.stop()
                normalAcceptingInput = false
                val snap = eval.startTraining(st.selectedHand, startM, endM)
                val snapBeat = score.measures.getOrNull(snap.currentMeasureIndex)?.startBeat ?: startBeat
                practiceAcceptingInput = !snap.isFinished
                playTimeTracker.recordActivity()
                _uiState.update {
                    it.copy(
                        practiceMeasureIndex = snap.currentMeasureIndex,
                        previewMeasureIndex = snap.currentMeasureIndex,
                        previewBeat = snapBeat,
                        noteStates = snap.noteStates,
                        isSessionPlaying = !snap.isFinished
                    )
                }
            }
            PlayMode.NORMAL -> {
                practiceAcceptingInput = false
                normalAcceptingInput = false
                val cal = st.timingCalibration
                eval.configureTiming(
                    earlyWindowMs = cal.effectiveEarlyWindowMs,
                    lateWindowMs = cal.effectiveLateWindowMs,
                    timingOffsetMs = cal.timingOffsetMs.toLong()
                )
                val snap = eval.startNormal(st.selectedHand, st.bpmScale, startM, endM)
                _uiState.update { it.copy(noteStates = snap.noteStates) }
                // Mandatory 4-beat count-in ALWAYS plays before Normal mode!
                audioPlayer.startWithCountIn(
                    score = score,
                    startBeat = startBeat,
                    endBeat = endBeat,
                    bpmScale = st.bpmScale,
                    playAccompanimentForOtherHand = st.selectedHand,
                    withMetronome = true,
                    loopSection = st.loopEnabled,
                    runSteadyClockAfterCountIn = true,
                    onEarlyInputReady = {
                        normalAcceptingInput = true
                        playTimeTracker.recordActivity()
                    },
                    onCountInFinished = {
                        normalAcceptingInput = true
                        playTimeTracker.recordActivity()
                    },
                    onBeatTick = { curBeat ->
                        val updated = eval.updateNormalPlayhead(curBeat)
                        _uiState.update { it.copy(noteStates = updated.noteStates) }
                    },
                    onFinished = {
                        normalAcceptingInput = false
                        finalizeNormalSession()
                    }
                )
            }
        }
    }

    private fun finalizeNormalSession() {
        val st = _uiState.value
        val score = st.activeScore ?: return
        val eval = activeEvaluator ?: return

        val beforeProg = db.getProgressForProfile(st.activeProfileId)
        val result = eval.finishNormal(st.catalog, beforeProg)

        var nextBanner = st.bannerMessage
        if (result.isOfficialRecord) {
            db.recordOfficialAttempt(st.activeProfileId, score.songId, result.percent)
            if (result.unlockedNewLevelNumber != null) {
                nextBanner = if (result.unlockedExtrasVault) {
                    "Odblokowano nowy poziom (Poziom ${result.unlockedNewLevelNumber}) oraz schowek Inne!"
                } else {
                    "Odblokowano nowy poziom! (Poziom ${result.unlockedNewLevelNumber})"
                }
            } else if (result.unlockedExtrasVault) {
                nextBanner = "Odblokowano schowek Inne!"
            }
        }

        flushTrackedPlayTime()
        refreshProfileDerivedState()
        _uiState.update {
            it.copy(
                noteStates = eval.normalSnapshot().noteStates,
                performanceResult = result,
                isSessionPlaying = false,
                bannerMessage = nextBanner
            )
        }
    }

    private fun stopPlaybackInternal() {
        val st = _uiState.value
        val score = st.activeScore
        val capturedBeat: Double
        val capturedMeasure: Int
        if (score != null && score.measures.isNotEmpty()) {
            if (st.playMode == PlayMode.PRACTICE) {
                capturedMeasure = st.practiceMeasureIndex.coerceIn(0, score.measures.lastIndex)
                capturedBeat = score.measures[capturedMeasure].startBeat
            } else if (st.audioState.isPlaying) {
                capturedBeat = audioPlayer.liveBeatNow().coerceIn(0.0, score.totalBeats)
                capturedMeasure = measureIndexForBeat(score, capturedBeat)
            } else {
                capturedBeat = st.previewBeat
                capturedMeasure = st.previewMeasureIndex
            }
        } else {
            capturedBeat = st.previewBeat
            capturedMeasure = st.previewMeasureIndex
        }
        practiceAcceptingInput = false
        normalAcceptingInput = false
        audioPlayer.stop()
        if (score != null && score.measures.isNotEmpty()) {
            audioPlayer.setPositionBeat(score, capturedBeat, st.bpmScale)
        }
        _uiState.update {
            it.copy(
                isSessionPlaying = false,
                previewBeat = capturedBeat,
                previewMeasureIndex = capturedMeasure
            )
        }
    }

    private fun handleMidiNoteOn(midi: Int, velocity: Int) {
        if (velocity <= 0) return
        if (_uiState.value.calibrationUi.active) {
            handleCalibrationInput()
            return
        }
        val st = _uiState.value
        if (st.screen != MuzykScreen.SONG_PLAY) return
        val eval = activeEvaluator ?: return

        playTimeTracker.recordActivity()

        when (st.playMode) {
            PlayMode.PRACTICE -> {
                if (!practiceAcceptingInput) return
                val snap = eval.onTrainingNoteOn(midi)
                if (snap.isFinished) {
                    val restarted = eval.startTraining(st.selectedHand, st.startMeasureIndex, st.endMeasureIndex)
                    val resetBeat = st.activeScore?.measures?.getOrNull(restarted.currentMeasureIndex)?.startBeat ?: 0.0
                    practiceAcceptingInput = !restarted.isFinished
                    _uiState.update {
                        it.copy(
                            practiceMeasureIndex = restarted.currentMeasureIndex,
                            previewMeasureIndex = restarted.currentMeasureIndex,
                            previewBeat = resetBeat,
                            noteStates = restarted.noteStates,
                            isSessionPlaying = !restarted.isFinished
                        )
                    }
                } else {
                    val snapBeat = st.activeScore?.measures?.getOrNull(snap.currentMeasureIndex)?.startBeat ?: st.previewBeat
                    _uiState.update {
                        it.copy(
                            practiceMeasureIndex = snap.currentMeasureIndex,
                            previewMeasureIndex = snap.currentMeasureIndex,
                            previewBeat = snapBeat,
                            noteStates = snap.noteStates
                        )
                    }
                }
            }
            PlayMode.NORMAL -> {
                if (!normalAcceptingInput) return
                val snap = eval.onNormalNoteOn(midi, audioPlayer.liveBeatNow())
                _uiState.update { it.copy(noteStates = snap.noteStates) }
            }
            PlayMode.LISTEN -> Unit
        }
    }

    // ==================== PROFILES, SETTINGS, THEMES, REMOTE SYNC ====================

    fun selectProfile(profileId: Long, goToLevelsMap: Boolean = false) {
        flushTrackedPlayTime()
        db.activeProfileId = profileId
        refreshProfileDerivedState(profileId)
        if (goToLevelsMap) {
            _uiState.update { it.copy(screen = MuzykScreen.LEVELS_MAP) }
        }
    }

    fun addProfile(name: String, avatarIndex: Int) {
        val created = db.addProfile(name, avatarIndex)
        db.activeProfileId = created.id
        refreshProfileDerivedState(created.id)
    }

    fun renameProfile(profileId: Long, newName: String) {
        db.renameProfile(profileId, newName)
        refreshProfileDerivedState()
    }

    fun toggleProfilesDisabled(disabled: Boolean) {
        // NEVER deletes profile rows!
        db.profilesDisabled = disabled
        refreshProfileDerivedState()
    }

    fun updateMetronomeSettings(settings: MetronomeSettings) {
        db.metronomeSettings = settings
        applyMetronomeSettingsToEngine(settings)
        _uiState.update {
            it.copy(
                metronomeSettings = settings,
                songMetronomeVolume = settings.defaultVolume
            )
        }
    }

    // ==================== TIMING / LATENCY CALIBRATION (5 GREEN FLASHES) ====================

    fun updateTimingCalibration(settings: TimingCalibrationSettings) {
        val cleaned = settings.copy(
            hitToleranceMs = settings.hitToleranceMs.coerceIn(180, 400),
            earlyBonusMs = settings.earlyBonusMs.coerceIn(0, 120),
            timingOffsetMs = settings.timingOffsetMs.coerceIn(-200, 200),
            lastMeasuredMedianMs = settings.lastMeasuredMedianMs.coerceAtLeast(0)
        )
        db.timingCalibration = cleaned
        activeEvaluator?.configureTiming(
            earlyWindowMs = cleaned.effectiveEarlyWindowMs,
            lateWindowMs = cleaned.effectiveLateWindowMs,
            timingOffsetMs = cleaned.timingOffsetMs.toLong()
        )
        _uiState.update { it.copy(timingCalibration = cleaned) }
    }

    fun resetTimingCalibration() {
        updateTimingCalibration(TimingCalibrationSettings())
    }

    fun startCalibrationSession() {
        calibrationJob?.cancel()
        audioPlayer.stop()
        _uiState.update {
            it.copy(
                calibrationUi = CalibrationUiState(
                    active = true,
                    phase = CalibrationPhase.WAITING_FOR_GREEN,
                    currentTrialIndex = 0,
                    totalTrials = 5,
                    recordedTrialsMs = emptyList(),
                    lastTrialMs = null
                )
            )
        }
        scheduleNextCalibrationFlash(0)
    }

    private fun scheduleNextCalibrationFlash(trialIndex: Int) {
        calibrationJob?.cancel()
        calibrationJob = viewModelScope.launch {
            val waitMs = Random.nextLong(1100L, 2300L)
            delay(waitMs)
            if (!_uiState.value.calibrationUi.active) return@launch
            calibrationGreenNanos = System.nanoTime()
            audioEngine.playMetronomeClick(accent = true, isCountIn = true)
            _uiState.update {
                it.copy(
                    calibrationUi = it.calibrationUi.copy(
                        phase = CalibrationPhase.GREEN_NOW,
                        currentTrialIndex = trialIndex
                    )
                )
            }
        }
    }

    fun handleCalibrationInput() {
        val cal = _uiState.value.calibrationUi
        if (!cal.active) return

        when (cal.phase) {
            CalibrationPhase.WAITING_FOR_GREEN -> {
                calibrationJob?.cancel()
                _uiState.update {
                    it.copy(calibrationUi = cal.copy(phase = CalibrationPhase.TOO_EARLY))
                }
                calibrationJob = viewModelScope.launch {
                    delay(900L)
                    if (!_uiState.value.calibrationUi.active) return@launch
                    _uiState.update {
                        it.copy(calibrationUi = it.calibrationUi.copy(phase = CalibrationPhase.WAITING_FOR_GREEN))
                    }
                    scheduleNextCalibrationFlash(cal.currentTrialIndex)
                }
            }
            CalibrationPhase.GREEN_NOW -> {
                val deltaMs = ((System.nanoTime() - calibrationGreenNanos) / 1_000_000L).coerceIn(40L, 1200L)
                val updatedList = cal.recordedTrialsMs + deltaMs
                if (updatedList.size >= cal.totalTrials) {
                    val result = CalibrationCalculator.computeFromTrialsMs(updatedList)
                    _uiState.update {
                        it.copy(
                            calibrationUi = cal.copy(
                                phase = CalibrationPhase.FINISHED,
                                recordedTrialsMs = updatedList,
                                lastTrialMs = deltaMs,
                                computedMedianMs = result.medianMs,
                                computedAvgMs = result.avgMs,
                                recommendedToleranceMs = result.recommendedToleranceMs
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            calibrationUi = cal.copy(
                                phase = CalibrationPhase.TRIAL_RECORDED,
                                recordedTrialsMs = updatedList,
                                lastTrialMs = deltaMs
                            )
                        )
                    }
                    calibrationJob?.cancel()
                    calibrationJob = viewModelScope.launch {
                        delay(700L)
                        if (!_uiState.value.calibrationUi.active) return@launch
                        _uiState.update {
                            it.copy(
                                calibrationUi = it.calibrationUi.copy(
                                    phase = CalibrationPhase.WAITING_FOR_GREEN,
                                    currentTrialIndex = updatedList.size
                                )
                            )
                        }
                        scheduleNextCalibrationFlash(updatedList.size)
                    }
                }
            }
            else -> Unit
        }
    }

    fun applyCalibrationResult() {
        val ui = _uiState.value.calibrationUi
        val cur = _uiState.value.timingCalibration
        updateTimingCalibration(
            cur.copy(
                hitToleranceMs = ui.recommendedToleranceMs,
                lastMeasuredMedianMs = ui.computedMedianMs.toInt()
            )
        )
        closeCalibrationSession()
    }

    fun closeCalibrationSession() {
        calibrationJob?.cancel()
        calibrationJob = null
        _uiState.update { it.copy(calibrationUi = CalibrationUiState(active = false)) }
    }

    fun selectTheme(themeId: String) {
        val totalStars = ProgressionRules.totalStarsEarned(_uiState.value.progressBySongId)
        if (!MuzykThemeCatalog.isUnlocked(themeId, totalStars)) return
        db.selectedThemeId = themeId
        _uiState.update { it.copy(selectedThemeId = themeId) }
    }

    fun updateRemoteCatalogUrl(url: String) {
        db.remoteCatalogBaseUrl = url
        _uiState.update { it.copy(remoteCatalogUrl = url) }
    }

    fun syncRemoteCatalog() {
        val url = _uiState.value.remoteCatalogUrl
        if (_uiState.value.isSyncingCatalog) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingCatalog = true, syncStatusMessage = null) }
            val result = catalogRepo.syncFromRemote(url)
            val newCatalog = result.catalog ?: catalogRepo.loadCatalog()
            _uiState.update {
                it.copy(
                    catalog = newCatalog,
                    isSyncingCatalog = false,
                    syncStatusMessage = result.messagePl
                )
            }
            refreshProfileDerivedState()
        }
    }

    // ==================== MANUAL GITHUB RELEASES APP UPDATE ====================

    fun updateGithubUpdateRepo(repo: String) {
        db.githubUpdateRepo = repo
        _uiState.update { st ->
            st.copy(
                githubUpdateRepo = repo,
                appUpdateUi = if (st.appUpdateUi.phase == AppUpdatePhase.ERROR) {
                    AppUpdateUiState()
                } else {
                    st.appUpdateUi
                }
            )
        }
    }

    fun checkAndInstallAppUpdate() {
        val curPhase = _uiState.value.appUpdateUi.phase
        if (curPhase == AppUpdatePhase.CHECKING || curPhase == AppUpdatePhase.DOWNLOADING) return

        val effectiveRepo = _uiState.value.githubUpdateRepo.ifBlank { _uiState.value.remoteCatalogUrl }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    appUpdateUi = AppUpdateUiState(
                        phase = AppUpdatePhase.CHECKING,
                        statusMessage = "Sprawdzanie najnowszej wersji na GitHub..."
                    )
                )
            }

            val releaseRes = appUpdateManager.checkLatestRelease(effectiveRepo)
            val info = releaseRes.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        appUpdateUi = AppUpdateUiState(
                            phase = AppUpdatePhase.ERROR,
                            statusMessage = err.message ?: "Nie udało się sprawdzić aktualizacji."
                        )
                    )
                }
                return@launch
            }

            if (!AppUpdateManager.isRemoteNewer(info.tagName, BuildConfig.VERSION_NAME)) {
                _uiState.update {
                    it.copy(
                        appUpdateUi = AppUpdateUiState(
                            phase = AppUpdatePhase.UP_TO_DATE,
                            latestTag = info.tagName,
                            statusMessage = "Masz najnowszą wersję (v${BuildConfig.VERSION_NAME})."
                        )
                    )
                }
                return@launch
            }

            val apkUrl = info.apkDownloadUrl
            if (apkUrl.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        appUpdateUi = AppUpdateUiState(
                            phase = AppUpdatePhase.ERROR,
                            latestTag = info.tagName,
                            statusMessage = "Wydanie ${info.tagName} nie zawiera pliku .apk w załącznikach."
                        )
                    )
                }
                return@launch
            }

            val sizeLabel = AppUpdateManager.formatSizeMb(info.apkSizeBytes)
            val downloadingLabel = if (sizeLabel.isNotBlank()) {
                "Pobieranie ${info.tagName} ($sizeLabel)..."
            } else {
                "Pobieranie ${info.tagName}..."
            }
            _uiState.update {
                it.copy(
                    appUpdateUi = AppUpdateUiState(
                        phase = AppUpdatePhase.DOWNLOADING,
                        latestTag = info.tagName,
                        downloadProgress = 0f,
                        statusMessage = downloadingLabel
                    )
                )
            }

            val downloadRes = appUpdateManager.downloadApk(
                downloadUrl = apkUrl,
                expectedSizeBytes = info.apkSizeBytes,
                onProgress = { progress ->
                    _uiState.update { st ->
                        st.copy(
                            appUpdateUi = st.appUpdateUi.copy(
                                phase = AppUpdatePhase.DOWNLOADING,
                                downloadProgress = progress
                            )
                        )
                    }
                }
            )
            val apkFile = downloadRes.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        appUpdateUi = AppUpdateUiState(
                            phase = AppUpdatePhase.ERROR,
                            latestTag = info.tagName,
                            statusMessage = err.message ?: "Błąd pobierania aktualizacji."
                        )
                    )
                }
                return@launch
            }

            installApkOrRequestPermission(apkFile, info.tagName)
        }
    }

    fun installDownloadedUpdate() {
        val file = appUpdateManager.cachedUpdateApkFile()
        if (file.exists() && file.length() > 0L) {
            installApkOrRequestPermission(file, _uiState.value.appUpdateUi.latestTag)
        } else {
            checkAndInstallAppUpdate()
        }
    }

    private fun installApkOrRequestPermission(apkFile: File, tag: String?) {
        val app = getApplication<Application>()
        if (!appUpdateManager.canInstallPackages()) {
            _uiState.update {
                it.copy(
                    appUpdateUi = AppUpdateUiState(
                        phase = AppUpdatePhase.NEEDS_INSTALL_PERMISSION,
                        latestTag = tag,
                        hasDownloadedApk = true,
                        statusMessage = "Zezwól aplikacji Muzyk na instalowanie aktualizacji, a potem wróć i kliknij „Zainstaluj pobraną aktualizację”."
                    )
                )
            }
            runCatching { app.startActivity(appUpdateManager.createInstallPermissionIntent()) }
            return
        }

        val started = runCatching {
            app.startActivity(appUpdateManager.createInstallApkIntent(apkFile))
        }.isSuccess

        _uiState.update {
            it.copy(
                appUpdateUi = if (started) {
                    AppUpdateUiState(
                        phase = AppUpdatePhase.IDLE,
                        latestTag = tag,
                        hasDownloadedApk = true,
                        statusMessage = "Uruchomiono instalator wersji ${tag ?: ""}."
                    )
                } else {
                    AppUpdateUiState(
                        phase = AppUpdatePhase.ERROR,
                        latestTag = tag,
                        hasDownloadedApk = true,
                        statusMessage = "Nie udało się otworzyć instalatora Android."
                    )
                }
            )
        }
    }

    // ==================== CUSTOM MUSICXML SONGS ====================

    fun importCustomSongUris(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.isImportingCustom) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingCustom = true, customImportMessage = null) }
            val resolver = getApplication<Application>().contentResolver
            var addedCount = 0
            var lastAddedTitle = ""
            var lastError: String? = null

            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    val displayName = resolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: uri.lastPathSegment ?: "utwor.musicxml"

                    val bytes = runCatching {
                        resolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()

                    if (bytes == null || bytes.isEmpty()) {
                        lastError = "Nie udało się odczytać pliku „$displayName”."
                        continue
                    }

                    val res = catalogRepo.importCustomSong(bytes, displayName)
                    res.onSuccess { entry ->
                        addedCount++
                        lastAddedTitle = entry.title
                    }.onFailure { err ->
                        lastError = "Nie udało się wczytać „$displayName” (${err.message ?: "sprawdź format .musicxml, .xml lub .mxl"})."
                    }
                }
            }

            val updatedCustom = withContext(Dispatchers.IO) { catalogRepo.loadCustomSongs() }
            val msg = when {
                addedCount == 1 && lastError == null -> "Dodano „$lastAddedTitle”."
                addedCount > 1 && lastError == null -> "Dodano $addedCount utworów."
                addedCount > 0 && lastError != null -> "Dodano $addedCount utworów. Błąd: $lastError"
                lastError != null -> lastError
                else -> null
            }

            _uiState.update {
                it.copy(
                    customSongs = updatedCustom,
                    isImportingCustom = false,
                    customImportMessage = msg
                )
            }
            refreshProfileDerivedState()
        }
    }

    fun deleteCustomSong(songId: String) {
        if (_uiState.value.audioState.activeSongId == songId) {
            audioPlayer.stop()
        }
        viewModelScope.launch {
            val updatedCustom = withContext(Dispatchers.IO) {
                catalogRepo.deleteCustomSong(songId)
                catalogRepo.loadCustomSongs()
            }
            _uiState.update {
                it.copy(
                    customSongs = updatedCustom,
                    customImportMessage = "Usunięto utwór z folderu Własne."
                )
            }
            refreshProfileDerivedState()
        }
    }

    // ==================== LIFECYCLE ====================

    fun onAppPaused() {
        stopPlaybackInternal()
        closeCalibrationSession()
        flushTrackedPlayTime()
        playTimeTracker.pause()
    }

    override fun onCleared() {
        super.onCleared()
        stopPlaybackInternal()
        calibrationJob?.cancel()
        flushTrackedPlayTime()
        playTimeFlushJob?.cancel()
        midiManager.stop()
        audioEngine.release()
    }
}
