import SwiftUI

struct SettingsView: View {
    @Environment(\.muzykPalette) private var palette
    @Environment(\.openURL) private var openURL

    let profiles: [UserProfile]
    let activeProfileId: Int64
    let profilesDisabled: Bool
    let metronomeSettings: MetronomeSettings
    let timingCalibration: TimingCalibrationSettings
    let calibrationUi: CalibrationUiState
    let midiConnected: Bool
    let themeCatalogView: ThemeCatalogView
    let selectedThemeId: String
    let remoteCatalogUrl: String
    let isSyncingCatalog: Bool
    let syncStatusMessage: String?
    let githubUpdateRepo: String
    let appUpdateUi: AppUpdateUiState

    let onSelectProfile: (Int64) -> Void
    let onAddProfile: (String, Int) -> Void
    let onRenameProfile: (Int64, String) -> Void
    let onToggleProfilesDisabled: (Bool) -> Void
    let onUpdateMetronomeSettings: (MetronomeSettings) -> Void
    let onUpdateTimingCalibration: (TimingCalibrationSettings) -> Void
    let onResetTimingCalibration: () -> Void
    let onStartCalibration: () -> Void
    let onCalibrationTap: () -> Void
    let onApplyCalibration: () -> Void
    let onCloseCalibration: () -> Void
    let onSelectTheme: (String) -> Void
    let onRemoteCatalogUrlChange: (String) -> Void
    let onSyncCatalog: () -> Void
    let onGithubUpdateRepoChange: (String) -> Void
    let onCheckForUpdate: () -> Void
    let onOpenStats: () -> Void
    let onBack: () -> Void

    @State private var showAddProfileSheet = false
    @State private var newProfileName = ""
    @State private var newProfileAvatar = 0
    @State private var profileToRename: UserProfile? = nil
    @State private var renameText = ""

