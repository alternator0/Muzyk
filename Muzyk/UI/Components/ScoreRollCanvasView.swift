import SwiftUI

private struct RollNoteLayout {
    let note: ScoreNote
    let effectiveStaff: Int
    let x: CGFloat
    let y: CGFloat
    let noteX: CGFloat
    let stemUp: Bool
    let displayedAlter: Int?
    let accidentalCol: Int
}

private struct RollTiePair {
    let startNote: ScoreNote?
    let endNote: ScoreNote
    let startX: CGFloat
    let startY: CGFloat
    let endX: CGFloat
    let endY: CGFloat
    let above: Bool
    let isIncomingStub: Bool
}

/// Smooth 60/120 FPS scrolling sheet-music roll shared by Tryb Normalny and Odsłuch.
/// Uses Bravura SMuFL glyphs, full-chain tie coloring, incoming tie stubs, A–B markers,
/// and stopped-only horizontal scrubbing.
struct ScoreRollCanvasView: View {
    @Environment(\.muzykPalette) private var palette

    let score: ParsedScore
    let currentBeatProvider: () -> Double
    let isPlaying: Bool
    let previewBeat: Double
    let noteStates: [Int: NoteEvalState]
    let handSelection: HandSelection
    let startMeasureIndex: Int
    let endMeasureIndex: Int
    let showLoopMarkers: Bool
    let onScrubBeat: ((Double) -> Void)?

    @State private var dragStartBeat: Double? = nil
    @State private var draggingStrip: Bool = false

    private var tieRootMap: [Int: Int] {
        MusicNotationDrawing.buildTieChainRootMap(score: score)
    }

