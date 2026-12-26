import SwiftUI

struct SongPlayView: View {
    @Environment(\.muzykPalette) private var palette

    let score: ParsedScore
    let mode: PlayMode
    let hand: HandSelection
    let bpmScale: Float
    let metronomeVolume: Float
    let isPlaying: Bool
    let countInBeat: Int
    let currentBeatProvider: () -> Double
    let previewBeat: Double
    let previewMeasureIndex: Int
    let practiceMeasureIndex: Int
    let startMeasureIndex: Int
    let endMeasureIndex: Int
    let loopEnabled: Bool
    let noteStates: [Int: NoteEvalState]
    let midiConnected: Bool
    let midiDeviceName: String
    let performanceResult: PerformanceResult?

    let onModeChange: (PlayMode) -> Void
    let onHandChange: (HandSelection) -> Void
    let onStartStop: () -> Void
    let onRestart: () -> Void
    let onScrubPreviewBeat: (Double) -> Void
    let onScrubPreviewMeasure: (Int) -> Void
    let onSetLoopStartMeasure: (Int) -> Void
    let onSetLoopEndMeasure: (Int) -> Void
    let onSetLoopEnabled: (Bool) -> Void
    let onResetFullRange: () -> Void
    let onBpmScaleChange: (Float) -> Void
    let onResetBaseTempo: () -> Void
    let onMetronomeVolumeChange: (Float) -> Void
    let onDismissResult: () -> Void
    let onBack: () -> Void

    @State private var showMetronomeDrawer: Bool = false
    @State private var confettiTriggerKey: Int = 0

    private var totalMeasures: Int { score.measures.count }
    private var maxMeasureIdx: Int { max(0, totalMeasures - 1) }
    private var safeStart: Int { max(0, min(maxMeasureIdx, startMeasureIndex)) }
    private var safeEnd: Int { max(safeStart, min(maxMeasureIdx, endMeasureIndex)) }
    private var safePreview: Int { max(0, min(maxMeasureIdx, previewMeasureIndex)) }
    private var safePractice: Int { max(0, min(maxMeasureIdx, practiceMeasureIndex)) }
    private var isImmersivePlaying: Bool { isPlaying || countInBeat > 0 }

