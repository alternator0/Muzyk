package pl.muzyk.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import pl.muzyk.app.data.AppUpdateManager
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
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private fun pickMusicXmlFiles(): List<File> {
    val chooser = JFileChooser().apply {
        dialogTitle = "Wybierz pliki MusicXML (.musicxml, .xml, .mxl)"
        isMultiSelectionEnabled = true
        fileFilter = FileNameExtensionFilter("Pliki MusicXML (*.musicxml, *.xml, *.mxl)", "musicxml", "xml", "mxl")
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFiles?.toList().orEmpty()
    } else {
        emptyList()
    }
}

private fun loadAppIcon() = runCatching {
    val stream = MuzykViewModel::class.java.getResourceAsStream("/icon.png") ?: return@runCatching null
    stream.use { ImageIO.read(it) }?.toPainter()
}.getOrNull()

fun main() = application {
    val vm = remember { MuzykViewModel() }
    val state by vm.uiState.collectAsState()
    val appIcon = remember { loadAppIcon() }

    Window(
        onCloseRequest = {
            vm.close()
            exitApplication()
        },
        title = "Muzyk",
        icon = appIcon,
        state = rememberWindowState(width = 1200.dp, height = 780.dp),
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                if (state.screen != MuzykScreen.LEVELS_MAP) {
                    vm.navigateBack()
                    true
                } else false
            } else false
        }
    ) {
        MuzykTheme(themeId = state.selectedThemeId) {
            when (state.screen) {
                MuzykScreen.PROFILE_PICKER -> ProfilePickerScreen(
                    profiles = state.profiles,
                    activeProfileId = state.activeProfileId,
                    onSelectProfile = { profile -> vm.selectProfile(profile.id, goToLevelsMap = true) },
                    onOpenSettings = { vm.openSettings() }
                )

                MuzykScreen.LEVELS_MAP -> LevelsMapScreen(
                    levels = state.levels,
                    extrasVaultUnlocked = state.extrasVaultUnlocked,
                    extrasCount = state.catalog.extras.size,
                    customSongsCount = state.customSongs.count(),
                    activeProfile = state.activeProfile,
                    profilesEnabled = !state.profilesDisabled,
                    audioState = state.audioState,
                    bannerMessage = state.bannerMessage,
                    onDismissBanner = { vm.dismissBanner() },
                    onSelectSong = { song, mode -> vm.openSong(song, mode) },
                    onTogglePlaySong = { song -> vm.togglePreviewSong(song) },
                    onSeekSongMs = { song, ms -> vm.seekPreviewSongMs(song, ms) },
                    onOpenExtrasVault = { vm.openExtrasVault() },
                    onOpenCustomSongs = { vm.openCustomSongs() },
                    onOpenSettings = { vm.openSettings() },
                    onSwitchProfile = if (state.profiles.size > 1) ({ vm.openProfilePicker() }) else null
                )

                MuzykScreen.EXTRAS_VAULT -> ExtrasVaultScreen(
                    songs = state.catalog.extras,
                    isUnlocked = state.extrasVaultUnlocked,
                    progressBySongId = state.progressBySongId,
                    audioState = state.audioState,
                    onSelectSong = { song, mode -> vm.openSong(song, mode) },
                    onTogglePlaySong = { song -> vm.togglePreviewSong(song) },
                    onSeekSongMs = { song, ms -> vm.seekPreviewSongMs(song, ms) },
                    onBack = { vm.navigateBack() }
                )

                MuzykScreen.CUSTOM_SONGS -> CustomSongsScreen(
                    songs = state.customSongs,
                    progressBySongId = state.progressBySongId,
                    audioState = state.audioState,
                    isImporting = state.isImportingCustom,
                    statusMessage = state.customImportMessage,
                    onDismissStatus = { vm.dismissCustomImportMessage() },
                    onAddFiles = {
                        val chosen = pickMusicXmlFiles()
                        if (chosen.isNotEmpty()) vm.importCustomSongFiles(chosen)
                    },
                    onDeleteSong = { song -> vm.deleteCustomSong(song.id) },
                    onSelectSong = { song, mode -> vm.openSong(song, mode) },
                    onTogglePlaySong = { song -> vm.togglePreviewSong(song) },
                    onSeekSongMs = { song, ms -> vm.seekPreviewSongMs(song, ms) },
                    onBack = { vm.navigateBack() }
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
                            currentBeatProvider = { vm.liveBeatNow() },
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
                            onModeChange = { vm.setPlayMode(it) },
                            onHandChange = { vm.setHandSelection(it) },
                            onStartStop = { vm.toggleStartStopSong() },
                            onRestart = { vm.restartSong() },
                            onScrubPreviewBeat = { vm.scrubPreviewBeat(it) },
                            onScrubPreviewMeasure = { vm.scrubPreviewMeasure(it) },
                            onSetLoopStartMeasure = { vm.setLoopStartMeasure(it) },
                            onSetLoopEndMeasure = { vm.setLoopEndMeasure(it) },
                            onSetLoopEnabled = { vm.setLoopEnabled(it) },
                            onResetFullRange = { vm.resetFullRange() },
                            onBpmScaleChange = { vm.setBpmScale(it) },
                            onResetBaseTempo = { vm.resetBaseTempo() },
                            onMetronomeVolumeChange = { vm.setSongMetronomeVolume(it) },
                            onDismissResult = { vm.dismissPerformanceResult() },
                            onBack = { vm.navigateBack() }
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
                    appVersionName = AppUpdateManager.APP_VERSION_NAME,
                    appVersionCode = AppUpdateManager.APP_VERSION_CODE,
                    githubUpdateRepo = state.githubUpdateRepo,
                    appUpdateUi = state.appUpdateUi,
                    onSelectProfile = { vm.selectProfile(it) },
                    onAddProfile = { name, avatar -> vm.addProfile(name, avatar) },
                    onRenameProfile = { id, name -> vm.renameProfile(id, name) },
                    onToggleProfilesDisabled = { vm.toggleProfilesDisabled(it) },
                    onUpdateMetronomeSettings = { vm.updateMetronomeSettings(it) },
                    onUpdateTimingCalibration = { vm.updateTimingCalibration(it) },
                    onResetTimingCalibration = { vm.resetTimingCalibration() },
                    onStartCalibration = { vm.startCalibrationSession() },
                    onCalibrationTap = { vm.handleCalibrationInput() },
                    onApplyCalibration = { vm.applyCalibrationResult() },
                    onCloseCalibration = { vm.closeCalibrationSession() },
                    onSelectTheme = { vm.selectTheme(it) },
                    onRemoteCatalogUrlChange = { vm.updateRemoteCatalogUrl(it) },
                    onSyncCatalog = { vm.syncRemoteCatalog() },
                    onGithubUpdateRepoChange = { vm.updateGithubUpdateRepo(it) },
                    onCheckAndUpdateApp = { vm.checkAppUpdate() },
                    onOpenReleasePage = { vm.openReleasePage(it) },
                    onOpenStats = { vm.openStats() },
                    onBack = { vm.navigateBack() }
                )

                MuzykScreen.STATS -> StatsScreen(
                    stats = state.hiddenStats,
                    onBack = { vm.navigateBack() }
                )
            }
        }
    }
}
