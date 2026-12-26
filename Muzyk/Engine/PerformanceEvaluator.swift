import Foundation

struct TrainingStep: Equatable {
    let measureIndex: Int
    let startBeat: Double
    let notes: [ScoreNote]
    let requiredMidis: Set<Int>
}

struct TrainingSnapshot: Equatable {
    let currentMeasureIndex: Int
    let endMeasureIndex: Int
    let currentStepIndexInMeasure: Int
    let totalStepsInMeasure: Int
    let currentStepRequiredMidis: Set<Int>
    let satisfiedMidisInCurrentStep: Set<Int>
    let noteStates: [Int: NoteEvalState]
    let completedMeasuresCount: Int
    let isFinished: Bool
}

struct NormalSnapshot: Equatable {
    let noteStates: [Int: NoteEvalState]
    let hitCount: Int
    let missedCount: Int
    let pendingCount: Int
    let totalTargetNotes: Int
    let extraWrongHits: Int
    let currentPercent: Int
}

struct CalibrationResult: Equatable {
    let medianMs: Int64
    let avgMs: Int64
    let recommendedToleranceMs: Int
}

enum CalibrationCalculator {
    static func computeFromTrialsMs(_ trialsMs: [Int64]) -> CalibrationResult {
        let cleaned = trialsMs.map { max(60, min(800, $0)) }.sorted()
        guard !cleaned.isEmpty else {
            return CalibrationResult(medianMs: 240, avgMs: 240, recommendedToleranceMs: 240)
        }
        let mid = cleaned.count / 2
        let median: Int64 = (cleaned.count % 2 == 1)
            ? cleaned[mid]
            : (cleaned[mid - 1] + cleaned[mid]) / 2
        let avg = cleaned.reduce(0, +) / Int64(cleaned.count)
        let recommended = max(200, min(380, Int((Double(median) * 0.90).rounded())))
        return CalibrationResult(medianMs: median, avgMs: avg, recommendedToleranceMs: recommended)
    }
}

final class PerformanceEvaluator {
    static let defaultHitWindowMs: Int64 = 200
    static let extraWrongHitPenaltyWeight: Double = 1.0
    static let simultaneousBeatEpsilon: Double = 0.02
    private static let minHitWindowMs: Int64 = 180
    private static let maxHitWindowMs: Int64 = 220

    let score: ParsedScore
    let hitWindowMs: Int64
    private let lock = NSLock()

    // Training mode state
    private var trainingHand: HandSelection = .both
    private var trainingStartMeasure: Int = 0
    private var trainingEndMeasure: Int = 0
    private var trainingStepsByMeasure: [Int: [TrainingStep]] = [:]
    private var trainingNoteStates: [Int: NoteEvalState] = [:]
    private var trainingCurrentMeasure: Int = 0
    private var trainingCurrentStepIndex: Int = 0
    private var trainingSatisfiedMidis: Set<Int> = []
    private var trainingFinished: Bool = true

    // Normal mode state
    private var normalHand: HandSelection = .both
    private var normalBpmScale: Float = 1.0
    private var normalStartMeasure: Int = 0
    private var normalEndMeasure: Int = 0
    private var normalTargetNotes: [ScoreNote] = []
    private var normalNoteStates: [Int: NoteEvalState] = [:]
    private var extraWrongHits: Int = 0
    private var normalEarlyWindowMs: Int64
    private var normalLateWindowMs: Int64
    private var normalTimingOffsetMs: Int64 = 0

    init(score: ParsedScore, hitWindowMs: Int64 = PerformanceEvaluator.defaultHitWindowMs) {
        self.score = score
        let clamped = max(Self.minHitWindowMs, min(Self.maxHitWindowMs, hitWindowMs))
        self.hitWindowMs = clamped
        self.normalEarlyWindowMs = clamped
        self.normalLateWindowMs = clamped
        self.trainingEndMeasure = max(0, score.measures.count - 1)
        self.normalEndMeasure = max(0, score.measures.count - 1)
    }

    func configureTiming(earlyWindowMs: Int64, lateWindowMs: Int64, timingOffsetMs: Int64 = 0) {
        lock.lock(); defer { lock.unlock() }
        normalEarlyWindowMs = max(180, min(460, earlyWindowMs))
        normalLateWindowMs = max(180, min(400, lateWindowMs))
        normalTimingOffsetMs = max(-250, min(250, timingOffsetMs))
    }

