import SwiftUI

// MARK: - MiniAudioPlayer ("Odtwarzacz")

struct MiniAudioPlayerView: View {
    @Environment(\.muzykPalette) private var palette

    let isPlaying: Bool
    let positionMs: Int64
    let durationMs: Int64
    let onTogglePlay: () -> Void
    let onSeekMs: (Int64) -> Void
    var compact: Bool = false
    var label: String = "Odtwarzacz"

    @State private var isDragging: Bool = false
    @State private var dragValue: Double = 0

    private var safeDuration: Double { Double(max(1, durationMs)) }
    private var displayedMs: Double {
        if isDragging {
            return max(0, min(safeDuration, dragValue))
        }
        return max(0, min(safeDuration, Double(positionMs)))
    }

    private var timeText: String {
        let curSec = Int(displayedMs.rounded() / 1000.0)
        let totSec = Int(max(0, durationMs) / 1000)
        return "\(ParsedScore.formatSecondsAsMinSec(curSec)) / \(ParsedScore.formatSecondsAsMinSec(totSec))"
    }

    var body: some View {
        HStack(spacing: compact ? 8 : 10) {
            Button(action: onTogglePlay) {
                Image(systemName: isPlaying ? "stop.fill" : "play.fill")
                    .font(.system(size: compact ? 14 : 16, weight: .bold))
                    .foregroundColor(isPlaying ? palette.onPrimary : palette.onSurface)
                    .frame(width: compact ? 34 : 40, height: compact ? 34 : 40)
                    .background(Circle().fill(isPlaying ? palette.primary : palette.secondaryContainer))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPlaying ? "Zatrzymaj" : "Odtwarzaj")

            VStack(spacing: 2) {
                HStack {
                    HStack(spacing: 4) {
                        Image(systemName: "music.note")
                            .font(.system(size: compact ? 11 : 12, weight: .semibold))
                            .foregroundColor(palette.primary)
                        Text(label)
                            .font(compact ? .caption2.weight(.semibold) : .caption.weight(.semibold))
                            .foregroundColor(palette.onSurface)
                            .lineLimit(1)
                    }
                    Spacer()
                    Text(timeText)
                        .font(compact ? .caption2 : .caption)
                        .foregroundColor(palette.onSurfaceVariant)
                        .monospacedDigit()
                }

                Slider(
                    value: Binding(
                        get: { displayedMs },
                        set: { newVal in
                            isDragging = true
                            dragValue = newVal
                        }
                    ),
                    in: 0...safeDuration,
                    onEditingChanged: { editing in
                        if !editing {
                            let target = Int64(max(0, min(safeDuration, dragValue)).rounded())
                            isDragging = false
                            onSeekMs(target)
                        }
                    }
                )
                .tint(palette.primary)
            }
        }
        .padding(.horizontal, compact ? 8 : 12)
        .padding(.vertical, compact ? 6 : 8)
        .background(
            RoundedRectangle(cornerRadius: compact ? 12 : 14)
                .fill(palette.surfaceContainerLow)
        )
    }
}

// MARK: - 4-Beat Count-In Dots Bar

struct CountInDotsBarView: View {
    @Environment(\.muzykPalette) private var palette
    let activeBeat: Int

    var body: some View {
        if activeBeat > 0 {
            HStack(spacing: 18) {
                ForEach(1...4, id: \.self) { beat in
                    let isLit = beat <= activeBeat
                    let isCurrent = beat == activeBeat
                    let dotColor: Color = {
                        if !isLit { return palette.onSurface.opacity(0.16) }
                        return beat == 1 ? Color(argbHex: 0xF59E0B) : Color(argbHex: 0x22C55E)
                    }()

                    Circle()
                        .fill(dotColor)
                        .frame(width: 32, height: 32)
                        .overlay(
                            Circle().stroke(
                                isCurrent ? Color.white.opacity(0.9) : palette.outlineVariant.opacity(0.4),
                                lineWidth: isCurrent ? 2.5 : 1
                            )
                        )
                        .scaleEffect(isCurrent ? 1.24 : (isLit ? 1.06 : 0.96))
                        .animation(.spring(response: 0.22, dampingFraction: 0.65), value: activeBeat)
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 14)
            .background(
                Capsule()
                    .fill(palette.surfaceContainerHigh.opacity(0.96))
                    .shadow(color: .black.opacity(0.22), radius: 12, y: 4)
            )
            .transition(.opacity.combined(with: .scale(scale: 0.9)))
        }
    }
}

// MARK: - Slide-Over Metronome & Tempo Drawer

struct MetronomeDrawerView: View {
    @Environment(\.muzykPalette) private var palette

