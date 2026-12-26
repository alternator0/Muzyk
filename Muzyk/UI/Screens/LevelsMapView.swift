import SwiftUI

struct LevelsMapView: View {
    @Environment(\.muzykPalette) private var palette

    let levels: [LevelComputedState]
    let extrasVaultUnlocked: Bool
    let extrasCount: Int
    let customSongsCount: Int
    let activeProfile: UserProfile?
    let profilesEnabled: Bool
    let audioState: AudioPlayerState
    let bannerMessage: String?
    let onDismissBanner: () -> Void
    let onSelectSong: (SongEntry, PlayMode) -> Void
    let onTogglePlaySong: (SongEntry) -> Void
    let onSeekSongMs: (SongEntry, Int64) -> Void
    let onOpenExtrasVault: () -> Void
    let onOpenCustomSongs: () -> Void
    let onOpenSettings: () -> Void
    let onSwitchProfile: (() -> Void)?

    var body: some View {
        VStack(spacing: 0) {
            // Top bar
            HStack(spacing: 8) {
                HStack(spacing: 8) {
                    Circle()
                        .fill(palette.primary.opacity(0.14))
                        .frame(width: 36, height: 36)
                        .overlay(
                            Image(systemName: "music.note")
                                .font(.system(size: 16, weight: .bold))
                                .foregroundColor(palette.primary)
                        )
                    Text("Muzyk")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onBackground)
                        .lineLimit(1)
                }

                Spacer()

                if profilesEnabled, let profile = activeProfile {
                    Button {
                        onSwitchProfile?()
                    } label: {
                        HStack(spacing: 5) {
                            Text(ProfileAvatars.avatar(for: profile.avatarIndex))
                                .font(.system(size: 15))
                            Text(profile.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(palette.onSurface)
                                .lineLimit(1)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(palette.primaryContainer.opacity(0.7)))
                        .overlay(Capsule().stroke(palette.primary.opacity(0.3), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                }

                Button(action: onOpenCustomSongs) {
                    Label(customSongsCount > 0 ? "Własne (\(customSongsCount))" : "Własne", systemImage: "folder")
                        .font(.subheadline.weight(.medium))
                        .lineLimit(1)
                }
                .buttonStyle(.bordered)

                Button(action: onOpenSettings) {
                    Label("Ustawienia", systemImage: "gearshape")
                        .font(.subheadline.weight(.medium))
                        .lineLimit(1)
                }
                .buttonStyle(.bordered)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)

            // Unlock banner ("Odblokowano nowy poziom!")
            if let banner = bannerMessage {
                HStack(spacing: 10) {
                    Image(systemName: "sparkles")
                        .foregroundColor(palette.primary)
                    Text(banner)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(palette.onSurface)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button(action: onDismissBanner) {
                        Image(systemName: "xmark")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(palette.onSurfaceVariant)
                            .padding(4)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(
                    RoundedRectangle(cornerRadius: 14)
                        .fill(palette.accent.opacity(0.22))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 14)
                        .stroke(palette.accent.opacity(0.65), lineWidth: 1)
                )
                .padding(.horizontal, 16)
                .padding(.bottom, 6)
                .transition(.move(edge: .top).combined(with: .opacity))
            }

            // Levels list + Extras Vault
            ScrollView {
                LazyVStack(spacing: 16) {
                    if levels.isEmpty {
                        Text("Brak poziomów w katalogu.")
                            .foregroundColor(palette.onSurfaceVariant)
                            .padding(.vertical, 32)
                    } else {
                        ForEach(levels) { levelState in
                            LevelSectionCardView(
                                levelState: levelState,
                                audioState: audioState,
                                onSelectSong: onSelectSong,
                                onTogglePlaySong: onTogglePlaySong,
                                onSeekSongMs: onSeekSongMs
                            )
                        }
                    }

                    // Extras Vault entry card
                    Button(action: onOpenExtrasVault) {
                        HStack(spacing: 12) {
                            Circle()
                                .fill(extrasVaultUnlocked ? palette.secondary.opacity(0.18) : palette.surfaceContainerHigh)
                                .frame(width: 44, height: 44)
                                .overlay(
                                    Image(systemName: extrasVaultUnlocked ? "music.note.list" : "lock.fill")
                                        .font(.system(size: 18, weight: .semibold))
                                        .foregroundColor(extrasVaultUnlocked ? palette.secondary : palette.onSurfaceVariant)
                                )

                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 8) {
                                    Text("Schowek Inne")
                                        .font(.headline.weight(.bold))
                                        .foregroundColor(palette.onSurface)
                                    if extrasVaultUnlocked {
                                        Label("Odblokowano", systemImage: "lock.open.fill")
                                            .font(.caption2.weight(.semibold))
                                            .foregroundColor(palette.secondary)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 2)
                                            .background(Capsule().fill(palette.secondary.opacity(0.18)))
                                    }
                                }
                                Text(extrasVaultUnlocked
                                     ? "Dodatkowe utwory do grania (\(extrasCount))"
                                     : "Odblokuje się na Poziomie 10 • Odsłuch dostępny już teraz (\(extrasCount))")
                                    .font(.caption)
                                    .foregroundColor(palette.onSurfaceVariant)
                                    .multilineTextAlignment(.leading)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .foregroundColor(palette.onSurfaceVariant)
                        }
                        .padding(16)
                        .background(
                            RoundedRectangle(cornerRadius: 20)
                                .fill(extrasVaultUnlocked ? palette.secondaryContainer.opacity(0.5) : palette.surface)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 20)
                                .stroke(extrasVaultUnlocked ? palette.secondary.opacity(0.5) : palette.outlineVariant, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.background.ignoresSafeArea())
    }
}

private struct LevelSectionCardView: View {
    @Environment(\.muzykPalette) private var palette
    let levelState: LevelComputedState
    let audioState: AudioPlayerState
    let onSelectSong: (SongEntry, PlayMode) -> Void
    let onTogglePlaySong: (SongEntry) -> Void
    let onSeekSongMs: (SongEntry, Int64) -> Void

    private let columns = [GridItem(.adaptive(minimum: 260, maximum: 460), spacing: 10)]

    var body: some View {
        let unlocked = levelState.unlocked
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Circle()
                    .fill(unlocked ? palette.primary : palette.surfaceContainerHigh)
                    .frame(width: 34, height: 34)
                    .overlay(
                        Text("\(levelState.levelDef.level)")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(unlocked ? palette.onPrimary : palette.onSurfaceVariant)
                    )

                Text(levelState.levelDef.title)
                    .font(.headline.weight(.bold))
                    .foregroundColor(unlocked ? palette.onSurface : palette.onSurfaceVariant)
                    .lineLimit(2)

                Spacer()

                if levelState.crown != .none {
                    CrownBadgeView(crown: levelState.crown)
                }

                if !unlocked {
                    Label("Zablokowany", systemImage: "lock.fill")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(palette.onSurfaceVariant)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 5)
                        .background(Capsule().fill(palette.surfaceContainerHigh))
                }

                Text("\(levelState.totalStars)/\(levelState.maxStars) ★")
                    .font(.caption.weight(.bold))
                    .foregroundColor(palette.onSurface)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Capsule().fill(palette.primaryContainer.opacity(0.65)))
            }

            LazyVGrid(columns: columns, spacing: 10) {
                ForEach(levelState.levelDef.songs) { song in
                    SongTileCardView(
                        song: song,
                        levelUnlocked: unlocked,
                        progress: levelState.songProgressMap[song.id],
                        audioState: audioState,
                        onSelect: { mode in onSelectSong(song, mode) },
                        onTogglePlay: { onTogglePlaySong(song) },
                        onSeekMs: { ms in onSeekSongMs(song, ms) }
                    )
                }
            }
        }
        .padding(16)
        .background(
            RoundedRectangle(cornerRadius: 20)
                .fill(palette.surface)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 20)
                .stroke(unlocked ? palette.outlineVariant : palette.outlineVariant.opacity(0.55), lineWidth: 1)
        )
    }
}

private struct CrownBadgeView: View {
    let crown: CrownType