    private func signedBeatToMs(_ beat: Double, bpmScale: Float) -> Int64 {
        if beat >= 0.0 { return score.beatToMs(beat, bpmScale: bpmScale) }
        let scale = Double(max(0.25, min(2.5, bpmScale)))
        let msPerQuarter = 60_000.0 / (Double(max(30, score.baseBpm)) * scale)
        return Int64((beat * msPerQuarter).rounded())
    }

    func targetNotesFor(hand: HandSelection, startMeasureIndex: Int, endMeasureIndex: Int) -> [ScoreNote] {
        guard !score.measures.isEmpty else { return [] }
        let (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endMeasureIndex)
        return score.playableNotes
            .filter { note in
                note.isPlayableAttack &&
                    note.matchesHand(hand, hasTwoHands: score.hasTwoHands) &&
                    note.measureIndex >= clampedStart &&
                    note.measureIndex <= clampedEnd
            }
            .sorted { a, b in
                if a.startBeat != b.startBeat { return a.startBeat < b.startBeat }
                return a.id < b.id
            }
    }

    // MARK: - Training Mode

    func startTraining(hand: HandSelection, startMeasureIndex: Int = 0, endMeasureIndex: Int? = nil) -> TrainingSnapshot {
        lock.lock(); defer { lock.unlock() }
        let endIdx = endMeasureIndex ?? max(0, score.measures.count - 1)
        let (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endIdx)
        trainingHand = hand
        trainingStartMeasure = clampedStart
        trainingEndMeasure = clampedEnd

        let targetNotes = targetNotesFor(hand: hand, startMeasureIndex: clampedStart, endMeasureIndex: clampedEnd)
        trainingNoteStates.removeAll(keepingCapacity: true)
        for note in targetNotes {
            trainingNoteStates[note.id] = .pending
        }

        let notesByMeasure = Dictionary(grouping: targetNotes, by: { $0.measureIndex })
        var stepsMap: [Int: [TrainingStep]] = [:]
        if clampedStart <= clampedEnd {
            for m in clampedStart...clampedEnd {
                if let mNotes = notesByMeasure[m], !mNotes.isEmpty {
                    stepsMap[m] = groupIntoTrainingSteps(measureIndex: m, notes: mNotes)
                }
            }
        }
        trainingStepsByMeasure = stepsMap
        trainingSatisfiedMidis.removeAll(keepingCapacity: true)
        trainingCurrentStepIndex = 0
        positionTrainingAtOrAfter(clampedStart)
        return buildTrainingSnapshotLocked()
    }

    func jumpTrainingToMeasure(_ measureIndex: Int) -> TrainingSnapshot {
        lock.lock(); defer { lock.unlock() }
        let clampedTarget = max(trainingStartMeasure, min(trainingEndMeasure, measureIndex))
        trainingSatisfiedMidis.removeAll(keepingCapacity: true)
        trainingCurrentStepIndex = 0
        if clampedTarget <= trainingEndMeasure {
            for m in clampedTarget...trainingEndMeasure {
                for step in trainingStepsByMeasure[m] ?? [] {
                    for note in step.notes {
                        trainingNoteStates[note.id] = .pending
                    }
                }
            }
        }
        positionTrainingAtOrAfter(clampedTarget)
        return buildTrainingSnapshotLocked()
    }

    func onTrainingNoteOn(midi: Int) -> TrainingSnapshot {
        lock.lock(); defer { lock.unlock() }
        guard !trainingFinished else { return buildTrainingSnapshotLocked() }
        let stepsInMeasure = trainingStepsByMeasure[trainingCurrentMeasure] ?? []
        guard trainingCurrentStepIndex < stepsInMeasure.count else {
            return buildTrainingSnapshotLocked()
        }
        let currentStep = stepsInMeasure[trainingCurrentStepIndex]
        guard currentStep.requiredMidis.contains(midi) else {
            return buildTrainingSnapshotLocked()
        }

        trainingSatisfiedMidis.insert(midi)
        for note in currentStep.notes where note.midi == midi {
            trainingNoteStates[note.id] = .hit
        }

        if currentStep.requiredMidis.isSubset(of: trainingSatisfiedMidis) {
            trainingSatisfiedMidis.removeAll(keepingCapacity: true)
            let nextStepIndex = trainingCurrentStepIndex + 1
            if nextStepIndex < stepsInMeasure.count {
                trainingCurrentStepIndex = nextStepIndex
            } else {
                trainingCurrentStepIndex = 0
                if let nextMeasure = findNextNonEmptyMeasure(from: trainingCurrentMeasure + 1) {
                    trainingCurrentMeasure = nextMeasure
                } else {
                    trainingFinished = true
                }
            }
        }
        return buildTrainingSnapshotLocked()
    }

