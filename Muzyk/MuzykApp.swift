import SwiftUI

@main
struct MuzykApp: App {
    @StateObject private var vm = MuzykViewModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            let palette = vm.currentPalette
            Group {
                switch vm.screen {
                case .profilePicker:
                    ProfilePickerView(
                        profiles: vm.profiles,
                        activeProfileId: vm.activeProfileId,
                        onSelectProfile: { profile in
                            vm.selectProfile(profile.id, goToLevelsMap: true)
                        },
                        onOpenSettings: { vm.openSettings() }
                    )

                case .levelsMap:
                    LevelsMapView(
                        levels: vm.levels,
                        extrasVaultUnlocked: vm.extrasVaultUnlocked,
                        extrasCount: vm.catalog.extras.count,
                        customSongsCount: vm.customSongs.count,
                        activeProfile: vm.activeProfile,
                        profilesEnabled: !vm.profilesDisabled,
                        audioState: vm.audioState,
                        bannerMessage: vm.bannerMessage,
                        onDismissBanner: { vm.dismissBanner() },
                        onSelectSong: { song, mode in vm.openSong(song, initialMode: mode) },
                        onTogglePlaySong: { song in vm.togglePreviewSong(song) },
                        onSeekSongMs: { song, ms in vm.seekPreviewSongMs(song, targetMs: ms) },
                        onOpenExtrasVault: { vm.openExtrasVault() },
                        onOpenCustomSongs: { vm.openCustomSongs() },
                        onOpenSettings: { vm.openSettings() },
                        onSwitchProfile: vm.profiles.count > 1 ? { vm.openProfilePicker() } : nil
                    )

                case .extrasVault:
                    ExtrasVaultView(
                        songs: vm.catalog.extras,
                        isUnlocked: vm.extrasVaultUnlocked,
                        progressBySongId: vm.progressBySongId,
                        audioState: vm.audioState,
                        onSelectSong: { song, mode in vm.openSong(song, initialMode: mode) },
                        onTogglePlaySong: { song in vm.togglePreviewSong(song) },
                        onSeekSongMs: { song, ms in vm.seekPreviewSongMs(song, targetMs: ms) },
                        onBack: { vm.navigateBack() }
                    )

                case .customSongs:
                    CustomSongsView(
                        songs: vm.customSongs,
                        progressBySongId: vm.progressBySongId,
                        audioState: vm.audioState,
                        isImporting: vm.isImportingCustom,
                        statusMessage: vm.customImportMessage,
                        onDismissStatus: { vm.dismissCustomImportMessage() },
                        onImportURLs: { urls in vm.importCustomSongURLs(urls) },
                        onDeleteSong: { song in vm.deleteCustomSong(song.id) },
                        onSelectSong: { song, mode in vm.openSong(song, initialMode: mode) },
                        onTogglePlaySong: { song in vm.togglePreviewSong(song) },
                        onSeekSongMs: { song, ms in vm.seekPreviewSongMs(song, targetMs: ms) },
                        onBack: { vm.navigateBack() }
                    )

                case .songPlay:
                    if let score = vm.activeScore {
                        SongPlayView(
                            score: score,
                            mode: vm.playMode,
                            hand: vm.selectedHand,
                            bpmScale: vm.bpmScale,
                            metronomeVolume: vm.songMetronomeVolume,
                            isPlaying: vm.isSessionPlaying,
                            countInBeat: vm.audioState.countInBeat,
                            currentBeatProvider: { vm.liveBeatNow() },
                            previewBeat: vm.previewBeat,
                            previewMeasureIndex: vm.previewMeasureIndex,
                            practiceMeasureIndex: vm.practiceMeasureIndex,
                            startMeasureIndex: vm.startMeasureIndex,
                            endMeasureIndex: vm.endMeasureIndex,
                            loopEnabled: vm.loopEnabled,
                            noteStates: vm.noteStates,
                            midiConnected: vm.midiStatus.connected,
                            midiDeviceName: vm.midiStatus.deviceName,
                            performanceResult: vm.performanceResult,
                            onModeChange: { vm.setPlayMode($0) },
                            onHandChange: { vm.setHandSelection($0) },
                            onStartStop: { vm.toggleStartStopSong() },
                            onRestart: { vm.restartSong() },
                            onScrubPreviewBeat: { vm.scrubPreviewBeat($0) },
                            onScrubPreviewMeasure: { vm.scrubPreviewMeasure($0) },
                            onSetLoopStartMeasure: { vm.setLoopStartMeasure($0) },
                            onSetLoopEndMeasure: { vm.setLoopEndMeasure($0) },
                            onSetLoopEnabled: { vm.setLoopEnabled($0) },
                            onResetFullRange: { vm.resetFullRange() },
                            onBpmScaleChange: { vm.setBpmScale($0) },
                            onResetBaseTempo: { vm.resetBaseTempo() },
                            onMetronomeVolumeChange: { vm.setSongMetronomeVolume($0) },
                            onDismissResult: { vm.dismissPerformanceResult() },
                            onBack: { vm.navigateBack() }
                        )
                    } else {
                        ProgressView()
                    }

                case .settings:
                    SettingsView(
                        profiles: vm.profiles,
                        activeProfileId: vm.activeProfileId,
                        profilesDisabled: vm.profilesDisabled,
                        metronomeSettings: vm.metronomeSettings,
                        timingCalibration: vm.timingCalibration,
                        calibrationUi: vm.calibrationUi,
                        midiConnected: vm.midiStatus.connected,
                        themeCatalogView: vm.themeCatalogView,
                        selectedThemeId: vm.selectedThemeId,
                        remoteCatalogUrl: vm.remoteCatalogUrl,
                        isSyncingCatalog: vm.isSyncingCatalog,
                        syncStatusMessage: vm.syncStatusMessage,
                        githubUpdateRepo: vm.githubUpdateRepo,
                        appUpdateUi: vm.appUpdateUi,
                        onSelectProfile: { vm.selectProfile($0) },
                        onAddProfile: { name, avatar in vm.addProfile(name: name, avatarIndex: avatar) },
                        onRenameProfile: { id, name in vm.renameProfile(profileId: id, newName: name) },
                        onToggleProfilesDisabled: { vm.toggleProfilesDisabled($0) },
                        onUpdateMetronomeSettings: { vm.updateMetronomeSettings($0) },
                        onUpdateTimingCalibration: { vm.updateTimingCalibration($0) },
                        onResetTimingCalibration: { vm.resetTimingCalibration() },
                        onStartCalibration: { vm.startCalibrationSession() },
                        onCalibrationTap: { vm.handleCalibrationInput() },
                        onApplyCalibration: { vm.applyCalibrationResult() },
                        onCloseCalibration: { vm.closeCalibrationSession() },
                        onSelectTheme: { vm.selectTheme($0) },
                        onRemoteCatalogUrlChange: { vm.updateRemoteCatalogUrl($0) },
                        onSyncCatalog: { vm.syncRemoteCatalog() },
                        onGithubUpdateRepoChange: { vm.updateGithubUpdateRepo($0) },
                        onCheckForUpdate: { vm.checkForAppUpdate() },
                        onOpenStats: { vm.openStats() },
                        onBack: { vm.navigateBack() }
                    )

                case .stats:
                    StatsView(
                        stats: vm.hiddenStats,
                        onBack: { vm.navigateBack() }
                    )
                }
            }
            .environment(\.muzykPalette, palette)
            .preferredColorScheme(palette.colorScheme)
            .onChange(of: scenePhase) { phase in
                if phase == .background {
                    vm.onAppBackgrounded()
                }
            }
        }
    }
}