    var body: some View {
        let hasPartialRange = safeStart > 0 || safeEnd < maxMeasureIdx
        let showMarkers = loopEnabled || hasPartialRange

        ZStack {
            VStack(spacing: 0) {
                // Top bar — HIDDEN during active playback / count-in for immersive full-screen notation!
                if !isImmersivePlaying {
                    topBar
                        .transition(.move(edge: .top).combined(with: .opacity))
                }

                // Center notation canvas (full screen while playing)
                ZStack {
                    if mode == .practice {
                        BarPracticeCanvasView(
                            score: score,
                            currentMeasureIndex: isPlaying ? safePractice : safePreview,
                            startMeasureIndex: safeStart,
                            endMeasureIndex: safeEnd,
                            isPlaying: isPlaying,
                            showLoopMarkers: showMarkers,
                            onScrubMeasure: onScrubPreviewMeasure,
                            noteStates: noteStates,
                            handSelection: score.hasTwoHands ? hand : .right
                        )
                    } else {
                        ScoreRollCanvasView(
                            score: score,
                            currentBeatProvider: currentBeatProvider,
                            isPlaying: isPlaying,
                            previewBeat: previewBeat,
                            noteStates: noteStates,
                            handSelection: score.hasTwoHands ? hand : .right,
                            startMeasureIndex: safeStart,
                            endMeasureIndex: safeEnd,
                            showLoopMarkers: showMarkers,
                            onScrubBeat: onScrubPreviewBeat
                        )
                    }

                    // Minimal floating controls while playing: ONLY circular Restart + Stop capsule!
                    if isImmersivePlaying && performanceResult == nil {
                        VStack {
                            HStack {
                                Spacer()
                                HStack(spacing: 8) {
                                    Button(action: onRestart) {
                                        Image(systemName: "arrow.counterclockwise")
                                            .font(.system(size: 16, weight: .bold))
                                            .foregroundColor(palette.onSurface)
                                            .frame(width: 40, height: 40)
                                            .background(Circle().fill(palette.surfaceContainerHigh.opacity(0.95)))
                                            .shadow(color: .black.opacity(0.18), radius: 6, y: 2)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel("Restart utworu lub pętli")

                                    Button(action: onStartStop) {
                                        HStack(spacing: 5) {
                                            Image(systemName: "stop.fill")
                                                .font(.system(size: 13, weight: .bold))
                                            Text("Stop")
                                                .font(.subheadline.weight(.bold))
                                        }
                                        .foregroundColor(palette.onSecondary)
                                        .padding(.horizontal, 14)
                                        .frame(height: 40)
                                        .background(Capsule().fill(palette.secondary))
                                        .shadow(color: .black.opacity(0.18), radius: 6, y: 2)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel("Stop")
                                }
                                .padding(.top, 8)
                                .padding(.trailing, 10)
                            }
                            Spacer()
                        }
                        .transition(.opacity)
                    }

                    // Mandatory 4-beat count-in dots (Normal mode)
                    CountInDotsBarView(activeBeat: countInBeat)

                    // Slide-over Metronome Drawer (only while stopped)
                    if showMetronomeDrawer && !isImmersivePlaying {
                        HStack {
                            Spacer()
                            MetronomeDrawerView(
                                baseBpm: score.baseBpm,
                                bpmScale: bpmScale,
                                metronomeVolume: metronomeVolume,
                                onBpmScaleChange: onBpmScaleChange,
                                onResetBaseTempo: onResetBaseTempo,
                                onMetronomeVolumeChange: onMetronomeVolumeChange,
                                onDismiss: { showMetronomeDrawer = false }
                            )
                            .padding(.trailing, 8)
                            .padding(.vertical, 6)
                        }
                        .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                // Bottom A–B loop & seek bar — HIDDEN during active playback / count-in!
                if !isImmersivePlaying {
                    bottomBar(hasPartialRange: hasPartialRange)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }

            // End-of-run PerformanceResult modal + edge confetti
            if let result = performanceResult {
                Color.black.opacity(0.55)
                    .ignoresSafeArea()

                PerformanceResultCardView(
                    result: result,
                    onPlayAgain: {
                        onDismissResult()
                        onRestart()
                    },
                    onPrimaryDone: {
                        onDismissResult()
                        if result.percent < 70 {
                            onBack()
                        }
                    }
                )
                .padding(16)

                ConfettiOverlayView(kind: result.confettiKind, triggerKey: confettiTriggerKey)
                    .ignoresSafeArea()
            }
        }
        .background(palette.background.ignoresSafeArea())
        .animation(.easeInOut(duration: 0.2), value: isImmersivePlaying)
        .animation(.easeInOut(duration: 0.2), value: showMetronomeDrawer)
        .onChange(of: isImmersivePlaying) { playing in
            if playing { showMetronomeDrawer = false }
        }
        .onChange(of: performanceResult) { res in
            if res != nil { confettiTriggerKey += 1 }
        }
    }

    // MARK: - Top Bar

    private var topBar: some View {
        let effectiveBpm = Int((Float(score.baseBpm) * bpmScale).rounded())
        return VStack(spacing: 6) {
            HStack(spacing: 8) {
                Button(action: onBack) {
                    Label("Wróć", systemImage: "chevron.left")
                        .font(.subheadline.weight(.medium))
                }
                .buttonStyle(.bordered)
                .controlSize(.small)

                Text(score.title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(palette.onSurface)
                    .lineLimit(1)

                Spacer()

                // MIDI Status badge
                HStack(spacing: 4) {
                    Image(systemName: midiConnected ? "cable.connector" : "cable.connector.slash")
                        .font(.system(size: 11, weight: .semibold))
                    Text(midiConnected ? "MIDI" : "Brak MIDI")
                        .font(.caption2.weight(.semibold))
                }
                .foregroundColor(midiConnected ? Color(argbHex: 0x16A34A) : palette.onSurfaceVariant)
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
                .background(
                    RoundedRectangle(cornerRadius: 8)
                        .fill(midiConnected ? Color(argbHex: 0x16A34A, alpha: 0.16) : palette.surfaceContainerHigh)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 8)
                        .stroke(midiConnected ? Color(argbHex: 0x16A34A, alpha: 0.55) : palette.outlineVariant, lineWidth: 1)
                )
                .accessibilityLabel(midiConnected ? "MIDI: \(midiDeviceName)" : "Brak MIDI")

                Button {
                    showMetronomeDrawer.toggle()
                } label: {
                    Label("\(effectiveBpm)", systemImage: "slider.horizontal.3")
                        .font(.caption.weight(.semibold))
                        .monospacedDigit()
                }
                .buttonStyle(.bordered)
                .controlSize(.small)

                Button(action: onRestart) {
                    Image(systemName: "arrow.counterclockwise")
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .accessibilityLabel("Restart")

                Button(action: onStartStop) {
                    Label(isPlaying ? "Stop" : "Start", systemImage: isPlaying ? "stop.fill" : "play.fill")
                        .font(.subheadline.weight(.bold))
                }
                .buttonStyle(.borderedProminent)
                .tint(isPlaying ? palette.secondary : palette.primary)
                .controlSize(.small)
            }

            // Row 2: Mode switcher + Hand selector
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(PlayMode.allCases) { entry in
                        let selected = mode == entry
                        Button(entry.labelPl) {
                            onModeChange(entry)
                        }
                        .font(.caption.weight(selected ? .bold : .regular))
                        .foregroundColor(selected ? palette.onPrimary : palette.onSurface)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(selected ? palette.primary : palette.surfaceContainerHigh))
                        .buttonStyle(.plain)
                    }

                    Spacer().frame(width: 8)

                    if score.hasTwoHands {
                        ForEach(HandSelection.allCases) { entry in
                            let selected = hand == entry
                            Button(entry.labelPl) {
                                onHandChange(entry)
                            }
                            .font(.caption.weight(selected ? .bold : .regular))
                            .foregroundColor(palette.onSurface)
                            .padding(.horizontal, 11)
                            .padding(.vertical, 6)
                            .background(Capsule().fill(selected ? palette.tertiaryContainer : palette.surfaceContainerHigh))
                            .overlay(Capsule().stroke(selected ? palette.accent : .clear, lineWidth: 1))
                            .buttonStyle(.plain)
                        }
                    } else {
                        Label("Prawa ręka", systemImage: "lock.fill")
                            .font(.caption2)
                            .foregroundColor(palette.onSurfaceVariant)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Capsule().fill(palette.surfaceContainerHigh))
                    }
                }
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(palette.surfaceContainerLow)
    }

    // MARK: - Bottom Bar

    private func bottomBar(hasPartialRange: Bool) -> some View {
        let labelText: String = {
            if totalMeasures <= 0 { return "Brak taktów" }
            if isPlaying && mode == .practice {
                return "Takt \(safePractice + 1)/\(totalMeasures) (A \(safeStart + 1)–B \(safeEnd + 1))"
            }
            if isPlaying {
                return "Granie: A \(safeStart + 1)–B \(safeEnd + 1)/\(totalMeasures)"
            }
            return "Podgląd: takt \(safePreview + 1)/\(totalMeasures)"
        }()

        return VStack(spacing: 4) {
            HStack(spacing: 10) {
                Text(labelText)
                    .font(.caption.weight(.medium))
                    .foregroundColor(palette.onSurface)
                    .monospacedDigit()
                    .lineLimit(1)

                Slider(
                    value: Binding(
                        get: { Double(isPlaying ? safePractice : safePreview) },
                        set: { raw in
                            guard !isPlaying, totalMeasures > 1 else { return }
                            let target = max(0, min(maxMeasureIdx, Int(raw.rounded())))
                            if target != safePreview {
                                onScrubPreviewMeasure(target)
                            }
                        }
                    ),
                    in: 0...Double(max(1, maxMeasureIdx)),
                    step: 1
                )
                .disabled(isPlaying || totalMeasures <= 1)
                .tint(palette.primary)
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    if mode == .practice {
                        Label("Auto-pętla", systemImage: "repeat")
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(palette.onSurface)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 5)
                            .background(Capsule().fill(palette.secondaryContainer))
                    } else {
                        Button {
                            onSetLoopEnabled(!loopEnabled)
                        } label: {
                            Label("Pętla A–B", systemImage: "repeat")
                                .font(.caption.weight(.medium))
                        }
                        .buttonStyle(.bordered)
                        .tint(loopEnabled ? palette.primary : palette.onSurfaceVariant)
                        .controlSize(.mini)
                    }

                    measureStepper(
                        label: "A", value: safeStart + 1,
                        canDec: safeStart > 0, canInc: safeStart < safeEnd,
                        onDec: { onSetLoopStartMeasure(max(0, safeStart - 1)) },
                        onInc: { onSetLoopStartMeasure(min(safeEnd, safeStart + 1)) }
                    )

                    Button("Tu A") { onSetLoopStartMeasure(safePreview) }
                        .buttonStyle(.bordered)
                        .controlSize(.mini)
                        .disabled(isPlaying || totalMeasures == 0)

                    measureStepper(
                        label: "B", value: safeEnd + 1,
                        canDec: safeEnd > safeStart, canInc: safeEnd < maxMeasureIdx,
                        onDec: { onSetLoopEndMeasure(max(safeStart, safeEnd - 1)) },
                        onInc: { onSetLoopEndMeasure(min(maxMeasureIdx, safeEnd + 1)) }
                    )

                    Button("Tu B") { onSetLoopEndMeasure(safePreview) }
                        .buttonStyle(.bordered)
                        .controlSize(.mini)
                        .disabled(isPlaying || totalMeasures == 0)

                    if hasPartialRange {
                        Button("Cały", action: onResetFullRange)
                            .buttonStyle(.bordered)
                            .controlSize(.mini)
                    }
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(palette.surfaceContainerLow)
    }

    private func measureStepper(
        label: String, value: Int, canDec: Bool, canInc: Bool,
        onDec: @escaping () -> Void, onInc: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 4) {
            Text("\(label):")
                .font(.caption2)
                .foregroundColor(palette.onSurfaceVariant)
            Button(action: onDec) {
                Image(systemName: "minus")
                    .font(.system(size: 10, weight: .bold))
                    .frame(width: 22, height: 22)
            }
            .disabled(!canDec)
            Text("\(value)")
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .foregroundColor(palette.onSurface)
            Button(action: onInc) {
                Image(systemName: "plus")
                    .font(.system(size: 10, weight: .bold))
                    .frame(width: 22, height: 22)
            }
            .disabled(!canInc)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 3)
        .background(RoundedRectangle(cornerRadius: 8).fill(palette.surfaceContainer))
        .overlay(RoundedRectangle(cornerRadius: 8).stroke(palette.outlineVariant, lineWidth: 1))
    }
}

// MARK: - End-of-Run Performance Result Card

private struct PerformanceResultCardView: View {
    @Environment(\.muzykPalette) private var palette
    let result: PerformanceResult
    let onPlayAgain: () -> Void
    let onPrimaryDone: () -> Void

    var body: some View {
        let passed = result.percent >= 70
        ScrollView {
            VStack(spacing: 10) {
                if !passed {
                    // Calm neutral < 70% card (no harsh red, no confetti)
                    Image(systemName: "music.note")
                        .font(.system(size: 34, weight: .semibold))
                        .foregroundColor(palette.primary)
                    Text("Spróbuj jeszcze raz")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onSurface)
                    Text("\(result.percent)%")
                        .font(.system(size: 42, weight: .bold))
                        .foregroundColor(palette.onSurface)
                        .monospacedDigit()
                } else {
                    Image(systemName: result.isPerfect100 ? "trophy.fill" : "checkmark.circle.fill")
                        .font(.system(size: 36, weight: .semibold))
                        .foregroundColor(result.isPerfect100 ? palette.accent : palette.primary)
                    Text("Brawo!")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onSurface)
                    Text("Ukończono utwór!")
                        .font(.subheadline)
                        .foregroundColor(palette.onSurfaceVariant)
                    Text("\(result.percent)%")
                        .font(.system(size: 42, weight: .bold))
                        .foregroundColor(palette.primary)
                        .monospacedDigit()

                    if result.isOfficialRecord {
                        HStack(spacing: 6) {
                            ForEach(0..<3, id: \.self) { idx in
                                Image(systemName: idx < result.starsEarned ? "star.fill" : "star")
                                    .font(.system(size: 26))
                                    .foregroundColor(idx < result.starsEarned ? palette.accent : palette.outlineVariant)
                            }
                        }
                    }

                    if result.isPerfect100 {
                        Text("100%")
                            .font(.subheadline.weight(.heavy))
                            .foregroundColor(palette.onSurface)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 4)
                            .background(Capsule().fill(palette.accent.opacity(0.24)))
                            .overlay(Capsule().stroke(palette.accent, lineWidth: 1))
                    }
                }

                Text(result.extraWrongHits > 0
                     ? "\(result.hitCount)/\(result.totalNotes) nut • Błędne klawisze: \(result.extraWrongHits)"
                     : "\(result.hitCount)/\(result.totalNotes) nut")
                    .font(.subheadline)
                    .foregroundColor(palette.onSurfaceVariant)

                if result.isNewPersonalBest {
                    Text(result.previousBestPercent > 0
                         ? "Nowy rekord: \(result.percent)% (poprzednio \(result.previousBestPercent)%)"
                         : "Nowy rekord osobisty!")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(palette.onSurface)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(palette.secondaryContainer))
                }

                if !result.isOfficialRecord, let reason = result.unrecordedReasonPl, !reason.isEmpty {
                    Text(reason)
                        .font(.caption)
                        .foregroundColor(palette.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(RoundedRectangle(cornerRadius: 12).fill(palette.surfaceContainerLow))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.outlineVariant, lineWidth: 1))
                }

                if let newLvl = result.unlockedNewLevelNumber {
                    Text("Odblokowano poziom \(newLvl)!")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(palette.onSurface)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(palette.primaryContainer))
                }

                if result.unlockedExtrasVault {
                    Text("Odblokowano Schowek Inne!")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(palette.onSurface)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(palette.tertiaryContainer))
                }

                HStack(spacing: 10) {
                    if passed {
                        Button("Zagraj ponownie", action: onPlayAgain)
                            .buttonStyle(.bordered)
                            .frame(maxWidth: .infinity)
                        Button("Gotowe", action: onPrimaryDone)
                            .buttonStyle(.borderedProminent)
                            .tint(palette.primary)
                            .frame(maxWidth: .infinity)
                    } else {
                        Button("Wróć do mapy", action: onPrimaryDone)
                            .buttonStyle(.bordered)
                            .frame(maxWidth: .infinity)
                        Button("Zagraj ponownie", action: onPlayAgain)
                            .buttonStyle(.borderedProminent)
                            .tint(palette.primary)
                            .frame(maxWidth: .infinity)
                    }
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
        }
        .frame(maxWidth: 440)
        .fixedSize(horizontal: false, vertical: true)
        .background(RoundedRectangle(cornerRadius: 20).fill(palette.surface).shadow(color: .black.opacity(0.28), radius: 18))
        .overlay(
            RoundedRectangle(cornerRadius: 20)
                .stroke(passed ? palette.primary.opacity(0.4) : palette.outlineVariant, lineWidth: 1)
        )
    }
}