    func trainingSnapshot() -> TrainingSnapshot {
        lock.lock(); defer { lock.unlock() }
        return buildTrainingSnapshotLocked()
    }

    // MARK: - Normal Mode

    func startNormal(
        hand: HandSelection,
        bpmScale: Float = 1.0,
        startMeasureIndex: Int = 0,
        endMeasureIndex: Int? = nil
    ) -> NormalSnapshot {
        lock.lock(); defer { lock.unlock() }
        let endIdx = endMeasureIndex ?? max(0, score.measures.count - 1)
        let (clampedStart, clampedEnd) = clampMeasureRange(startMeasureIndex, endIdx)
        normalHand = hand
        normalBpmScale = bpmScale
        normalStartMeasure = clampedStart
        normalEndMeasure = clampedEnd
        normalTargetNotes = targetNotesFor(hand: hand, startMeasureIndex: clampedStart, endMeasureIndex: clampedEnd)
        normalNoteStates.removeAll(keepingCapacity: true)
        for note in normalTargetNotes {
            normalNoteStates[note.id] = .pending
        }
        extraWrongHits = 0
        return buildNormalSnapshotLocked()
    }

    func onNormalNoteOn(midi: Int, playheadBeat: Double) -> NormalSnapshot {
        lock.lock(); defer { lock.unlock() }
        let evalTimeMs = signedBeatToMs(playheadBeat, bpmScale: normalBpmScale) + normalTimingOffsetMs
        var bestMatch: ScoreNote?
        for note in normalTargetNotes {
            guard normalNoteStates[note.id] == .pending, note.midi == midi else { continue }
            let deltaMs = evalTimeMs - score.beatToMs(note.startBeat, bpmScale: normalBpmScale)
            if deltaMs >= -normalEarlyWindowMs && deltaMs <= normalLateWindowMs {
                bestMatch = note
                break // normalTargetNotes is already sorted by (startBeat, id)
            }
        }
        if let matched = bestMatch {
            normalNoteStates[matched.id] = .hit
        } else {
            extraWrongHits += 1
        }
        return buildNormalSnapshotLocked()
    }

    func updateNormalPlayhead(_ playheadBeat: Double) -> NormalSnapshot {
        lock.lock(); defer { lock.unlock() }
        let evalTimeMs = signedBeatToMs(playheadBeat, bpmScale: normalBpmScale) + normalTimingOffsetMs
        for note in normalTargetNotes where normalNoteStates[note.id] == .pending {
            let noteTimeMs = score.beatToMs(note.startBeat, bpmScale: normalBpmScale)
            if evalTimeMs > noteTimeMs + normalLateWindowMs {
                normalNoteStates[note.id] = .missed
            }
        }
        return buildNormalSnapshotLocked()
    }

    func finishNormal(catalog: CatalogData, beforeProgress: [String: SongProgress]) -> PerformanceResult {
        let snapshot: NormalSnapshot
        let hand: HandSelection
        let bpmScale: Float
        let startMeasure: Int
        let endMeasure: Int
        lock.lock()
        for note in normalTargetNotes where normalNoteStates[note.id] == .pending {
            normalNoteStates[note.id] = .missed
        }
        snapshot = buildNormalSnapshotLocked()
        hand = normalHand
        bpmScale = normalBpmScale
        startMeasure = normalStartMeasure
        endMeasure = normalEndMeasure
        lock.unlock()

        return ProgressionRules.buildPerformanceResult(
            catalog: catalog,
            songId: score.songId,
            percent: snapshot.currentPercent,
            hitCount: snapshot.hitCount,
            totalNotes: snapshot.totalTargetNotes,
            extraWrongHits: snapshot.extraWrongHits,
            mode: .normal,
            hand: hand,
            hasTwoHands: score.hasTwoHands,
            bpmScale: bpmScale,
            startMeasureIndex: startMeasure,
            endMeasureIndex: endMeasure,
            totalMeasures: score.measures.count,
            beforeProgress: beforeProgress
        )
    }

    func normalSnapshot() -> NormalSnapshot {
        lock.lock(); defer { lock.unlock() }
        return buildNormalSnapshotLocked()
    }

    // MARK: - Internal helpers