    let baseBpm: Int
    let bpmScale: Float
    let metronomeVolume: Float
    let onBpmScaleChange: (Float) -> Void
    let onResetBaseTempo: () -> Void
    let onMetronomeVolumeChange: (Float) -> Void
    let onDismiss: () -> Void

    var body: some View {
        let clampedScale = max(0.50, min(1.30, bpmScale))
        let clampedVolume = max(0.0, min(1.0, metronomeVolume))
        let percentTempo = Int((clampedScale * 100.0).rounded())
        let effectiveBpm = Int((Float(max(30, baseBpm)) * clampedScale).rounded())
        let volumePercent = Int((clampedVolume * 100.0).rounded())
        let isBaseTempo = abs(clampedScale - 1.0) < 0.005

        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("Metronom i tempo")
                    .font(.headline.weight(.bold))
                    .foregroundColor(palette.onSurface)
                Spacer()
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(palette.onSurfaceVariant)
                        .padding(6)
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("Głośność metronomu")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(palette.onSurface)
                    Spacer()
                    Text("\(volumePercent)%")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(palette.primary)
                        .monospacedDigit()
                }
                Slider(
                    value: Binding(
                        get: { Double(clampedVolume) },
                        set: { onMetronomeVolumeChange(Float($0)) }
                    ),
                    in: 0...1
                )
                .tint(palette.primary)
                Text("Wejście 4 uderzeń jest zawsze słyszalne w trybie normalnym")
                    .font(.caption)
                    .foregroundColor(palette.onSurfaceVariant)
            }

            Divider()

            VStack(alignment: .leading, spacing: 6) {
                Text("Tempo: \(percentTempo)% (\(effectiveBpm) BPM)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(palette.onSurface)
                Slider(
                    value: Binding(
                        get: { Double(clampedScale) },
                        set: { onBpmScaleChange(Float($0)) }
                    ),
                    in: 0.50...1.30
                )
                .tint(palette.primary)
                HStack {
                    Text("50%")
                    Spacer()
                    Text("100% (\(baseBpm) BPM)")
                    Spacer()
                    Text("130%")
                }
                .font(.caption2)
                .foregroundColor(palette.onSurfaceVariant)
            }

            Button(action: onResetBaseTempo) {
                Label("Przywróć tempo bazowe", systemImage: "arrow.counterclockwise")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(palette.primaryContainer)
            .foregroundColor(palette.onSurface)
            .disabled(isBaseTempo)

            Spacer()

            Button("Zamknij", action: onDismiss)
                .buttonStyle(.bordered)
                .frame(maxWidth: .infinity)
        }
        .padding(16)
        .frame(width: 300)
        .frame(maxHeight: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 20)
                .fill(palette.surface)
                .shadow(color: .black.opacity(0.24), radius: 16, x: -4)
        )
    }
}

// MARK: - Edge-Launched Confetti Overlay (4 Exact Tiers)

private struct ConfettiParticle {
    var x: Double
    var y: Double
    var vx: Double
    var vy: Double
    let width: Double
    let height: Double
    let color: Color
    var rotationDeg: Double
    let angularVelocityDeg: Double
    var tumblePhase: Double
    let tumbleSpeed: Double
    let isCircle: Bool
}

struct ConfettiOverlayView: View {
    let kind: ConfettiKind
    let triggerKey: Int

    @State private var particles: [ConfettiParticle] = []
    @State private var startTime: Date = Date()
    @State private var lastCanvasSize: CGSize = .zero