    var body: some View {
        let localTieMap = tieRootMap
        GeometryReader { geo in
            TimelineView(.animation(minimumInterval: 1.0 / 60.0, paused: !isPlaying)) { _ in
                let activeBeat = isPlaying ? currentBeatProvider() : previewBeat
                Canvas { context, size in
                    drawRoll(
                        context: context,
                        size: size,
                        activeBeat: activeBeat,
                        tieRootMap: localTieMap
                    )
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 4)
                    .onChanged { value in
                        guard !isPlaying, let scrub = onScrubBeat, !score.measures.isEmpty else { return }
                        if dragStartBeat == nil {
                            dragStartBeat = previewBeat
                            draggingStrip = value.startLocation.y >= geo.size.height * 0.84
                        }
                        let w = max(1, geo.size.width)
                        let h = max(1, geo.size.height)
                        let twoStaves = score.hasTwoHands
                        let minLG: CGFloat = twoStaves ? 8 : 10
                        let maxLG: CGFloat = twoStaves ? 15 : 18
                        let heightLim = twoStaves ? h / 16.5 : h / 10.5
                        let lineGap = max(minLG, min(maxLG, heightLim))
                        let pxPerBeat = max(lineGap * 4.4, 44.0)

                        let targetBeat: Double
                        if draggingStrip {
                            let leftPad = w * 0.06
                            let rightPad = w * 0.94
                            let frac = max(0, min(1, Double((value.location.x - leftPad) / max(1, rightPad - leftPad))))
                            targetBeat = frac * score.totalBeats
                        } else {
                            let base = dragStartBeat ?? previewBeat
                            targetBeat = max(0, min(score.totalBeats, base - Double(value.translation.width / pxPerBeat)))
                        }
                        scrub(targetBeat)
                    }
                    .onEnded { _ in
                        dragStartBeat = nil
                        draggingStrip = false
                    }
            )
        }
        .background(
            RoundedRectangle(cornerRadius: 16)
                .fill(palette.surfaceContainerLow)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func drawRoll(
        context: GraphicsContext,
        size: CGSize,
        activeBeat: Double,
        tieRootMap: [Int: Int]
    ) {
        let w = size.width
        let h = size.height
        guard w > 2, h > 2 else { return }

        let twoStaves = score.hasTwoHands
        let minLG: CGFloat = twoStaves ? 8 : 10
        let maxLG: CGFloat = twoStaves ? 15 : 18
        let heightLim = twoStaves ? h / 16.5 : h / 10.5
        let lineGap = max(minLG, min(maxLG, heightLim))
        let halfStep = lineGap / 2.0
        let strokeW = max(1.4, min(3.2, lineGap * 0.095))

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

        let leftMargin = max(10, w * 0.02)
        let rightMargin = max(leftMargin + 40, w - leftMargin)
        let staffTopY = trebleTopY
        let staffBottomY = twoStaves ? bassTopY + 4 * lineGap : trebleTopY + 4 * lineGap

        // Fixed left header geometry
        let trebleH = lineGap * 6.5
        let trebleW = trebleH * (15.186 / 40.768)
        let bassH = lineGap * 3.5
        let bassW = bassH * (18.0 / 20.0)
        let clefX = leftMargin + lineGap * 0.55
        let clefMaxW = twoStaves ? max(trebleW, bassW) : trebleW

        let clampedFifths = max(-7, min(7, score.initialFifths))
        let absFifths = abs(clampedFifths)
        let keySigStartX = clefX + clefMaxW + lineGap * 0.55
        let keySigStepX = lineGap * 0.58
        let keySigEndX = absFifths > 0 ? keySigStartX + CGFloat(absFifths) * keySigStepX + lineGap * 0.35 : keySigStartX

        let timeSigW = lineGap * 1.45
        let timeSigX = keySigEndX + timeSigW * 0.5
        let headerEndX = min(w * 0.40, keySigEndX + timeSigW + lineGap * 0.6)
        let playheadX = min(w * 0.58, max(w * 0.28, headerEndX + lineGap * 1.6))
        let pxPerBeat = max(lineGap * 4.4, 44.0)
        let noteW = lineGap * MuzykMusicMetrics.noteheadWidthRatio

        let ink = palette.onSurface
        let inkCG = ink.cgColorSafe
        let playheadColor = palette.primary
        let loopEndColor = palette.loopEndAmber
        let hitColor = palette.hitGreen
        let missedColor = palette.missedGray

        // Staff lines & fixed header glyphs
        context.withCGContext { cg in
            cg.setStrokeColor(ink.opacity(0.74).cgColorSafe)
            cg.setLineWidth(strokeW)
            for i in 0...4 {
                let y = trebleTopY + CGFloat(i) * lineGap
                cg.move(to: CGPoint(x: leftMargin, y: y))
                cg.addLine(to: CGPoint(x: rightMargin, y: y))
                cg.strokePath()
            }
            if twoStaves {
                for i in 0...4 {
                    let y = bassTopY + CGFloat(i) * lineGap
                    cg.move(to: CGPoint(x: leftMargin, y: y))
                    cg.addLine(to: CGPoint(x: rightMargin, y: y))
                    cg.strokePath()
                }
            }

            // Left connecting barline
            cg.setStrokeColor(inkCG)
            cg.setLineWidth(strokeW * 1.8)
            cg.setLineCap(.round)
            cg.move(to: CGPoint(x: leftMargin, y: staffTopY))
            cg.addLine(to: CGPoint(x: leftMargin, y: staffBottomY))
            cg.strokePath()

            // Header divider
            cg.setStrokeColor(ink.opacity(0.16).cgColorSafe)
            cg.setLineWidth(strokeW)
            cg.move(to: CGPoint(x: headerEndX, y: staffTopY - lineGap * 0.4))
            cg.addLine(to: CGPoint(x: headerEndX, y: staffBottomY + lineGap * 0.4))
            cg.strokePath()

            // Clefs
            MusicGlyphs.trebleClef.draw(in: cg, rect: CGRect(x: clefX, y: trebleTopY - lineGap * 1.05, width: trebleW, height: trebleH), color: inkCG)
            if twoStaves {
                MusicGlyphs.bassClef.draw(in: cg, rect: CGRect(x: clefX, y: bassTopY + lineGap * 0.05, width: bassW, height: bassH), color: inkCG)
            }

            // Key Signature
            MusicNotationDrawing.drawKeySignature(
                ctx: cg, fifths: clampedFifths, startX: keySigStartX, stepX: keySigStepX,
                lineGap: lineGap, twoStaves: twoStaves, yForStaffPos: yForStaffPos, color: inkCG
            )
        }

        // Time signature digits
        let tsFont = Font.system(size: max(12, lineGap * 1.85), weight: .bold, design: .serif)
        let ts = score.initialTimeSignature
        context.draw(Text("\(ts.beats)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: trebleTopY + lineGap * 1.0))
        context.draw(Text("\(ts.beatType)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: trebleTopY + lineGap * 3.0))
        if twoStaves {
            context.draw(Text("\(ts.beats)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: bassTopY + lineGap * 1.0))
            context.draw(Text("\(ts.beatType)").font(tsFont).foregroundColor(ink), at: CGPoint(x: timeSigX, y: bassTopY + lineGap * 3.0))
        }

        // Clipped scrolling notation region
        let measures = score.measures
        let totalMeasures = measures.count
        let clampedStart = totalMeasures > 0 ? max(0, min(totalMeasures - 1, startMeasureIndex)) : 0
        let clampedEnd = totalMeasures > 0 ? max(clampedStart, min(totalMeasures - 1, endMeasureIndex)) : 0
        let isPartialRange = totalMeasures > 0 && (clampedStart > 0 || clampedEnd < totalMeasures - 1)

        var clipped = context
        clipped.clip(to: Path(CGRect(x: headerEndX, y: 0, width: max(0, w - headerEndX), height: h)))

        if !measures.isEmpty {
            let rangeStartM = measures[clampedStart]
            let rangeEndM = measures[clampedEnd]
            let rangeStartX = playheadX + CGFloat(rangeStartM.startBeat - activeBeat) * pxPerBeat
            let rangeEndX = playheadX + CGFloat(rangeEndM.startBeat + rangeEndM.durationBeats - activeBeat) * pxPerBeat

            let clampedLeft = max(headerEndX, min(w, rangeStartX))
            let clampedRight = max(headerEndX, min(w, rangeEndX))
            if clampedRight > clampedLeft {
                clipped.fill(
                    Path(CGRect(x: clampedLeft, y: staffTopY - lineGap * 0.6, width: clampedRight - clampedLeft, height: (staffBottomY - staffTopY) + lineGap * 1.2)),
                    with: .color(playheadColor.opacity(0.06))
                )
            }
            if isPartialRange {
                if clampedLeft > headerEndX {
                    clipped.fill(
                        Path(CGRect(x: headerEndX, y: staffTopY - lineGap * 0.6, width: clampedLeft - headerEndX, height: (staffBottomY - staffTopY) + lineGap * 1.2)),
                        with: .color(ink.opacity(0.05))
                    )
                }
                if clampedRight < w {
                    clipped.fill(
                        Path(CGRect(x: clampedRight, y: staffTopY - lineGap * 0.6, width: w - clampedRight, height: (staffBottomY - staffTopY) + lineGap * 1.2)),
                        with: .color(ink.opacity(0.05))
                    )
                }
            }

            // A & B markers
            if isPartialRange || showLoopMarkers {
                let badgeW = lineGap * 1.35
                let badgeH = lineGap * 1.15
                let badgeY = max(4, staffTopY - lineGap * 2.15)
                let badgeFont = Font.system(size: max(10, lineGap * 0.78), weight: .bold)

                if rangeStartX >= headerEndX && rangeStartX <= w {
                    clipped.stroke(
                        Path { p in
                            p.move(to: CGPoint(x: rangeStartX, y: staffTopY - lineGap * 0.9))
                            p.addLine(to: CGPoint(x: rangeStartX, y: staffBottomY + lineGap * 0.6))
                        },
                        with: .color(playheadColor),
                        style: StrokeStyle(lineWidth: max(2.5, strokeW * 2.0), lineCap: .round)
                    )
                    let rect = CGRect(x: rangeStartX, y: badgeY, width: badgeW, height: badgeH)
                    clipped.fill(Path(roundedRect: rect, cornerRadius: badgeH * 0.25), with: .color(playheadColor))
                    clipped.draw(Text("A").font(badgeFont).foregroundColor(.white), at: CGPoint(x: rect.midX, y: rect.midY))
                }
                if rangeEndX >= headerEndX && rangeEndX <= w {
                    clipped.stroke(
                        Path { p in
                            p.move(to: CGPoint(x: rangeEndX, y: staffTopY - lineGap * 0.9))
                            p.addLine(to: CGPoint(x: rangeEndX, y: staffBottomY + lineGap * 0.6))
                        },
                        with: .color(loopEndColor),
                        style: StrokeStyle(lineWidth: max(2.5, strokeW * 2.0), lineCap: .round)
                    )
                    let bLeft = max(headerEndX, rangeEndX - badgeW)
                    let rect = CGRect(x: bLeft, y: badgeY, width: badgeW, height: badgeH)
                    clipped.fill(Path(roundedRect: rect, cornerRadius: badgeH * 0.25), with: .color(loopEndColor))
                    clipped.draw(Text("B").font(badgeFont).foregroundColor(Color(argbHex: 0x111827)), at: CGPoint(x: rect.midX, y: rect.midY))
                }
            }

            let minVisBeat = activeBeat - Double((playheadX - headerEndX + 260) / pxPerBeat)
            let maxVisBeat = activeBeat + Double((w - playheadX + 260) / pxPerBeat)
            let firstVisIdx = measures.firstIndex(where: { $0.startBeat + $0.durationBeats >= minVisBeat })
            let lastVisIdx = measures.lastIndex(where: { $0.startBeat <= maxVisBeat })

            var activeTieStarts: [String: (ScoreNote, CGPoint)] = [:]
            var tiePairs: [RollTiePair] = []

            if let fIdx = firstVisIdx, fIdx > 0 {
                for pn in measures[fIdx - 1].notes where !pn.isRest && pn.tieStart {
                    let effStaff = twoStaves ? pn.staff : 1
                    let px = playheadX + CGFloat(pn.startBeat - activeBeat) * pxPerBeat
                    let py = yForStaffPos(effStaff, pn.staffPosition)
                    activeTieStarts["\(effStaff)_\(pn.midi)"] = (pn, CGPoint(x: px, y: py))
                }
            }

            let barNumFont = Font.system(size: max(11, lineGap * 0.85), weight: .bold)

            for m in measures {
                let mEndBeat = m.startBeat + m.durationBeats
                if mEndBeat < minVisBeat || m.startBeat > maxVisBeat { continue }
                let mStartX = playheadX + CGFloat(m.startBeat - activeBeat) * pxPerBeat
                let mEndX = playheadX + CGFloat(mEndBeat - activeBeat) * pxPerBeat
                let inRange = m.index >= clampedStart && m.index <= clampedEnd
                let barAlpha: Double = inRange ? 1.0 : 0.42

                clipped.draw(
                    Text("\(m.displayNumber)").font(barNumFont).foregroundColor(ink.opacity(0.58 * barAlpha)),
                    at: CGPoint(x: mStartX + lineGap * 0.35, y: staffTopY - lineGap * 0.95),
                    anchor: .leading
                )

                let ordered = m.notes.sorted { a, b in
                    if a.startBeat != b.startBeat { return a.startBeat < b.startBeat }
                    let sa = twoStaves ? a.staff : 1
                    let sb = twoStaves ? b.staff : 1
                    if sa != sb { return sa < sb }
                    return a.staffPosition < b.staffPosition
                }

                // Group pitched notes into chords for second-offsets, accidentals, stems
                var chordGroups: [String: [ScoreNote]] = [:]
                for ev in ordered where !ev.isRest {
                    let effStaff = twoStaves ? ev.staff : 1
                    let key = "\(effStaff)_\(ev.voice)_\(Int((ev.startBeat * 1000).rounded()))"
                    chordGroups[key, default: []].append(ev)
                }

                let keyAlters = MusicNotationDrawing.keySigAlterMap(m.fifths)
                var measureAccMem: [String: Int] = [:]
                var secondOffsetMap: [Int: Bool] = [:]
                var accDisplayMap: [Int: Int] = [:]
                var accColMap: [Int: Int] = [:]
                var chordStemUpMap: [Int: Bool] = [:]

                for key in chordGroups.keys.sorted() {
                    guard let groupNotes = chordGroups[key] else { continue }
                    let effStaff = twoStaves ? groupNotes[0].staff : 1
                    let middleLine = (twoStaves && effStaff == 2) ? 22 : 34
                    let sortedPos = groupNotes.sorted { $0.staffPosition < $1.staffPosition }
                    let avgPos = Double(sortedPos.first!.staffPosition + sortedPos.last!.staffPosition) / 2.0
                    let stemUp = avgPos < Double(middleLine)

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
                    let st = MusicNotationDrawing.resolveNoteEvalState(note: n, noteStates: noteStates, tieRootMap: tieRootMap)
                    let base: Color
                    switch st {
                    case .hit: base = hitColor
                    case .missed: base = missedColor
                    case .pending:
                        let active = n.matchesHand(handSelection, hasTwoHands: score.hasTwoHands)
                        base = (!active && twoStaves && handSelection != .both) ? ink.opacity(0.35) : ink
                    }
                    return base.opacity(barAlpha)
                }

                var layouts: [RollNoteLayout] = []
                for n in ordered where !n.isRest {
                    let effStaff = twoStaves ? n.staff : 1
                    let baseX = playheadX + CGFloat(n.startBeat - activeBeat) * pxPerBeat
                    let middleLine = (twoStaves && effStaff == 2) ? 22 : 34
                    let stemUp = chordStemUpMap[n.id] ?? (n.staffPosition < middleLine)
                    let secondShift: CGFloat = (secondOffsetMap[n.id] == true) ? (stemUp ? noteW * 0.94 : -noteW * 0.94) : 0
                    let noteX = baseX + secondShift
                    let noteY = yForStaffPos(effStaff, n.staffPosition)
                    layouts.append(RollNoteLayout(
                        note: n, effectiveStaff: effStaff, x: baseX, y: noteY,
                        noteX: noteX, stemUp: stemUp, displayedAlter: accDisplayMap[n.id],
                        accidentalCol: accColMap[n.id] ?? 0
                    ))

                    let tieKey = "\(effStaff)_\(n.midi)"
                    if n.tieStop {
                        if let (sNote, sPt) = activeTieStarts.removeValue(forKey: tieKey) {
                            let above = (sNote.noteType == .whole) ? (sNote.staffPosition >= middleLine) : !stemUp
                            tiePairs.append(RollTiePair(
                                startNote: sNote, endNote: n, startX: sPt.x, startY: sPt.y,
                                endX: noteX, endY: noteY, above: above, isIncomingStub: false
                            ))
                        } else {
                            let above = (n.noteType == .whole) ? (n.staffPosition >= middleLine) : !stemUp
                            tiePairs.append(RollTiePair(
                                startNote: nil, endNote: n, startX: headerEndX, startY: noteY,
                                endX: noteX, endY: noteY, above: above, isIncomingStub: true
                            ))
                        }
                    }
                    if n.tieStart {
                        activeTieStarts[tieKey] = (n, CGPoint(x: noteX, y: noteY))
                    }
                }

                clipped.withCGContext { cg in
                    // Barlines
                    if m.index > 0 {
                        cg.setStrokeColor(ink.opacity(0.52 * barAlpha).cgColorSafe)
                        cg.setLineWidth(strokeW * 1.05)
                        cg.move(to: CGPoint(x: mStartX, y: staffTopY))
                        cg.addLine(to: CGPoint(x: mStartX, y: staffBottomY))
                        cg.strokePath()
                    }
                    if m.index == totalMeasures - 1 {
                        cg.setStrokeColor(ink.opacity(0.70 * barAlpha).cgColorSafe)
                        cg.setLineWidth(strokeW)
                        cg.move(to: CGPoint(x: mEndX - lineGap * 0.35, y: staffTopY))
                        cg.addLine(to: CGPoint(x: mEndX - lineGap * 0.35, y: staffBottomY))
                        cg.strokePath()
                        cg.setStrokeColor(ink.opacity(0.92 * barAlpha).cgColorSafe)
                        cg.setLineWidth(strokeW * 2.1)
                        cg.move(to: CGPoint(x: mEndX, y: staffTopY))
                        cg.addLine(to: CGPoint(x: mEndX, y: staffBottomY))
                        cg.strokePath()
                    }

                    // Rests
                    for r in ordered where r.isRest {
                        let effStaff = twoStaves ? r.staff : 1
                        let rx = playheadX + CGFloat(r.startBeat - activeBeat) * pxPerBeat
                        let rAlpha = (!r.matchesHand(handSelection, hasTwoHands: score.hasTwoHands) && twoStaves && handSelection != .both ? 0.35 : 0.85) * barAlpha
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
                    drawStemsAndBeams(
                        cg: cg, measure: m, layouts: layouts, twoStaves: twoStaves,
                        lineGap: lineGap, noteW: noteW, strokeW: strokeW, colorForNote: colorForNote
                    )
                }
            }

            // Ties crossing into the next measure past right viewport edge
            if !activeTieStarts.isEmpty, let lIdx = lastVisIdx, lIdx >= 0 && lIdx < totalMeasures - 1 {
                for nn in measures[lIdx + 1].notes where !nn.isRest && nn.tieStop {
                    let effStaff = twoStaves ? nn.staff : 1
                    let key = "\(effStaff)_\(nn.midi)"
                    if let (sNote, sPt) = activeTieStarts.removeValue(forKey: key) {
                        let nx = playheadX + CGFloat(nn.startBeat - activeBeat) * pxPerBeat
                        let ny = yForStaffPos(effStaff, nn.staffPosition)
                        let midLine = (twoStaves && effStaff == 2) ? 22 : 34
                        tiePairs.append(RollTiePair(
                            startNote: sNote, endNote: nn, startX: sPt.x, startY: sPt.y,
                            endX: nx, endY: ny, above: sNote.staffPosition >= midLine, isIncomingStub: false
                        ))
                    }
                }
            }

            // Draw all ties & incoming stubs
            clipped.withCGContext { cg in
                for tie in tiePairs {
                    let st = MusicNotationDrawing.resolveNoteEvalState(note: tie.endNote, noteStates: noteStates, tieRootMap: tieRootMap)
                    let tieCol: CGColor
                    switch st {
                    case .hit: tieCol = hitColor.cgColorSafe
                    case .missed: tieCol = missedColor.cgColorSafe
                    case .pending: tieCol = ink.opacity(0.82).cgColorSafe
                    }
                    let rawStartX = tie.startX + noteW * 0.35
                    let endX = tie.endX - noteW * 0.35
                    if tie.isIncomingStub || rawStartX < headerEndX {
                        if endX > headerEndX + lineGap * 0.2 {
                            let stubStartX = max(headerEndX + lineGap * 0.08, endX - lineGap * 1.25)
                            MusicNotationDrawing.drawIncomingTieStub(
                                ctx: cg, startX: stubStartX, endX: endX, noteY: tie.endY,
                                above: tie.above, lineGap: lineGap, strokeW: strokeW, color: tieCol
                            )
                        }
                    } else {
                        MusicNotationDrawing.drawTieArc(
                            ctx: cg, startX: rawStartX, startY: tie.startY, endX: endX, endY: tie.endY,
                            above: tie.above, lineGap: lineGap, strokeW: strokeW, color: tieCol
                        )
                    }
                }
            }

            // Bottom A–B progress strip
            let stripH = max(4, min(9, h * 0.032))
            let stripY = h - stripH - 4
            let stripLeft = headerEndX + lineGap * 0.4
            let stripW = max(10, rightMargin - stripLeft)
            let totBeats = max(1.0, score.totalBeats)

            clipped.fill(
                Path(roundedRect: CGRect(x: stripLeft, y: stripY, width: stripW, height: stripH), cornerRadius: stripH / 2),
                with: .color(ink.opacity(0.12))
            )
            let aBeat = measures[clampedStart].startBeat
            let bBeat = measures[clampedEnd].startBeat + measures[clampedEnd].durationBeats
            let aX = stripLeft + CGFloat(max(0, min(1, aBeat / totBeats))) * stripW
            let bX = stripLeft + CGFloat(max(0, min(1, bBeat / totBeats))) * stripW
            clipped.fill(
                Path(roundedRect: CGRect(x: aX, y: stripY, width: max(4, bX - aX), height: stripH), cornerRadius: stripH / 2),
                with: .color(playheadColor.opacity(0.38))
            )
            let curX = stripLeft + CGFloat(max(0, min(1, activeBeat / totBeats))) * stripW
            let dotR = stripH * 0.85
            clipped.fill(
                Path(ellipseIn: CGRect(x: curX - dotR, y: stripY + stripH / 2 - dotR, width: dotR * 2, height: dotR * 2)),
                with: .color(playheadColor)
            )
        }

        // Fixed vertical playhead line + triangle marker
        let phTop = staffTopY - lineGap * 0.9
        let phBottom = staffBottomY + lineGap * 0.9
        context.stroke(
            Path { p in
                p.move(to: CGPoint(x: playheadX, y: phTop))
                p.addLine(to: CGPoint(x: playheadX, y: phBottom))
            },
            with: .color(playheadColor.opacity(0.88)),
            style: StrokeStyle(lineWidth: max(2.5, min(5.0, strokeW * 1.65)), lineCap: .round)
        )
        let ms = lineGap * 0.45
        context.fill(
            Path { p in
                p.move(to: CGPoint(x: playheadX - ms, y: phTop - ms * 0.4))
                p.addLine(to: CGPoint(x: playheadX + ms, y: phTop - ms * 0.4))
                p.addLine(to: CGPoint(x: playheadX, y: phTop + ms * 0.7))
                p.closeSubpath()
            },
            with: .color(playheadColor)
        )
    }

    private func drawStemsAndBeams(
        cg: CGContext,
        measure: ScoreMeasure,
        layouts: [RollNoteLayout],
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