    private func buildTrainingSnapshotLocked() -> TrainingSnapshot {
        let stepsInCurrent = trainingFinished ? [] : (trainingStepsByMeasure[trainingCurrentMeasure] ?? [])
        let currentStep = (!trainingFinished && trainingCurrentStepIndex < stepsInCurrent.count)
            ? stepsInCurrent[trainingCurrentStepIndex]
            : nil
        return TrainingSnapshot(
            currentMeasureIndex: trainingCurrentMeasure,
            endMeasureIndex: trainingEndMeasure,
            currentStepIndexInMeasure: trainingFinished ? 0 : trainingCurrentStepIndex,
            totalStepsInMeasure: stepsInCurrent.count,
            currentStepRequiredMidis: currentStep?.requiredMidis ?? [],
            satisfiedMidisInCurrentStep: trainingFinished ? [] : trainingSatisfiedMidis,
            noteStates: trainingNoteStates,
            completedMeasuresCount: countCompletedNonEmptyMeasures(),
            isFinished: trainingFinished
        )
    }

    private func buildNormalSnapshotLocked() -> NormalSnapshot {
        var hitCount = 0
        var missedCount = 0
        var pendingCount = 0
        for state in normalNoteStates.values {
            switch state {
            case .hit: hitCount += 1
            case .missed: missedCount += 1
            case .pending: pendingCount += 1
            }
        }
        let total = normalTargetNotes.count
        let percent: Int
        if total == 0 {
            percent = (extraWrongHits == 0) ? 100 : 0
        } else {
            let numerator = Double(hitCount) - Double(extraWrongHits) * Self.extraWrongHitPenaltyWeight
            let raw = max(0, min(100, Int(((numerator / Double(total)) * 100.0).rounded())))
            percent = (hitCount < total || extraWrongHits > 0) ? min(raw, 99) : raw
        }
        return NormalSnapshot(
            noteStates: normalNoteStates,
            hitCount: hitCount,
            missedCount: missedCount,
            pendingCount: pendingCount,
            totalTargetNotes: total,
            extraWrongHits: extraWrongHits,
            currentPercent: percent
        )
    }

    private func clampMeasureRange(_ start: Int, _ end: Int) -> (Int, Int) {
        let maxMeasure = max(0, score.measures.count - 1)
        let clampedStart = max(0, min(maxMeasure, start))
        let clampedEnd = max(clampedStart, min(maxMeasure, end))
        return (clampedStart, clampedEnd)
    }

    private func groupIntoTrainingSteps(measureIndex: Int, notes: [ScoreNote]) -> [TrainingStep] {
        guard !notes.isEmpty else { return [] }
        var steps: [TrainingStep] = []
        var currentGroup: [ScoreNote] = []
        var anchorBeat = notes[0].startBeat

        for note in notes {
            if currentGroup.isEmpty {
                currentGroup.append(note)
                anchorBeat = note.startBeat
            } else if abs(note.startBeat - anchorBeat) <= Self.simultaneousBeatEpsilon {
                currentGroup.append(note)
            } else {
                steps.append(TrainingStep(
                    measureIndex: measureIndex,
                    startBeat: anchorBeat,
                    notes: currentGroup,
                    requiredMidis: Set(currentGroup.map { $0.midi })
                ))
                currentGroup = [note]
                anchorBeat = note.startBeat
            }
        }
        if !currentGroup.isEmpty {
            steps.append(TrainingStep(
                measureIndex: measureIndex,
                startBeat: anchorBeat,
                notes: currentGroup,
                requiredMidis: Set(currentGroup.map { $0.midi })
            ))
        }
        return steps
    }

    private func findNextNonEmptyMeasure(from start: Int) -> Int? {
        guard start <= trainingEndMeasure else { return nil }
        for m in start...trainingEndMeasure {
            if let steps = trainingStepsByMeasure[m], !steps.isEmpty {
                return m
            }
        }
        return nil
    }

    private func positionTrainingAtOrAfter(_ fromMeasure: Int) {
        if let next = findNextNonEmptyMeasure(from: fromMeasure) {
            trainingCurrentMeasure = next
            trainingCurrentStepIndex = 0
            trainingFinished = false
        } else {
            trainingCurrentMeasure = trainingEndMeasure
            trainingCurrentStepIndex = 0
            trainingFinished = true
        }
    }

    private func countCompletedNonEmptyMeasures() -> Int {
        var count = 0
        for (_, steps) in trainingStepsByMeasure where !steps.isEmpty {
            let allHit = steps.allSatisfy { step in
                step.notes.allSatisfy { trainingNoteStates[$0.id] == .hit }
            }
            if allHit { count += 1 }
        }
        return count
    }
}
