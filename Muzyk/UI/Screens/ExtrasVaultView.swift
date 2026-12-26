import SwiftUI

struct ExtrasVaultView: View {
    @Environment(\.muzykPalette) private var palette
    let songs: [SongEntry]
    let isUnlocked: Bool
    let progressBySongId: [String: SongProgress]
    let audioState: AudioPlayerState
    let onSelectSong: (SongEntry, PlayMode) -> Void
    let onTogglePlaySong: (SongEntry) -> Void
    let onSeekSongMs: (SongEntry, Int64) -> Void
    let onBack: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            HStack {
                HStack(spacing: 10) {
                    Button(action: onBack) {
                        Label("Wróć", systemImage: "chevron.left")
                    }
                    .buttonStyle(.bordered)

                    Text("Schowek Inne")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onBackground)
                        .lineLimit(1)
                }

                Spacer()

                Label(isUnlocked ? "Odblokowano" : "Zablokowany",
                      systemImage: isUnlocked ? "lock.open.fill" : "lock.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(isUnlocked ? palette.secondary : palette.onSurfaceVariant)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Capsule().fill(isUnlocked ? palette.secondary.opacity(0.16) : palette.surfaceContainerHigh))
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)

            if !isUnlocked {
                HStack(spacing: 10) {
                    Image(systemName: "info.circle.fill")
                        .foregroundColor(palette.primary)
                    Text("Schowek Inne odblokuje się na Poziomie 10. Możesz już posłuchać utworów w Odtwarzaczu!")
                        .font(.subheadline)
                        .foregroundColor(palette.onSurface)
                    Spacer()
                }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(palette.primaryContainer.opacity(0.6)))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.primary.opacity(0.25), lineWidth: 1))
                .padding(.horizontal, 16)
            }

            if songs.isEmpty {
                Spacer()
                Text("Brak utworów w Schowku Inne.")
                    .foregroundColor(palette.onSurfaceVariant)
                Spacer()
            } else {
                ScrollView {
                    LazyVStack(spacing: 12) {
                        ForEach(songs) { song in
                            let prog = progressBySongId[song.id]
                            let stars = prog?.stars ?? 0
                            let isPerfect100 = prog?.isPerfect100 == true
                            let isActive = audioState.activeSongId == song.id
                            let isPlaying = isActive && audioState.isPlaying
                            let posMs: Int64 = isActive ? audioState.positionMs : 0
                            let durMs: Int64 = (isActive && audioState.durationMs > 0) ? audioState.durationMs : Int64(max(1, song.durationSec) * 1000)

                            VStack(alignment: .leading, spacing: 10) {
                                HStack(alignment: .center, spacing: 12) {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(song.title)
                                            .font(.headline.weight(.semibold))
                                            .foregroundColor(palette.onSurface)
                                            .lineLimit(2)
                                        let meta = song.composer.isEmpty
                                            ? song.formattedDuration()
                                            : "\(song.composer) • \(song.formattedDuration())"
                                        Text(meta)
                                            .font(.caption)
                                            .foregroundColor(palette.onSurfaceVariant)
                                    }
                                    .opacity(isUnlocked ? 1.0 : 0.82)

                                    Spacer()

                                    if isUnlocked {
                                        VStack(alignment: .trailing, spacing: 4) {
                                            HStack(spacing: 2) {
                                                ForEach(1...3, id: \.self) { i in
                                                    Image(systemName: i <= stars ? "star.fill" : "star")
                                                        .font(.system(size: 14))
                                                        .foregroundColor(i <= stars ? palette.accent : palette.outline)
                                                }
                                            }
                                            if isPerfect100 {
                                                Text("100%")
                                                    .font(.caption2.weight(.heavy))
                                                    .foregroundColor(palette.onAccent)
                                                    .padding(.horizontal, 8)
                                                    .padding(.vertical, 2)
                                                    .background(Capsule().fill(palette.accent))
                                            }
                                        }
                                    } else {
                                        Label("Od Poziomu 10", systemImage: "lock.fill")
                                            .font(.caption2.weight(.medium))
                                            .foregroundColor(palette.onSurfaceVariant)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .background(Capsule().fill(palette.surfaceContainerHigh))
                                    }
                                }

                                if isUnlocked {
                                    HStack(spacing: 8) {
                                        Button("Trening") { onSelectSong(song, .practice) }
                                            .buttonStyle(.bordered)
                                            .frame(maxWidth: .infinity)
                                        Button {
                                            onSelectSong(song, .normal)
                                        } label: {
                                            Label("Normalny", systemImage: "play.fill")
                                                .frame(maxWidth: .infinity)
                                        }
                                        .buttonStyle(.borderedProminent)
                                        .tint(palette.primary)
                                    }
                                }

                                Divider()

                                MiniAudioPlayerView(
                                    isPlaying: isPlaying,
                                    positionMs: posMs,
                                    durationMs: durMs,
                                    onTogglePlay: { onTogglePlaySong(song) },
                                    onSeekMs: { ms in onSeekSongMs(song, ms) },
                                    compact: true,
                                    label: "Odtwarzacz"
                                )
                            }
                            .padding(14)
                            .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface))
                            .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.outlineVariant, lineWidth: 1))
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.background.ignoresSafeArea())
    }
}