    var body: some View {
        let isDiamond = crown == .diamond
        let tint = isDiamond ? Color(argbHex: 0x0284C7) : Color(argbHex: 0xB45309)
        let bg = isDiamond ? Color(argbHex: 0x0EA5E9, alpha: 0.18) : Color(argbHex: 0xEAB308, alpha: 0.22)
        Label(isDiamond ? "Diamentowa Korona" : "Złota Korona",
              systemImage: isDiamond ? "diamond.fill" : "trophy.fill")
            .font(.caption2.weight(.bold))
            .foregroundColor(tint)
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .background(Capsule().fill(bg))
            .overlay(Capsule().stroke(tint.opacity(0.45), lineWidth: 1))
    }
}

private struct SongTileCardView: View {
    @Environment(\.muzykPalette) private var palette
    let song: SongEntry
    let levelUnlocked: Boolean
    let progress: SongProgress?
    let audioState: AudioPlayerState
    let onSelect: (PlayMode) -> Void
    let onTogglePlay: () -> Void
    let onSeekMs: (Int64) -> Void

    var body: some View {
        let stars = progress?.stars ?? 0
        let isPerfect100 = progress?.isPerfect100 == true
        let isActive = audioState.activeSongId == song.id
        let isPlaying = isActive && audioState.isPlaying
        let posMs: Int64 = isActive ? audioState.positionMs : 0
        let durMs: Int64 = (isActive && audioState.durationMs > 0) ? audioState.durationMs : Int64(max(1, song.durationSec) * 1000)

        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(song.title)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(palette.onSurface)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)

