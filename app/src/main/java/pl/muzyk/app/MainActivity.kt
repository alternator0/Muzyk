package pl.muzyk.app

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import pl.muzyk.app.ui.MuzykScreen
import pl.muzyk.app.ui.MuzykViewModel
import pl.muzyk.app.ui.screens.CustomSongsScreen
import pl.muzyk.app.ui.screens.ExtrasVaultScreen
import pl.muzyk.app.ui.screens.LevelsMapScreen
import pl.muzyk.app.ui.screens.ProfilePickerScreen
import pl.muzyk.app.ui.screens.SettingsScreen
import pl.muzyk.app.ui.screens.SongPlayScreen
import pl.muzyk.app.ui.screens.StatsScreen
import pl.muzyk.app.ui.theme.MuzykTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MuzykApp()
        }
    }
}

@Composable
private fun MuzykApp(vm: MuzykViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val customFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importCustomSongUris(uris)
        }
    }

    // Keep screen awake during piano play or Odtwarzacz audio playback
    val keepAwake = state.screen == MuzykScreen.SONG_PLAY || state.audioState.isPlaying
    DisposableEffect(keepAwake) {
        val window = (view.context as? Activity)?.window
        if (keepAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Pause playback & flush active play time when app goes to background
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                vm.onAppPaused()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MuzykTheme(themeId = state.selectedThemeId) {
        if (state.screen != MuzykScreen.LEVELS_MAP && state.screen != MuzykScreen.PROFILE_PICKER) {
            BackHandler { vm.navigateBack() }
        }

        when (state.screen) {
            MuzykScreen.PROFILE_PICKER -> ProfilePickerScreen(
                profiles = state.profiles,
                activeProfileId = state.activeProfileId,
                onSelectProfile = { profile -> vm.selectProfile(profile.id, goToLevelsMap = true) },
                onOpenSettings = vm::openSettings
            )

            MuzykScreen.LEVELS_MAP -> LevelsMapScreen(
                levels = state.levels,
                extrasVaultUnlocked = state.extrasVaultUnlocked,
                extrasCount = state.catalog.extras.size,
                customSongsCount = state.customSongs.size,
                activeProfile = state.activeProfile,
                profilesEnabled = !state.profilesDisabled && state.profiles.size > 1,
                audioState = state.audioState,
                bannerMessage = state.bannerMessage,
                onDismissBanner = vm::dismissBanner,
                onSelectSong = { song, mode -> vm.openSong(song, mode) },
                onTogglePlaySong = vm::togglePreviewSong,
                onSeekSongMs = vm::seekPreviewSongMs,
                onOpenExtrasVault = vm::openExtrasVault,
                onOpenCustomSongs = vm::openCustomSongs,
                onOpenSettings = vm::openSettings,
                onSwitchProfile = if (!state.profilesDisabled && state.profiles.size > 1) vm::openProfilePicker else null
            )

            MuzykScreen.CUSTOM_SONGS -> CustomSongsScreen(
                songs = state.customSongs,
                progressBySongId = state.progressBySongId,
                audioState = state.audioState,
                isImporting = state.isImportingCustom,
                statusMessage = state.customImportMessage,
                onDismissStatus = vm::dismissCustomImportMessage,
                onAddFiles = { customFilePicker.launch(arrayOf("*/*")) },
                onDeleteSong = { song -> vm.deleteCustomSong(song.id) },
                onSelectSong = { song, mode -> vm.openSong(song, mode) },
                onTogglePlaySong = vm::togglePreviewSong,
                onSeekSongMs = vm::seekPreviewSongMs,
                onBack = vm::navigateBack
            )

            MuzykScreen.EXTRAS_VAULT -> ExtrasVaultScreen(
                songs = state.catalog.extras,
                isUnlocked = state.extrasVaultUnlocked,
                progressBySongId = state.progressBySongId,
                audioState = state.audioState,
                onSelectSong = { song, mode -> vm.openSong(song, mode) },
                onTogglePlaySong = vm::togglePreviewSong,
                onSeekSongMs = vm::seekPreviewSongMs,
                onBack = vm::navigateBack
            )

            MuzykScreen.SONG_PLAY -> {
                val score = state.activeScore
                if (score != null) {
                    SongPlayScreen(
                        score = score,
                        mode = state.playMode,
                        hand = state.selectedHand,
                        bpmScale = state.bpmScale,
                        metronomeVolume = state.songMetronomeVolume,
                        isPlaying = state.isSessionPlaying,
                        countInBeat = state.audioState.countInBeat,
                        currentBeatProvider = vm::liveBeatNow,
                        previewBeat = state.previewBeat,
                        previewMeasureIndex = state.previewMeasureIndex,
                        practiceMeasureIndex = state.practiceMeasureIndex,
                        startMeasureIndex = state.startMeasureIndex,
                        endMeasureIndex = state.endMeasureIndex,
                        loopEnabled = state.loopEnabled,
                        noteStates = state.noteStates,
                        midiConnected = state.midiStatus.connected,
                        midiDeviceName = state.midiStatus.deviceName,
                        performanceResult = state.performanceResult,
                        onModeChange = vm::setPlayMode,
                        onHandChange = vm::setHandSelection,
                        onStartStop = vm::toggleStartStopSong,
                        onRestart = vm::restartSong,
                        onScrubPreviewBeat = vm::scrubPreviewBeat,
                        onScrubPreviewMeasure = vm::scrubPreviewMeasure,
                        onSetLoopStartMeasure = vm::setLoopStartMeasure,
                        onSetLoopEndMeasure = vm::setLoopEndMeasure,
                        onSetLoopEnabled = vm::setLoopEnabled,
                        onResetFullRange = vm::resetFullRange,
                        onBpmScaleChange = vm::setBpmScale,
                        onResetBaseTempo = vm::resetBaseTempo,
                        onMetronomeVolumeChange = vm::setSongMetronomeVolume,
                        onDismissResult = vm::dismissPerformanceResult,
                        onBack = vm::exitSongPlay
                    )
                }
            }

            MuzykScreen.SETTINGS -> SettingsScreen(
                profiles = state.profiles,
                activeProfileId = state.activeProfileId,
                profilesDisabled = state.profilesDisabled,
                metronomeSettings = state.metronomeSettings,
                timingCalibration = state.timingCalibration,
                calibrationUi = state.calibrationUi,
                midiConnected = state.midiStatus.connected,
                themeCatalogView = state.themeCatalogView,
                selectedThemeId = state.selectedThemeId,
                remoteCatalogUrl = state.remoteCatalogUrl,
                isSyncingCatalog = state.isSyncingCatalog,
                syncStatusMessage = state.syncStatusMessage,
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
                githubUpdateRepo = state.githubUpdateRepo,
                appUpdateUi = state.appUpdateUi,
                onSelectProfile = { id -> vm.selectProfile(id, goToLevelsMap = false) },
                onAddProfile = vm::addProfile,
                onRenameProfile = vm::renameProfile,
                onToggleProfilesDisabled = vm::toggleProfilesDisabled,
                onUpdateMetronomeSettings = vm::updateMetronomeSettings,
                onUpdateTimingCalibration = vm::updateTimingCalibration,
                onResetTimingCalibration = vm::resetTimingCalibration,
                onStartCalibration = vm::startCalibrationSession,
                onCalibrationTap = vm::handleCalibrationInput,
                onApplyCalibration = vm::applyCalibrationResult,
                onCloseCalibration = vm::closeCalibrationSession,
                onSelectTheme = vm::selectTheme,
                onRemoteCatalogUrlChange = vm::updateRemoteCatalogUrl,
                onSyncCatalog = vm::syncRemoteCatalog,
                onGithubUpdateRepoChange = vm::updateGithubUpdateRepo,
                onCheckAndUpdateApp = vm::checkAndInstallAppUpdate,
                onInstallDownloadedUpdate = vm::installDownloadedUpdate,
                onOpenStats = vm::openStats,
                onBack = vm::navigateBack
            )

            MuzykScreen.STATS -> StatsScreen(
                stats = state.hiddenStats,
                onBack = vm::navigateBack
            )
        }
    }
}
