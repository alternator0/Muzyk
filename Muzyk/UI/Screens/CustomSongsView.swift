import SwiftUI
import UniformTypeIdentifiers

struct CustomSongsView: View {
    @Environment(\.muzykPalette) private var palette
    let songs: [SongEntry]
    let progressBySongId: [String: SongProgress]
    let audioState: AudioPlayerState
    let isImporting: Bool
    let statusMessage: String?
    let onDismissStatus: () -> Void
    let onImportURLs: ([URL]) -> Void
    let onDeleteSong: (SongEntry) -> Void
    let onSelectSong: (SongEntry, PlayMode) -> Void
    let onTogglePlaySong: (SongEntry) -> Void
    let onSeekSongMs: (SongEntry, Int64) -> Void
    let onBack: () -> Void

    @State private var showFileImporter = false
    @State private var pendingDelete: SongEntry? = nil

    private var allowedContentTypes: [UTType] {
        var types: [UTType] = [.xml, .data]
        if let mxml = UTType(filenameExtension: "musicxml") { types.insert(mxml, at: 0) }
        if let mxl = UTType(filenameExtension: "mxl") { types.insert(mxl, at: 1) }
        return types
    }

    var body: some View {
        VStack(spacing: 12) {
            HStack(spacing: 10) {
                Button(action: onBack) {
                    Label("Wróć", systemImage: "chevron.left")
                }
                .buttonStyle(.bordered)

                Text("Własne")
                    .font(.title2.weight(.bold))
                    .foregroundColor(palette.onBackground)

                if !songs.isEmpty {
                    Text("\(songs.count)")
                        .font(.caption.weight(.bold))
                        .foregroundColor(palette.primary)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(palette.primary.opacity(0.14)))
                }

                Spacer()

                Button {
                    showFileImporter = true
                } label: {
                    if isImporting {
                        HStack(spacing: 6) {
                            ProgressView().controlSize(.small)
                            Text("Import...")
                        }
                    } else {
                        Label("Dodaj", systemImage: "plus")
                    }
                }
                .buttonStyle(.borderedProminent)
                .tint(palette.primary)
                .disabled(isImporting)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)

            if let msg = statusMessage {
                HStack(spacing: 8) {
                    Text(msg)
                        .font(.subheadline)
                        .foregroundColor(palette.onSurface)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button(action: onDismissStatus) {
                        Image(systemName: "xmark")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(palette.onSurfaceVariant)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 14).fill(palette.primaryContainer.opacity(0.6)))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.primary.opacity(0.3), lineWidth: 1))
                .padding(.horizontal, 16)
            }

            if songs.isEmpty {
                Spacer()
                VStack(spacing: 12) {
                    RoundedRectangle(cornerRadius: 16)
                        .fill(palette.primary.opacity(0.12))
                        .frame(width: 64, height: 64)
                        .overlay(
                            Image(systemName: "folder")
                                .font(.system(size: 30))
                                .foregroundColor(palette.primary)
                        )
                    Text("Brak własnych utworów")
                        .font(.title3.weight(.bold))
                        .foregroundColor(palette.onSurface)
                    Text("Dodaj pliki nutowe .musicxml, .xml lub .mxl z aplikacji Pliki. Utwory zapisują się lokalnie i działają w pełni offline — możesz je odsłuchiwać i grać w trybie Normalnym oraz Treningu.")
                        .font(.subheadline)
                        .foregroundColor(palette.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                    Button {
                        showFileImporter = true
                    } label: {
                        Label("Dodaj plik MusicXML", systemImage: "plus")
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(palette.primary)
                    .disabled(isImporting)
                }
                .padding(28)
                .background(RoundedRectangle(cornerRadius: 20).fill(palette.surface))
                .overlay(RoundedRectangle(cornerRadius: 20).stroke(palette.outlineVariant, lineWidth: 1))
                .padding(.horizontal, 20)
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
                                HStack(alignment: .top, spacing: 8) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(song.title)
                                            .font(.headline.weight(.semibold))
                                            .foregroundColor(palette.onSurface)
                                            .lineLimit(2)
                                        if !song.composer.isEmpty {
                                            Text(song.composer)
                                                .font(.caption)
                                                .foregroundColor(palette.onSurfaceVariant)
                                        }
                                        Text("\(song.formattedDuration()) • \(song.defaultBpm) BPM")
                                            .font(.caption)
                                            .foregroundColor(palette.onSurfaceVariant)
                                    }

                                    Spacer()

                                    if stars > 0 || isPerfect100 {
                                        VStack(alignment: .trailing, spacing: 4) {
                                            HStack(spacing: 2) {
                                                ForEach(1...3, id: \.self) { i in
                                                    Image(systemName: i <= stars ? "star.fill" : "star")
                                                        .font(.system(size: 13))
                                                        .foregroundColor(i <= stars ? Color(argbHex: 0xF59E0B) : palette.outline)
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
                                    }

                                    Button(role: .destructive) {
                                        pendingDelete = song
                                    } label: {
                                        Image(systemName: "trash")
                                            .foregroundColor(palette.onSurfaceVariant)
                                            .padding(6)
                                    }
                                    .buttonStyle(.plain)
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
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: allowedContentTypes,
            allowsMultipleSelection: true
        ) { result in
            if case .success(let urls) = result {
                onImportURLs(urls)
            }
        }
        .alert("Usuń utwór?", isPresented: Binding(
            get: { pendingDelete != nil },
            set: { if !$0 { pendingDelete = nil } }
        )) {
            Button("Anuluj", role: .cancel) { pendingDelete = nil }
            Button("Usuń", role: .destructive) {
                if let s = pendingDelete {
                    onDeleteSong(s)
                }
                pendingDelete = nil
            }
        } message: {
            Text("Czy na pewno chcesz usunąć „\(pendingDelete?.title ?? "")” z folderu Własne?")
        }
    }
}