                    if !song.composer.isEmpty {
                        Text(song.composer)
                            .font(.caption)
                            .foregroundColor(palette.onSurfaceVariant)
                            .lineLimit(1)
                    }

                    HStack(spacing: 4) {
                        Image(systemName: levelUnlocked ? "play.fill" : "lock.fill")
                            .font(.system(size: 10))
                            .foregroundColor(levelUnlocked ? palette.primary : palette.onSurfaceVariant)
                        Text(song.formattedDuration())
                            .font(.caption.weight(.medium))
                            .foregroundColor(palette.onSurfaceVariant)
                            .monospacedDigit()
                    }
                }
                .opacity(levelUnlocked ? 1.0 : 0.72)

                Spacer(minLength: 4)

                VStack(spacing: 4) {
                    HStack(spacing: 2) {
                        ForEach(1...3, id: \.self) { i in
                            Image(systemName: i <= stars ? "star.fill" : "star")
                                .font(.system(size: 13))
                                .foregroundColor(i <= stars ? palette.accent : palette.outline)
                        }
                    }

                    if isPerfect100 {
                        Text("100%")
                            .font(.caption2.weight(.heavy))
                            .foregroundColor(palette.onAccent)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(Capsule().fill(palette.accent))
                    }
                }
            }

            if levelUnlocked {
                HStack(spacing: 8) {
                    Button("Trening") { onSelect(.practice) }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        .frame(maxWidth: .infinity)

                    Button("Normalny") { onSelect(.normal) }
                        .buttonStyle(.borderedProminent)
                        .tint(palette.primary)
                        .controlSize(.small)
                        .frame(maxWidth: .infinity)
                }
            }

            Divider()

            // Odtwarzacz on EVERY song tile, including locked levels!
            MiniAudioPlayerView(
                isPlaying: isPlaying,
                positionMs: posMs,
                durationMs: durMs,
                onTogglePlay: onTogglePlay,
                onSeekMs: onSeekMs,
                compact: true,
                label: "Odtwarzacz"
            )
        }
        .padding(12)
        .background(
            RoundedRectangle(cornerRadius: 16)
                .fill(levelUnlocked ? palette.surfaceContainerLow : palette.surfaceContainerHigh.opacity(0.45))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(palette.outlineVariant.opacity(levelUnlocked ? 1.0 : 0.55), lineWidth: 1)
        )
        .contentShape(RoundedRectangle(cornerRadius: 16))
        .onTapGesture {
            if levelUnlocked {
                onSelect(.practice)
            }
        }
    }
}
