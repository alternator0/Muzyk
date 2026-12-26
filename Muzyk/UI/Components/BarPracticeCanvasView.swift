import SwiftUI

private struct PracticeNoteLayout {
    let note: ScoreNote
    let effectiveStaff: Int
    let x: CGFloat
    let y: CGFloat
    let noteX: CGFloat
    let stemUp: Bool
    let displayedAlter: Int?
    let accidentalCol: Int
}

/// Enlarged bar-by-bar view for Tryb Treningowy with smooth 360 ms ease-out horizontal gliding,
/// constant barWidth slot, stopped-only drag across all measures, peeking past B, A–B markers,
/// and full-chain green tie coloring + incoming tie stubs.
struct BarPracticeCanvasView: View {
    @Environment(\.muzykPalette) private var palette

    let score: ParsedScore
    let currentMeasureIndex: Int
    let startMeasureIndex: Int
    let endMeasureIndex: Int
    let isPlaying: Bool
    let showLoopMarkers: Bool
    let onScrubMeasure: ((Int) -> Void)?
    let noteStates: [Int: NoteEvalState]
    let handSelection: HandSelection

    @State private var animStartPos: Double = 0.0
    @State private var animTargetPos: Double = 0.0
    @State private var animStartTime: Date = .distantPast
    @State private var animDurationSec: Double = 0.36
    @State private var lastSongId: String = ""
    @State private var dragStartIdx: Double? = nil
    @State private var lastEmittedIdx: Int = -1

    private var tieRootMap: [Int: Int] {
        MusicNotationDrawing.buildTieChainRootMap(score: score)
    }

    private var safeCurrentIdx: Int {
        guard !score.measures.isEmpty else { return 0 }
        return max(0, min(score.measures.count - 1, currentMeasureIndex))
    }

    private func animatedPosition(at now: Date) -> Double {
        let elapsed = now.timeIntervalSince(animStartTime)
        if elapsed >= animDurationSec || animDurationSec <= 0.001 {
            return animTargetPos
        }
        let t = max(0.0, min(1.0, elapsed / animDurationSec))
        // Smooth ease-out curve closely matching Android CubicBezierEasing(0.22, 1.0, 0.36, 1.0)
        let eased = 1.0 - pow(1.0 - t, 3.2)
        return animStartPos + (animTargetPos - animStartPos) * eased
    }

    private func isAnimating(at now: Date) -> Bool {
        now.timeIntervalSince(animStartTime) < animDurationSec
    }