    private func paletteColors(for kind: ConfettiKind) -> [Color] {
        switch kind {
        case .none: return []
        case .green:
            return [Color(argbHex: 0x22C55E), Color(argbHex: 0x16A34A), Color(argbHex: 0x4ADE80), Color(argbHex: 0x86EFAC)]
        case .redGreen:
            return [Color(argbHex: 0xEF4444), Color(argbHex: 0xDC2626), Color(argbHex: 0x22C55E), Color(argbHex: 0x16A34A)]
        case .greenRedBlue:
            return [Color(argbHex: 0x22C55E), Color(argbHex: 0xEF4444), Color(argbHex: 0x3B82F6), Color(argbHex: 0x2563EB)]
        case .gold:
            return [Color(argbHex: 0xFACC15), Color(argbHex: 0xEAB308), Color(argbHex: 0xFDE047), Color(argbHex: 0xF59E0B), Color(argbHex: 0xFEF08A)]
        }
    }

    private func spawn(in size: CGSize) {
        let colors = paletteColors(for: kind)
        guard !colors.isEmpty, size.width > 1, size.height > 1 else {
            particles = []
            return
        }
        let w = Double(size.width)
        let h = Double(size.height)
        var list: [ConfettiParticle] = []
        list.reserveCapacity(120)
        for side in 0...1 {
            let fromLeft = side == 0
            for _ in 0..<60 {
                let startX = fromLeft ? 0.0 : w
                let startY = h * Double.random(in: 0.35...0.80)
                let hSpeed = w * Double.random(in: 0.24...0.86)
                let vx = fromLeft ? hSpeed : -hSpeed
                let vy = -h * Double.random(in: 0.45...1.15)
                list.append(ConfettiParticle(
                    x: startX, y: startY, vx: vx, vy: vy,
                    width: Double.random(in: 8...18),
                    height: Double.random(in: 5...12),
                    color: colors.randomElement() ?? .yellow,
                    rotationDeg: Double.random(in: 0...360),
                    angularVelocityDeg: Double.random(in: -210...210),
                    tumblePhase: Double.random(in: 0...6.283),
                    tumbleSpeed: Double.random(in: 4...10),
                    isCircle: Double.random(in: 0...1) < 0.16
                ))
            }
        }
        particles = list
        startTime = Date()
    }

    var body: some View {
        if kind != .none {
            GeometryReader { geo in
                TimelineView(.animation(minimumInterval: 1.0 / 60.0)) { timeline in
                    Canvas { context, size in
                        let elapsed = timeline.date.timeIntervalSince(startTime)
                        guard elapsed >= 0, elapsed <= 4.3, !particles.isEmpty else { return }
                        let fade = elapsed > 3.2 ? max(0.0, 1.0 - (elapsed - 3.2)) : 1.0
                        let gravity = Double(size.height) * 1.15

                        // Deterministic closed-form kinematics for smooth 60/120 FPS without mutating state in draw
                        for p in particles {
                            let drag = 1.15
                            let damp = (1.0 - exp(-drag * elapsed)) / drag
                            let px = p.x + p.vx * damp
                            let py = p.y + p.vy * damp + 0.5 * gravity * elapsed * elapsed
                            if py < -40 || py > Double(size.height) + 40 || px < -40 || px > Double(size.width) + 40 {
                                continue
                            }
                            let tumbleY = 0.25 + 0.75 * abs(cos(p.tumblePhase + p.tumbleSpeed * elapsed))
                            let rotRad = (p.rotationDeg + p.angularVelocityDeg * elapsed) * .pi / 180.0
                            let col = p.color.opacity(fade)

                            context.drawLayer { layer in
                                layer.translateBy(x: px, y: py)
                                layer.rotate(by: .radians(rotRad))
                                layer.scaleBy(x: 1.0, y: tumbleY)
                                if p.isCircle {
                                    let r = p.width * 0.45
                                    layer.fill(Path(ellipseIn: CGRect(x: -r, y: -r, width: r * 2, height: r * 2)), with: .color(col))
                                } else {
                                    layer.fill(Path(CGRect(x: -p.width / 2, y: -p.height / 2, width: p.width, height: p.height)), with: .color(col))
                                }
                            }
                        }
                    }
                }
                .onAppear {
                    lastCanvasSize = geo.size
                    spawn(in: geo.size)
                }
                .onChange(of: triggerKey) { _ in
                    spawn(in: geo.size)
                }
                .onChange(of: geo.size) { newSize in
                    if newSize != lastCanvasSize {
                        lastCanvasSize = newSize
                        spawn(in: newSize)
                    }
                }
            }
            .allowsHitTesting(false)
        }
    }
}