    var body: some View {
        ZStack {
            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    Button(action: onBack) {
                        Label("Wróć", systemImage: "chevron.left")
                    }
                    .buttonStyle(.bordered)

                    Text("Ustawienia")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onSurface)

                    Spacer()
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(palette.surfaceContainerLow)

                ScrollView {
                    VStack(spacing: 16) {
                        // 1. Profiles
                        sectionCard(title: "Profile graczy", icon: "person.2") {
                            Toggle(isOn: Binding(
                                get: { profilesDisabled },
                                set: { onToggleProfilesDisabled($0) }
                            )) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Wyłącz profile")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(palette.onSurface)
                                    Text("Ukrywa wybór profilu przy starcie. Postępy wszystkich profili są bezpiecznie zachowane i nigdy nie są usuwane.")
                                        .font(.caption)
                                        .foregroundColor(palette.onSurfaceVariant)
                                }
                            }
                            .tint(palette.primary)

                            Divider()

                            ForEach(profiles) { profile in
                                let isActive = profile.id == activeProfileId
                                HStack(spacing: 12) {
                                    Text(ProfileAvatars.avatar(for: profile.avatarIndex))
                                        .font(.system(size: 24))
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(profile.name)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundColor(palette.onSurface)
                                        if isActive {
                                            Text("Aktywny profil")
                                                .font(.caption2)
                                                .foregroundColor(palette.primary)
                                        }
                                    }
                                    Spacer()
                                    if isActive {
                                        Image(systemName: "checkmark")
                                            .foregroundColor(palette.primary)
                                    } else {
                                        Button("Przełącz") { onSelectProfile(profile.id) }
                                            .font(.caption.weight(.medium))
                                    }
                                    Button {
                                        renameText = profile.name
                                        profileToRename = profile
                                    } label: {
                                        Image(systemName: "pencil")
                                            .foregroundColor(palette.onSurfaceVariant)
                                    }
                                    .buttonStyle(.plain)
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 10)
                                .background(
                                    RoundedRectangle(cornerRadius: 12)
                                        .fill(isActive ? palette.primaryContainer.opacity(0.55) : palette.surfaceContainerLow)
                                )
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12)
                                        .stroke(isActive ? palette.primary : palette.outlineVariant, lineWidth: isActive ? 1.5 : 1)
                                )
                                .contentShape(RoundedRectangle(cornerRadius: 12))
                                .onTapGesture { onSelectProfile(profile.id) }
                            }

                            HStack {
                                Spacer()
                                Button {
                                    newProfileName = ""
                                    newProfileAvatar = profiles.count % ProfileAvatars.avatars.count
                                    showAddProfileSheet = true
                                } label: {
                                    Label("Dodaj profil", systemImage: "plus")
                                }
                                .buttonStyle(.bordered)
                            }
                        }

                        // 2. Metronome & 4-beat Count-In
                        sectionCard(title: "Metronom i wejście 4 uderzeń", icon: "metronome") {
                            let defPct = Int((metronomeSettings.defaultVolume * 100).rounded())
                            Text("Domyślna głośność metronomu w grze: \(defPct)%")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            Slider(
                                value: Binding(
                                    get: { Double(metronomeSettings.defaultVolume) },
                                    set: { v in
                                        var copy = metronomeSettings
                                        copy.defaultVolume = Float(v)
                                        onUpdateMetronomeSettings(copy)
                                    }
                                ),
                                in: 0...1
                            )
                            .tint(palette.primary)

                            Text("Wejście 4 uderzeń zawsze jest słyszalne w trybie normalnym (tryb treningu startuje od razu).")
                                .font(.caption)
                                .foregroundColor(palette.onSurfaceVariant)

                            let cntPct = Int((metronomeSettings.countInVolume * 100).rounded())
                            Text("Głośność wejścia 4 uderzeń: \(cntPct)%")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            Slider(
                                value: Binding(
                                    get: { Double(metronomeSettings.countInVolume) },
                                    set: { v in
                                        var copy = metronomeSettings
                                        copy.countInVolume = Float(v)
                                        onUpdateMetronomeSettings(copy)
                                    }
                                ),
                                in: 0.25...1
                            )
                            .tint(palette.primary)

                            Text("Brzmienie kliknięcia")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            let styles: [(Int, String)] = [(0, "Klasyczny drewniany"), (1, "Delikatny"), (2, "Wyraźny dzwonek")]
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(styles, id: \.0) { styleId, label in
                                        let selected = metronomeSettings.clickStyle == styleId
                                        Button(label) {
                                            var copy = metronomeSettings
                                            copy.clickStyle = styleId
                                            onUpdateMetronomeSettings(copy)
                                        }
                                        .font(.caption.weight(selected ? .bold : .regular))
                                        .foregroundColor(selected ? palette.onPrimary : palette.onSurface)
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 7)
                                        .background(Capsule().fill(selected ? palette.primary : palette.surfaceContainerHigh))
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }

                        // 3. Timing Calibration
                        sectionCard(title: "Kalibracja opóźnienia i timingu", icon: "slider.horizontal.3") {
                            let medianNote = timingCalibration.lastMeasuredMedianMs > 0
                                ? " • Ostatni test: mediana \(timingCalibration.lastMeasuredMedianMs) ms"
                                : ""
                            Text("Okno trafienia: −\(timingCalibration.effectiveEarlyWindowMs) ms przed nutą / +\(timingCalibration.effectiveLateWindowMs) ms po nucie\(medianNote)")
                                .font(.caption)
                                .foregroundColor(palette.onSurfaceVariant)

                            Button("Kalibruj opóźnienie (5 prób na zielone tło)", action: onStartCalibration)
                                .buttonStyle(.borderedProminent)
                                .tint(palette.primary)
                                .frame(maxWidth: .infinity)

                            Text("Tolerancja błędu: ±\(timingCalibration.hitToleranceMs) ms (+\(timingCalibration.earlyBonusMs) ms przed nutą)")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            Slider(
                                value: Binding(
                                    get: { Double(timingCalibration.hitToleranceMs) },
                                    set: { v in
                                        var copy = timingCalibration
                                        copy.hitToleranceMs = Int((v / 10.0).rounded()) * 10
                                        onUpdateTimingCalibration(copy)
                                    }
                                ),
                                in: 180...400
                            )
                            .tint(palette.primary)

                            let offVal = timingCalibration.timingOffsetMs
                            let offLabel = offVal > 0 ? "+\(offVal)" : "\(offVal)"
                            Text("Przesunięcie oceny: \(offLabel) ms")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            Slider(
                                value: Binding(
                                    get: { Double(timingCalibration.timingOffsetMs) },
                                    set: { v in
                                        var copy = timingCalibration
                                        copy.timingOffsetMs = Int((v / 10.0).rounded()) * 10
                                        onUpdateTimingCalibration(copy)
                                    }
                                ),
                                in: -200...200
                            )
                            .tint(palette.primary)

                            Text("W prawo (+): gdy czujesz, że musisz opóźniać grę • W lewo (−): gdy zalicza za późno")
                                .font(.caption)
                                .foregroundColor(palette.onSurfaceVariant)

                            Button("Przywróć domyślne", action: onResetTimingCalibration)
                                .buttonStyle(.bordered)
                        }

                        // 4. Mystery Themes (NEVER expose total theme count!)
                        sectionCard(title: "Tajemnicze Motywy", icon: "paintpalette") {
                            Text("Zdobywaj gwiazdki w utworach, aby odkrywać nowe motywy kolorystyczne.")
                                .font(.caption)
                                .foregroundColor(palette.onSurfaceVariant)

                            let cols = [GridItem(.adaptive(minimum: 150, maximum: 260), spacing: 10)]
                            LazyVGrid(columns: cols, spacing: 10) {
                                ForEach(themeCatalogView.unlockedThemes) { theme in
                                    let isSelected = theme.id == selectedThemeId
                                    Button {
                                        onSelectTheme(theme.id)
                                    } label: {
                                        VStack(alignment: .leading, spacing: 6) {
                                            HStack(spacing: 4) {
                                                Circle().fill(Color(argbHex: theme.primaryHex)).frame(width: 14, height: 14)
                                                Circle().fill(Color(argbHex: theme.secondaryHex)).frame(width: 14, height: 14)
                                                Circle().fill(Color(argbHex: theme.accentHex)).frame(width: 14, height: 14)
                                                Spacer()
                                                if isSelected {
                                                    Image(systemName: "checkmark.circle.fill")
                                                        .foregroundColor(palette.primary)
                                                }
                                            }
                                            Text(theme.namePl)
                                                .font(.caption.weight(.bold))
                                                .foregroundColor(palette.onSurface)
                                                .lineLimit(1)
                                            Text(theme.subtitlePl)
                                                .font(.caption2)
                                                .foregroundColor(palette.onSurfaceVariant)
                                                .lineLimit(2)
                                                .multilineTextAlignment(.leading)
                                        }
                                        .padding(10)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .background(RoundedRectangle(cornerRadius: 12).fill(isSelected ? palette.primaryContainer.opacity(0.6) : palette.surfaceContainerLow))
                                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(isSelected ? palette.primary : palette.outlineVariant, lineWidth: isSelected ? 1.5 : 1))
                                    }
                                    .buttonStyle(.plain)
                                }

                                if let hint = MuzykThemeCatalog.mysteryNextThemeHintPl(themeCatalogView) {
                                    VStack(alignment: .leading, spacing: 6) {
                                        Image(systemName: "lock.fill")
                                            .foregroundColor(palette.onSurfaceVariant)
                                        Text(hint)
                                            .font(.caption.weight(.semibold))
                                            .foregroundColor(palette.onSurfaceVariant)
                                            .multilineTextAlignment(.leading)
                                    }
                                    .padding(10)
                                    .frame(maxWidth: .infinity, minHeight: 74, alignment: .leading)
                                    .background(RoundedRectangle(cornerRadius: 12).fill(palette.surfaceContainerHigh.opacity(0.7)))
                                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.outlineVariant, style: StrokeStyle(lineWidth: 1, dash: [5, 4])))
                                }
                            }
                        }

                        // 5. GitHub Catalog Sync
                        sectionCard(title: "Nowe utwory (GitHub)", icon: "icloud.and.arrow.down") {
                            TextField("Adres katalogu (URL)", text: Binding(
                                get: { remoteCatalogUrl },
                                set: { onRemoteCatalogUrlChange($0) }
                            ))
                            .textFieldStyle(.roundedBorder)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)

                            Button(action: onSyncCatalog) {
                                if isSyncingCatalog {
                                    HStack(spacing: 8) {
                                        ProgressView().controlSize(.small)
                                        Text("Sprawdzanie...")
                                    }
                                } else {
                                    Text("Sprawdź nowe utwory (GitHub)")
                                }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(palette.primary)
                            .disabled(isSyncingCatalog)

                            if let msg = syncStatusMessage, !msg.isEmpty {
                                Text(msg)
                                    .font(.caption)
                                    .foregroundColor(palette.onSurfaceVariant)
                            }
                        }

                        // 6. Manual GitHub Releases Check (.ipa)
                        sectionCard(title: "Aktualizacja aplikacji (GitHub)", icon: "arrow.down.circle") {
                            Text("Zainstalowana wersja: v\(AppUpdateChecker.currentVersionName) (build \(AppUpdateChecker.currentBuildNumber))")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(palette.onSurface)
                            Text("Aktualizacje są sprawdzane wyłącznie ręcznie po kliknięciu przycisku (bez powiadomień). Plik .ipa zainstalujesz przez SideStore, AltStore lub Sideloadly.")
                                .font(.caption)
                                .foregroundColor(palette.onSurfaceVariant)

                            TextField("Repozytorium GitHub (np. user/Muzyk)", text: Binding(
                                get: { githubUpdateRepo },
                                set: { onGithubUpdateRepoChange($0) }
                            ))
                            .textFieldStyle(.roundedBorder)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)

                            HStack(spacing: 10) {
                                Button(action: onCheckForUpdate) {
                                    if appUpdateUi.phase == .checking {
                                        HStack(spacing: 6) {
                                            ProgressView().controlSize(.small)
                                            Text("Sprawdzanie...")
                                        }
                                    } else {
                                        Text("Sprawdź aktualizację")
                                    }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(palette.primary)
                                .disabled(appUpdateUi.phase == .checking)

                                if appUpdateUi.phase == .updateAvailable,
                                   let urlStr = appUpdateUi.releasePageUrl,
                                   let url = URL(string: urlStr) {
                                    Button("Otwórz wydanie") {
                                        openURL(url)
                                    }
                                    .buttonStyle(.bordered)
                                }
                            }

                            if let msg = appUpdateUi.statusMessage, !msg.isEmpty {
                                Text(msg)
                                    .font(.caption)
                                    .foregroundColor(appUpdateUi.phase == .error ? .red : palette.onSurfaceVariant)
                            }
                        }

                        // 7. Subtle / hidden entry at the bottom: "Statystyki gry"
                        Button(action: onOpenStats) {
                            HStack {
                                Label("Statystyki gry", systemImage: "chart.bar")
                                    .font(.subheadline)
                                    .foregroundColor(palette.onSurfaceVariant)
                                Spacer()
                                Text("Otwórz")
                                    .font(.caption.weight(.medium))
                                    .foregroundColor(palette.onSurfaceVariant)
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 12)
                            .background(RoundedRectangle(cornerRadius: 12).fill(palette.surfaceContainerLow.opacity(0.7)))
                        }
                        .buttonStyle(.plain)
                    }
                    .frame(maxWidth: 860)
                    .padding(16)
                    .frame(maxWidth: .infinity)
                }
            }

            if calibrationUi.active {
                TimingCalibrationOverlayView(
                    calibrationUi: calibrationUi,
                    earlyBonusMs: timingCalibration.earlyBonusMs,
                    midiConnected: midiConnected,
                    onTap: onCalibrationTap,
                    onApply: onApplyCalibration,
                    onRestart: onStartCalibration,
                    onCancel: onCloseCalibration
                )
            }
        }
        .background(palette.background.ignoresSafeArea())
        .sheet(isPresented: $showAddProfileSheet) {
            NavigationStack {
                Form {
                    Section("Nowy profil") {
                        TextField("Imię gracza", text: $newProfileName)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 48))], spacing: 10) {
                            ForEach(0..<ProfileAvatars.avatars.count, id: \.self) { idx in
                                Button {
                                    newProfileAvatar = idx
                                } label: {
                                    Text(ProfileAvatars.avatars[idx])
                                        .font(.system(size: 28))
                                        .frame(width: 46, height: 46)
                                        .background(Circle().fill(newProfileAvatar == idx ? palette.primary.opacity(0.22) : Color.clear))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                .navigationTitle("Dodaj profil")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Anuluj") { showAddProfileSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Dodaj") {
                            onAddProfile(newProfileName, newProfileAvatar)
                            showAddProfileSheet = false
                        }
                    }
                }
            }
        }
        .alert("Zmień nazwę profilu", isPresented: Binding(
            get: { profileToRename != nil },
            set: { if !$0 { profileToRename = nil } }
        )) {
            TextField("Nowa nazwa", text: $renameText)
            Button("Anuluj", role: .cancel) { profileToRename = nil }
            Button("Zapisz") {
                if let p = profileToRename {
                    onRenameProfile(p.id, renameText)
                }
                profileToRename = nil
            }
        }
    }

    private func sectionCard<Content: View>(
        title: String,
        icon: String,
        @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(title, systemImage: icon)
                .font(.headline.weight(.bold))
                .foregroundColor(palette.onSurface)
            content()
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.outlineVariant, lineWidth: 1))
    }
}