    var body: some View {
        let localTieMap = tieRootMap
        GeometryReader { geo in
            TimelineView(.animation(minimumInterval: 1.0 / 60.0, paused: !isAnimating(at: Date()))) { timeline in
                let animPos = lastSongId == score.songId ? animatedPosition(at: timeline.date) : Double(safeCurrentIdx)
                Canvas { context, size in
                    drawPractice(context: context, size: size, animPos: animPos, tieRootMap: localTieMap)
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { value in
                        guard !isPlaying, let scrub = onScrubMeasure, !score.measures.isEmpty else { return }
                        if dragStartIdx == nil {
                            dragStartIdx = Double(safeCurrentIdx)
                            lastEmittedIdx = safeCurrentIdx
                        }
                        let slotW = max(140.0, geo.size.width * 0.45)
                        let raw = (dragStartIdx ?? Double(safeCurrentIdx)) - Double(value.translation.width / slotW)
                        let targetIdx = max(0, min(score.measures.count - 1, Int(raw.rounded())))
                        if targetIdx != lastEmittedIdx {
                            lastEmittedIdx = targetIdx
                            scrub(targetIdx)
                        }
                    }
                    .onEnded { _ in
                        dragStartIdx = nil
                        lastEmittedIdx = -1
                    }
            )
            .onAppear {
                lastSongId = score.songId
                animStartPos = Double(safeCurrentIdx)
                animTargetPos = Double(safeCurrentIdx)
                animStartTime = .distantPast
            }
            .onChange(of: score.songId) { newId in
                lastSongId = newId
                animStartPos = Double(safeCurrentIdx)
                animTargetPos = Double(safeCurrentIdx)
                animStartTime = .distantPast
            }
            .onChange(of: safeCurrentIdx) { newIdx in
                let now = Date()
                let curPos = lastSongId == score.songId ? animatedPosition(at: now) : Double(newIdx)
                let delta = Double(newIdx) - curPos
                let absDelta = abs(delta)
                let shouldAnimate = (delta > 0 && delta <= 4.0) || (delta < 0 && absDelta <= 1.25)
                if shouldAnimate {
                    animStartPos = curPos
                    animTargetPos = Double(newIdx)
                    animDurationSec = max(0.34, min(0.58, 0.36 + max(0.0, absDelta - 1.0) * 0.14))
                    animStartTime = now
                } else {
                    animStartPos = Double(newIdx)
                    animTargetPos = Double(newIdx)
                    animStartTime = .distantPast
                }
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 16)
                .fill(palette.surfaceContainerLow)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func drawPractice(
        context: GraphicsContext,
        size: CGSize,
        animPos: Double,
        tieRootMap: [Int: Int]
    ) {
        let w = size.width
        let h = size.height
        guard w > 2, h > 2 else { return }

        let twoStaves = score.hasTwoHands
        let minLG: CGFloat = twoStaves ? 9 : 11
        let maxLG: CGFloat = twoStaves ? 16 : 20
        let lineGap = max(minLG, min(maxLG, twoStaves ? h / 15.8 : h / 9.8))
        let halfStep = lineGap / 2.0
        let strokeW = max(1.5, min(3.4, lineGap * 0.095))

        let trebleTopPos = 38
        let bassTopPos = 26
        let systemSpan = twoStaves ? lineGap * 10.8 : lineGap * 4.0
        let trebleTopY = max(lineGap * 2.2, (h - systemSpan) / 2.0)
        let bassTopY = trebleTopY + lineGap * 6.8

        func yForStaffPos(_ staff: Int, _ pos: Int) -> CGFloat {
            if twoStaves && staff == 2 {
                return bassTopY + CGFloat(bassTopPos - pos) * halfStep
            } else {
                return trebleTopY + CGFloat(trebleTopPos - pos) * halfStep
            }
        }

        let leftMargin = max(12, w * 0.024)
        let rightMargin = max(leftMargin + 40, w - leftMargin)
        let staffTopY = trebleTopY
        let staffBottomY = twoStaves ? bassTopY + 4 * lineGap : trebleTopY + 4 * lineGap

        let measures = score.measures
        let totalMeasures = measures.count
        let activeMeasure: ScoreMeasure? = totalMeasures > 0 ? measures[safeCurrentIdx] : nil
        let clampedStart = totalMeasures > 0 ? max(0, min(totalMeasures - 1, startMeasureIndex)) : 0
        let clampedEnd = totalMeasures > 0 ? max(clampedStart, min(totalMeasures - 1, endMeasureIndex)) : -1

        let headerFifths = max(-7, min(7, activeMeasure?.fifths ?? score.initialFifths))
        let headerTimeSig = activeMeasure?.timeSignature ?? score.initialTimeSignature

        let trebleH = lineGap * 6.5
        let trebleW = trebleH * (15.186 / 40.768)
        let bassH = lineGap * 3.5
        let bassW = bassH * (18.0 / 20.0)
        let clefX = leftMargin + lineGap * 0.55
        let clefMaxW = twoStaves ? max(trebleW, bassW) : trebleW

        let absFifths = abs(headerFifths)
        let keySigStartX = clefX + clefMaxW + lineGap * 0.6
        let keySigStepX = lineGap * 0.60
        let keySigEndX = absFifths > 0 ? keySigStartX + CGFloat(absFifths) * keySigStepX + lineGap * 0.35 : keySigStartX
        let timeSigW = lineGap * 1.45
        let timeSigX = keySigEndX + timeSigW * 0.5
        let headerEndX = min(w * 0.42, keySigEndX + timeSigW + lineGap * 0.7)

        let usableWidth = max(lineGap * 6, rightMargin - headerEndX)
        let showPreviewLayout = w >= 440 && totalMeasures > 1
        let barWidth = showPreviewLayout ? usableWidth * 0.68 : usableWidth

        let staffEndX: CGFloat
        if activeMeasure != nil {
            let lastBarRightX = headerEndX + CGFloat(Double(totalMeasures - 1) - animPos + 1.0) * barWidth
            staffEndX = max(headerEndX, min(rightMargin, lastBarRightX))
        } else {
            staffEndX = rightMargin
        }

        let ink = palette.onSurface
        let inkCG = ink.cgColorSafe
        let loopStartColor = palette.primary
        let loopEndColor = palette.loopEndAmber
        let hitColor = palette.hitGreen
        let missedColor = palette.missedGray
        let noteW = lineGap * MuzykMusicMetrics.noteheadWidthRatio

        // Fixed staff lines, clefs, key signature
        context.withCGContext { cg in
            cg.setStrokeColor(ink.opacity(0.76).cgColorSafe)
            cg.setLineWidth(strokeW)
            for i in 0...4 {
                let y = trebleTopY + CGFloat(i) * lineGap
                cg.move(to: CGPoint(x: leftMargin, y: y))
                cg.addLine(to: CGPoint(x: staffEndX, y: y))
                cg.strokePath()
            }
            if twoStaves {
                for i in 0...4 {
                    let y = bassTopY + CGFloat(i) * lineGap
                    cg.move(to: CGPoint(x: leftMargin, y: y))
                    cg.addLine(to: CGPoint(x: staffEndX, y: y))
                    cg.strokePath()
                }
            }
            cg.setStrokeColor(inkCG)
            cg.setLineWidth(strokeW * 1.85)
            cg.setLineCap(.round)
            cg.move(to: CGPoint(x: leftMargin, y: staffTopY))
            cg.addLine(to: CGPoint(x: leftMargin, y: staffBottomY))
            cg.strokePath()

            MusicGlyphs.trebleClef.draw(in: cg, rect: CGRect(x: clefX, y: trebleTopY - lineGap * 1.05, width: trebleW, height: trebleH), color: inkCG)
            if twoStaves {
                MusicGlyphs.bassClef.draw(in: cg, rect: CGRect(x: clefX, y: bassTopY + lineGap * 0.05, width: bassW, height: bassH), color: inkCG)
            }
            MusicNotationDrawing.drawKeySignature(
                ctx: cg, fifths: headerFifths, startX: keySigStartX, stepX: keySigStepX,
                lineGap: lineGap, twoStaves: twoStaves, yForStaffPos: yForStaffPos, color: inkCG
            )
        }

        let tsFont = Font.system(size: max(12, lineGap * 1.85), weight: .bold, design: .serif)
        context.draw(Text("\(headerTimeSig.beats)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: trebleTopY + lineGap * 1.0))
        context.draw(Text("\(headerTimeSig.beatType)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: trebleTopY + lineGap * 3.0))
        if twoStaves {
            context.draw(Text("\(headerTimeSig.beats)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: bassTopY + lineGap * 1.0))
            context.draw(Text("\(headerTimeSig.beatType)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: bassTopY + lineGap * 3.0))
        }

        guard activeMeasure != nil else { return }

        let isPartialRange = totalMeasures > 0 && (clampedStart > 0 || clampedEnd < totalMeasures - 1)
        let drawMarkers = showLoopMarkers || isPartialRange

        func alphaForMeasure(_ mIdx: Int) -> Double {
            let rel = Double(mIdx) - animPos
            let base: Double
            if rel < 0 {
                base = max(0, min(1, 1.0 + rel * 1.25))
            } else if rel <= 1.0 {
                base = showPreviewLayout ? (1.0 - 0.58 * rel) : (1.0 - 0.55 * rel)
            } else if rel <= 2.0 {
                base = showPreviewLayout ? 0.42 * max(0, min(1, 2.0 - rel)) : 0
            } else {
                base = 0
            }
            let outOfRange = isPartialRange && (mIdx < clampedStart || mIdx > clampedEnd)
            if !outOfRange { return base }
            if mIdx == safeCurrentIdx && !isPlaying { return base * 0.72 }
            return base * 0.42
        }

        var clipped = context
        clipped.clip(to: Path(CGRect(x: headerEndX, y: 0, width: max(0, rightMargin - headerEndX), height: h)))

        let minVisIdx = max(0, Int(floor(animPos)) - 1)
        let maxVisIdx = min(totalMeasures - 1, Int(ceil(animPos)) + 2)
        var allVisibleLayouts: [PracticeNoteLayout] = []
        let barNumFont = Font.system(size: max(11, lineGap * 0.85), weight: .bold)
        let badgeFont = Font.system(size: max(10, lineGap * 0.78), weight: .bold)

        for mIdx in minVisIdx...maxVisIdx {
            let measure = measures[mIdx]
            let relOffset = Double(mIdx) - animPos
            let barLeftX = headerEndX + CGFloat(relOffset) * barWidth
            let barRightX = barLeftX + barWidth
            let barAlpha = alphaForMeasure(mIdx)
            if barAlpha <= 0.01 || barRightX < headerEndX - noteW || barLeftX > rightMargin + noteW {
                continue
            }

            let innerPadLeft = lineGap * 1.45
            let innerPadRight = lineGap * 1.0
            let contentStartX = barLeftX + innerPadLeft
            let contentSpan = max(lineGap * 2, barRightX - innerPadRight - contentStartX)
            let barBeats = max(0.25, measure.durationBeats)

            func xForBeat(_ beatInBar: Double) -> CGFloat {
                let frac = max(0, min(0.96, CGFloat(beatInBar / barBeats)))
                return contentStartX + frac * contentSpan
            }

            clipped.draw(
                Text("\(measure.displayNumber)").font(barNumFont).foregroundColor(ink.opacity(0.68 * barAlpha)),
                at: CGPoint(x: barLeftX + lineGap * 0.35, y: staffTopY - lineGap * 0.95),
                anchor: .leading
            )

            let ordered = measure.notes.sorted { a, b in
                if a.startBeat != b.startBeat { return a.startBeat < b.startBeat }
                let sa = twoStaves ? a.staff : 1
                let sb = twoStaves ? b.staff : 1
                if sa != sb { return sa < sb }
                return a.staffPosition < b.staffPosition
            }

            var chordGroups: [String: [ScoreNote]] = [:]
            for ev in ordered where !ev.isRest {
                let effStaff = twoStaves ? ev.staff : 1
                let key = "\(effStaff)_\(ev.voice)_\(Int((ev.startBeat * 1000).rounded()))"
                chordGroups[key, default: []].append(ev)
            }

            let keyAlters = MusicNotationDrawing.keySigAlterMap(measure.fifths)
            var measureAccMem: [String: Int] = [:]
            var secondOffsetMap: [Int: Bool] = [:]
            var accDisplayMap: [Int: Int] = [:]
            var accColMap: [Int: Int] = [:]
            var chordStemUpMap: [Int: Bool] = [:]

            for key in chordGroups.keys.sorted() {
                guard let groupNotes = chordGroups[key] else { continue }
                let effStaff = twoStaves ? groupNotes[0].staff : 1
                let midLine = (twoStaves && effStaff == 2) ? 22 : 34
                let sortedPos = groupNotes.sorted { $0.staffPosition < $1.staffPosition }
                let avgPos = Double(sortedPos.first!.staffPosition + sortedPos.last!.staffPosition) / 2.0
                let stemUp = avgPos < Double(midLine)

                var prevPos: Int? = nil
                var prevOffset = false
                for n in sortedPos {
                    let offset = (prevPos != nil && abs(n.staffPosition - prevPos!) == 1 && !prevOffset)
                    secondOffsetMap[n.id] = offset
                    chordStemUpMap[n.id] = stemUp
                    prevPos = n.staffPosition
                    prevOffset = offset

                    let memKey = "\(effStaff)_\(n.staffPosition)"
                    let activeAlter = measureAccMem[memKey] ?? (keyAlters[n.step] ?? 0)
                    if !(n.tieStop && n.alter == activeAlter) && n.alter != activeAlter {
                        measureAccMem[memKey] = n.alter
                        accDisplayMap[n.id] = n.alter
                    }
                }
                var lastPosInCol: [Int] = []
                for n in sortedPos where accDisplayMap[n.id] != nil {
                    var col = 0
                    while col < lastPosInCol.count && abs(n.staffPosition - lastPosInCol[col]) <= 4 { col += 1 }
                    if col == lastPosInCol.count { lastPosInCol.append(n.staffPosition) } else { lastPosInCol[col] = n.staffPosition }
                    accColMap[n.id] = col
                }
            }

            func colorForNote(_ n: ScoreNote) -> Color {
                let base: Color
                if !isPlaying {
                    base = ink
                } else {
                    let st = MusicNotationDrawing.resolveNoteEvalState(note: n, noteStates: noteStates, tieRootMap: tieRootMap)
                    switch st {
                    case .hit: base = hitColor
                    case .missed: base = missedColor
                    case .pending:
                        let active = n.matchesHand(handSelection, hasTwoHands: score.hasTwoHands)
                        base = (!active && twoStaves && handSelection != .both) ? ink.opacity(0.35) : ink
                    }
                }
                return base.opacity(barAlpha)
            }

            var layouts: [PracticeNoteLayout] = []
            for n in ordered where !n.isRest {
                let effStaff = twoStaves ? n.staff : 1
                let baseX = xForBeat(n.startBeatInMeasure)
                let midLine = (twoStaves && effStaff == 2) ? 22 : 34
                let stemUp = chordStemUpMap[n.id] ?? (n.staffPosition < midLine)
                let secondShift: CGFloat = (secondOffsetMap[n.id] == true) ? (stemUp ? noteW * 0.94 : -noteW * 0.94) : 0
                let noteX = baseX + secondShift
                let noteY = yForStaffPos(effStaff, n.staffPosition)
                layouts.append(PracticeNoteLayout(
                    note: n, effectiveStaff: effStaff, x: baseX, y: noteY,
                    noteX: noteX, stemUp: stemUp, displayedAlter: accDisplayMap[n.id],
                    accidentalCol: accColMap[n.id] ?? 0
                ))
            }
            allVisibleLayouts.append(contentsOf: layouts)

            clipped.withCGContext { cg in
                // Rests
                for r in ordered where r.isRest {
                    let effStaff = twoStaves ? r.staff : 1
                    let rx = xForBeat(r.startBeatInMeasure)
                    let rAlpha = (isPlaying && !r.matchesHand(handSelection, hasTwoHands: score.hasTwoHands) && twoStaves && handSelection != .both ? 0.35 : 0.85) * barAlpha
                    let midPos = (twoStaves && effStaff == 2) ? 22 : 34
                    MusicNotationDrawing.drawRest(
                        ctx: cg, noteType: r.noteType, dotted: r.dotted, x: rx,
                        middleLineY: yForStaffPos(effStaff, midPos),
                        fourthLineY: yForStaffPos(effStaff, midPos + 2),
                        lineGap: lineGap, color: ink.opacity(rAlpha).cgColorSafe
                    )
                }

                // Ledger lines, accidentals, noteheads & dots
                for layout in layouts {
                    let n = layout.note
                    let colCG = colorForNote(n).cgColorSafe
                    MusicNotationDrawing.drawLedgerLines(
                        ctx: cg, effectiveStaff: layout.effectiveStaff, twoStaves: twoStaves,
                        pos: n.staffPosition, centerX: layout.noteX, noteW: noteW,
                        strokeW: strokeW, color: ink.opacity(0.78 * barAlpha).cgColorSafe,
                        yForStaffPos: yForStaffPos
                    )
                    if let acc = layout.displayedAlter {
                        let accX = layout.x - noteW * 1.15 - CGFloat(layout.accidentalCol) * (lineGap * 0.82)
                        MusicNotationDrawing.drawAccidental(
                            ctx: cg, alter: acc, centerX: accX, centerY: layout.y,
                            lineGap: lineGap, color: colCG
                        )
                    }
                    MusicNotationDrawing.drawNotehead(
                        ctx: cg, noteType: n.noteType, centerX: layout.noteX,
                        centerY: layout.y, lineGap: lineGap, color: colCG
                    )
                    if n.dotted {
                        let dotY = (n.staffPosition % 2 == 0) ? layout.y - halfStep * 0.45 : layout.y
                        let headHalfW = (n.noteType == .whole) ? lineGap * MuzykMusicMetrics.wholeNoteheadWidthRatio * 0.5 : noteW * 0.5
                        let r = lineGap * 0.16
                        cg.setFillColor(colCG)
                        cg.fillEllipse(in: CGRect(x: layout.noteX + headHalfW + lineGap * 0.35 - r, y: dotY - r, width: r * 2, height: r * 2))
                    }
                }

                // Stems, beams & flags
                drawPracticeStemsAndBeams(
                    cg: cg, measure: measure, layouts: layouts, twoStaves: twoStaves,
                    lineGap: lineGap, noteW: noteW, strokeW: strokeW, colorForNote: colorForNote
                )

                // Right barline
                if mIdx == totalMeasures - 1 {
                    cg.setStrokeColor(ink.opacity(0.75 * barAlpha).cgColorSafe)
                    cg.setLineWidth(strokeW)
                    cg.move(to: CGPoint(x: barRightX - lineGap * 0.35, y: staffTopY))
                    cg.addLine(to: CGPoint(x: barRightX - lineGap * 0.35, y: staffBottomY))
                    cg.strokePath()
                    cg.setStrokeColor(ink.opacity(0.92 * barAlpha).cgColorSafe)
                    cg.setLineWidth(strokeW * 2.1)
                    cg.move(to: CGPoint(x: barRightX, y: staffTopY))
                    cg.addLine(to: CGPoint(x: barRightX, y: staffBottomY))
                    cg.strokePath()
                } else {
                    let nextAlpha = mIdx + 1 < totalMeasures ? alphaForMeasure(mIdx + 1) : 0
                    let lineAlpha = max(0, min(0.85, 0.72 * max(barAlpha, nextAlpha)))
                    cg.setStrokeColor(ink.opacity(lineAlpha).cgColorSafe)
                    cg.setLineWidth(strokeW * 1.3)
                    cg.move(to: CGPoint(x: barRightX, y: staffTopY))
                    cg.addLine(to: CGPoint(x: barRightX, y: staffBottomY))
                    cg.strokePath()
                }
            }

            // A & B markers
            if drawMarkers {
                let badgeW = lineGap * 1.25
                let badgeH = lineGap * 1.12
                let badgeY = max(4, staffTopY - lineGap * 2.15)

                if mIdx == clampedStart {
                    clipped.stroke(
                        Path { p in
                            p.move(to: CGPoint(x: barLeftX + strokeW, y: staffTopY - lineGap * 0.9))
                            p.addLine(to: CGPoint(x: barLeftX + strokeW, y: staffBottomY + lineGap * 0.6))
                        },
                        with: .color(loopStartColor),
                        style: StrokeStyle(lineWidth: max(2.5, strokeW * 2.0), lineCap: .round)
                    )
                    let rect = CGRect(x: barLeftX + strokeW, y: badgeY, width: badgeW, height: badgeH)
                    clipped.fill(Path(roundedRect: rect, cornerRadius: badgeH * 0.25), with: .color(loopStartColor))
                    clipped.draw(Text("A").font(badgeFont).foregroundColor(.white), at: CGPoint(x: rect.midX, y: rect.midY))
                }
                if mIdx == clampedEnd {
                    clipped.stroke(
                        Path { p in
                            p.move(to: CGPoint(x: barRightX - strokeW, y: staffTopY - lineGap * 0.9))
                            p.addLine(to: CGPoint(x: barRightX - strokeW, y: staffBottomY + lineGap * 0.6))
                        },
                        with: .color(loopEndColor),
                        style: StrokeStyle(lineWidth: max(2.5, strokeW * 2.0), lineCap: .round)
                    )
                    let bLeft = max(headerEndX, barRightX - strokeW - badgeW)
                    let rect = CGRect(x: bLeft, y: badgeY, width: badgeW, height: badgeH)
                    clipped.fill(Path(roundedRect: rect, cornerRadius: badgeH * 0.25), with: .color(loopEndColor))
                    clipped.draw(Text("B").font(badgeFont).foregroundColor(Color(argbHex: 0x111827)), at: CGPoint(x: rect.midX, y: rect.midY))
                }
            }
        }

        // Ties across visible bars (full arcs + incoming stubs + full-chain green)
        clipped.withCGContext { cg in
            var pendingStarts: [String: PracticeNoteLayout] = [:]
            let orderedLayouts = allVisibleLayouts.sorted { $0.note.startBeat < $1.note.startBeat }
            for layout in orderedLayouts {
                let n = layout.note
                let key = "\(layout.effectiveStaff)_\(n.midi)"
                if n.tieStop {
                    let startLayout = pendingStarts.removeValue(forKey: key)
                    let evalState: NoteEvalState = isPlaying
                        ? MusicNotationDrawing.resolveNoteEvalState(note: n, noteStates: noteStates, tieRootMap: tieRootMap)
                        : .pending
                    let endAlpha = alphaForMeasure(n.measureIndex)
                    let tieAlpha = startLayout.map { max(alphaForMeasure($0.note.measureIndex), endAlpha) } ?? endAlpha
                    let tieCol: CGColor
                    switch evalState {
                    case .hit: tieCol = hitColor.opacity(tieAlpha).cgColorSafe
                    case .missed: tieCol = missedColor.opacity(tieAlpha).cgColorSafe
                    case .pending: tieCol = ink.opacity(min(1, 0.85 * tieAlpha)).cgColorSafe
                    }

                    let endX = layout.noteX - noteW * 0.35
                    let above: Bool
                    if let s = startLayout {
                        let midLine = (twoStaves && s.effectiveStaff == 2) ? 22 : 34
                        above = (s.note.noteType == .whole) ? (s.note.staffPosition >= midLine) : !s.stemUp
                    } else {
                        let midLine = (twoStaves && layout.effectiveStaff == 2) ? 22 : 34
                        above = (n.noteType == .whole) ? (n.staffPosition >= midLine) : !layout.stemUp
                    }

                    if let s = startLayout, (s.noteX + noteW * 0.35) >= headerEndX - noteW * 0.2 {
                        MusicNotationDrawing.drawTieArc(
                            ctx: cg, startX: s.noteX + noteW * 0.35, startY: s.y,
                            endX: endX, endY: layout.y, above: above,
                            lineGap: lineGap, strokeW: strokeW, color: tieCol
                        )
                    } else if endX > headerEndX + lineGap * 0.15 {
                        let stubStartX = max(headerEndX + lineGap * 0.08, endX - lineGap * 1.25)
                        MusicNotationDrawing.drawIncomingTieStub(
                            ctx: cg, startX: stubStartX, endX: endX, noteY: layout.y,
                            above: above, lineGap: lineGap, strokeW: strokeW, color: tieCol
                        )
                    }
                }
                if n.tieStart {
                    pendingStarts[key] = layout
                }
            }
        }
    }

    private func drawPracticeStemsAndBeams(
        cg: CGContext,
        measure: ScoreMeasure,
        layouts: [PracticeNoteLayout],
        twoStaves: Bool,
        lineGap: CGFloat,
        noteW: CGFloat,
        strokeW: CGFloat,
        colorForNote: (ScoreNote) -> Color
    ) {
        guard !layouts.isEmpty else { return }
        let stemWidth = max(1.5, min(3.0, strokeW * 1.1))
        let stemLen = lineGap * 3.5
        let stemOffset = noteW * 0.5 - stemWidth * 0.5
        let beamThickness = max(3.0, lineGap * 0.34)
        let beamGap = lineGap * 0.50
        let beatGroupSpan = (measure.timeSignature.beats % 3 == 0 && measure.timeSignature.beatType == 8) ? 1.5 : 1.0

        let byStaffVoice = Dictionary(grouping: layouts, by: { "\($0.effectiveStaff)_\($0.note.voice)" })
        var restBeatsMap: [String: [Double]] = [:]
        for r in measure.notes where r.isRest {
            let eff = twoStaves ? r.staff : 1
            restBeatsMap["\(eff)_\(r.voice)", default: []].append(r.startBeat)
        }

        struct StemAnchor {
            let startBeat: Double
            let startBeatInMeasure: Double
            let baseX: CGFloat
            let firstNote: ScoreNote
            let minY: CGFloat
            let maxY: CGFloat
            let avgPos: Double
            let noteType: NoteDurationType
            let beamCount: Int
        }

        for svKey in byStaffVoice.keys.sorted() {
            guard let svLayouts = byStaffVoice[svKey], !svLayouts.isEmpty else { continue }
            let effStaff = svLayouts[0].effectiveStaff
            let midPos = (twoStaves && effStaff == 2) ? 22 : 34
            let restBeats = restBeatsMap[svKey] ?? []

            let grouped = Dictionary(grouping: svLayouts, by: { Int(($0.note.startBeat * 1000).rounded()) })
            let anchors: [StemAnchor] = grouped.values.compactMap { chord in
                guard !chord.isEmpty else { return nil }
                let sorted = chord.sorted { $0.y < $1.y }
                let firstNote = sorted[0].note
                let minP = chord.map { $0.note.staffPosition }.min() ?? firstNote.staffPosition
                let maxP = chord.map { $0.note.staffPosition }.max() ?? firstNote.staffPosition
                return StemAnchor(
                    startBeat: firstNote.startBeat,
                    startBeatInMeasure: firstNote.startBeatInMeasure,
                    baseX: sorted[0].x,
                    firstNote: firstNote,
                    minY: sorted[0].y,
                    maxY: sorted[sorted.count - 1].y,
                    avgPos: Double(minP + maxP) / 2.0,
                    noteType: firstNote.noteType,
                    beamCount: MusicNotationDrawing.beamCountFor(firstNote.noteType)
                )
            }.sorted { $0.startBeat < $1.startBeat }

            var i = 0
            while i < anchors.count {
                let anchor = anchors[i]
                if anchor.noteType == .whole { i += 1; continue }
                if anchor.beamCount == 0 {
                    let stemUp = anchor.avgPos < Double(midPos)
                    let sx = stemUp ? anchor.baseX + stemOffset : anchor.baseX - stemOffset
                    let tipY = stemUp ? anchor.minY - stemLen : anchor.maxY + stemLen
                    let startY = stemUp ? anchor.maxY - lineGap * 0.16 : anchor.minY + lineGap * 0.16
                    cg.setStrokeColor(colorForNote(anchor.firstNote).cgColorSafe)
                    cg.setLineWidth(stemWidth)
                    cg.setLineCap(.round)
                    cg.move(to: CGPoint(x: sx, y: startY))
                    cg.addLine(to: CGPoint(x: sx, y: tipY))
                    cg.strokePath()
                    i += 1
                    continue
                }

                var group = [anchor]
                let bucket = Int(floor((anchor.startBeatInMeasure + 0.001) / beatGroupSpan))
                var j = i + 1
                while j < anchors.count {
                    let cand = anchors[j]
                    if cand.beamCount == 0 { break }
                    let candBucket = Int(floor((cand.startBeatInMeasure + 0.001) / beatGroupSpan))
                    if candBucket != bucket { break }
                    let prevBeat = group.last!.startBeat
                    if restBeats.contains(where: { $0 > prevBeat + 0.001 && $0 < cand.startBeat - 0.001 }) { break }
                    group.append(cand)
                    j += 1
                }

                if group.count == 1 {
                    let stemUp = anchor.avgPos < Double(midPos)
                    let sx = stemUp ? anchor.baseX + stemOffset : anchor.baseX - stemOffset
                    let tipY = stemUp ? anchor.minY - stemLen : anchor.maxY + stemLen
                    let extra: CGFloat = anchor.beamCount >= 3 ? (stemUp ? -lineGap * 0.52 : lineGap * 0.60) : 0
                    let startY = stemUp ? anchor.maxY - lineGap * 0.16 : anchor.minY + lineGap * 0.16
                    let colCG = colorForNote(anchor.firstNote).cgColorSafe
                    cg.setStrokeColor(colCG)
                    cg.setLineWidth(stemWidth)
                    cg.setLineCap(.round)
                    cg.move(to: CGPoint(x: sx, y: startY))
                    cg.addLine(to: CGPoint(x: sx, y: tipY + extra))
                    cg.strokePath()
                    MusicNotationDrawing.drawFlag(
                        ctx: cg, stemX: sx, tipY: tipY, stemUp: stemUp,
                        flagCount: anchor.beamCount, lineGap: lineGap, stemWidth: stemWidth, color: colCG
                    )
                } else {
                    let groupAvg = group.reduce(0.0) { $0 + $1.avgPos } / Double(group.count)
                    let stemUp = groupAvg < Double(midPos)
                    let x0 = stemUp ? group.first!.baseX + stemOffset : group.first!.baseX - stemOffset
                    let x1 = stemUp ? group.last!.baseX + stemOffset : group.last!.baseX - stemOffset
                    let rawY0 = stemUp ? group.first!.minY - stemLen : group.first!.maxY + stemLen
                    let rawY1 = stemUp ? group.last!.minY - stemLen : group.last!.maxY + stemLen
                    let dx = max(1.0, x1 - x0)
                    let dy = max(-lineGap * 1.4, min(lineGap * 1.4, rawY1 - rawY0))
                    var y0 = rawY0
                    var y1 = rawY0 + dy

                    let minClear = lineGap * 2.45
                    for a in group {
                        let sx = stemUp ? a.baseX + stemOffset : a.baseX - stemOffset
                        let t = max(0, min(1, (sx - x0) / dx))
                        let beamY = y0 + (y1 - y0) * t
                        if stemUp {
                            let need = a.minY - minClear
                            if beamY > need { let s = beamY - need; y0 -= s; y1 -= s }
                        } else {
                            let need = a.maxY + minClear
                            if beamY < need { let s = need - beamY; y0 += s; y1 += s }
                        }
                    }

                    for a in group {
                        let sx = stemUp ? a.baseX + stemOffset : a.baseX - stemOffset
                        let t = max(0, min(1, (sx - x0) / dx))
                        let tipY = y0 + (y1 - y0) * t
                        let startY = stemUp ? a.maxY - lineGap * 0.16 : a.minY + lineGap * 0.16
                        cg.setStrokeColor(colorForNote(a.firstNote).cgColorSafe)
                        cg.setLineWidth(stemWidth)
                        cg.setLineCap(.round)
                        cg.move(to: CGPoint(x: sx, y: startY))
                        cg.addLine(to: CGPoint(x: sx, y: tipY))
                        cg.strokePath()
                    }

                    let maxBeams = group.map { $0.beamCount }.max() ?? 1
                    let dirSign: CGFloat = stemUp ? 1.0 : -1.0
                    let primaryBeamCG = colorForNote(group[0].firstNote).cgColorSafe
                    cg.setLineCap(.butt)
                    for level in 0..<maxBeams {
                        let offY = CGFloat(level) * beamGap * dirSign
                        if level == 0 {
                            cg.setStrokeColor(primaryBeamCG)
                            cg.setLineWidth(beamThickness)
                            cg.move(to: CGPoint(x: x0, y: y0 + offY))
                            cg.addLine(to: CGPoint(x: x1, y: y1 + offY))
                            cg.strokePath()
                        } else {
                            var idx = 0
                            while idx < group.count {
                                if group[idx].beamCount <= level { idx += 1; continue }
                                var endRun = idx
                                while endRun + 1 < group.count && group[endRun + 1].beamCount > level { endRun += 1 }
                                let xs = stemUp ? group[idx].baseX + stemOffset : group[idx].baseX - stemOffset
                                let xe: CGFloat
                                if idx == endRun {
                                    let stub = noteW * 0.85
                                    xe = idx == 0 ? xs + stub : xs - stub
                                } else {
                                    xe = stemUp ? group[endRun].baseX + stemOffset : group[endRun].baseX - stemOffset
                                }
                                let ts = max(0, min(1, (xs - x0) / dx))
                                let te = max(0, min(1, (xe - x0) / dx))
                                cg.setStrokeColor(colorForNote(group[idx].firstNote).cgColorSafe)
                                cg.setLineWidth(beamThickness * 0.88)
                                cg.move(to: CGPoint(x: xs, y: y0 + (y1 - y0) * ts + offY))
                                cg.addLine(to: CGPoint(x: xe, y: y0 + (y1 - y0) * te + offY))
                                cg.strokePath()
                                idx = endRun + 1
                            }
                        }
                    }
                }
                i = j
            }
        }
    }
}