private struct TimingCalibrationOverlayView: View {
    @Environment(\.muzykPalette) private var palette
    let calibrationUi: CalibrationUiState
    let earlyBonusMs: Int
    let midiConnected: Bool
    let onTap: () -> Void
    let onApply: () -> Void
    let onRestart: () -> Void
    let onCancel: () -> Void

    var body: some View {
        let bg: Color = {
            switch calibrationUi.phase {
            case .greenNow: return Color(argbHex: 0x22C55E)
            case .tooEarly: return Color(argbHex: 0xF59E0B)
            default: return palette.surface
            }
        }()
        let fg: Color = (calibrationUi.phase == .greenNow || calibrationUi.phase == .tooEarly) ? .white : palette.onSurface
        let canTap = calibrationUi.phase == .waitingForGreen || calibrationUi.phase == .greenNow

        let titleText: String = {
            switch calibrationUi.phase {
            case .waitingForGreen: return "Czekaj na zielone tło..."
            case .greenNow: return "WCIŚNIJ TERAZ!"
            case .tooEarly: return "Za wcześnie — spróbuj jeszcze raz"
            case .trialRecorded: return "\(calibrationUi.lastTrialMs ?? 0) ms — zapisano!"
            case .finished: return "Kalibracja zakończona!"
            case .idle: return ""
            }
        }()

        ZStack {
            bg.ignoresSafeArea()
            VStack(spacing: 18) {
                Text(titleText)
                    .font(.title.weight(.bold))
                    .foregroundColor(fg)
                    .multilineTextAlignment(.center)

                if calibrationUi.phase != .finished {
                    Text(midiConnected
                         ? "Wciśnij dowolny klawisz na pianinie (MIDI)"
                         : "Wciśnij klawisz MIDI lub dotknij ekran")
                        .font(.body)
                        .foregroundColor(fg.opacity(0.85))
                }

                HStack(spacing: 12) {
                    ForEach(0..<calibrationUi.totalTrials, id: \.self) { idx in
                        let done = idx < calibrationUi.recordedTrialsMs.count
                        let isCur = idx == calibrationUi.currentTrialIndex && calibrationUi.phase != .finished
                        Circle()
                            .fill(done ? fg : (isCur ? fg.opacity(0.45) : fg.opacity(0.18)))
                            .frame(width: 22, height: 22)
                    }
                }

                if calibrationUi.phase == .finished {
                    VStack(spacing: 8) {
                        Text("Mediana opóźnienia: \(calibrationUi.computedMedianMs) ms")
                            .font(.headline.weight(.semibold))
                            .foregroundColor(fg)
                        Text("Średnia: \(calibrationUi.computedAvgMs) ms")
                            .font(.subheadline)
                            .foregroundColor(fg.opacity(0.8))
                        Text("Zalecana tolerancja: ±\(calibrationUi.recommendedToleranceMs) ms (+\(earlyBonusMs) ms przed nutą)")
                            .font(.subheadline)
                            .foregroundColor(fg.opacity(0.85))
                            .multilineTextAlignment(.center)
                    }
                    HStack(spacing: 12) {
                        Button("Powtórz", action: onRestart).buttonStyle(.bordered)
                        Button("Zastosuj", action: onApply)
                            .buttonStyle(.borderedProminent)
                            .tint(palette.primary)
                    }
                    .padding(.top, 6)
                }

                Button("Anuluj", action: onCancel)
                    .foregroundColor(fg.opacity(0.85))
                    .padding(.top, 8)
            }
            .padding(24)
        }
        .contentShape(Rectangle())
        .onTapGesture {
            if canTap { onTap() }
        }
    }
}
