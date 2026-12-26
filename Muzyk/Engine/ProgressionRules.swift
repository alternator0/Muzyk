import Foundation

/// Single source of truth for Muzyk's star, crown, unlock, confetti, and official-record rules.
enum ProgressionRules {
    static let starsToUnlockNextLevel = 3
    static let extrasVaultUnlockLevel = 10
    static let customSongIdPrefix = "custom_"

    static func starsForPercent(_ percent: Int) -> Int {
        if percent >= 90 { return 3 }
        if percent >= 80 { return 2 }
        if percent >= 70 { return 1 }
        return 0
    }

    static func confettiForOfficialPercent(_ percent: Int) -> ConfettiKind {
        if percent >= 100 { return .gold }
        if percent >= 90 { return .greenRedBlue }
        if percent >= 80 { return .redGreen }
        if percent >= 70 { return .green }
        return .none
    }

    static func isOfficialEligible(
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Bool,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int
    ) -> Bool {
        if mode != .normal { return false }
        if hasTwoHands && hand != .both { return false }
        if abs(bpmScale - 1.0) > 0.005 { return false }
        if totalMeasures <= 0 { return false }
        if startMeasureIndex != 0 || endMeasureIndex != totalMeasures - 1 { return false }
        return true
    }

    static func unrecordedReasonPl(
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Bool,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int
    ) -> String? {
        if mode != .normal { return "Tryb treningowy — wynik nie jest zapisywany" }
        if hasTwoHands && hand != .both {
            return "Granie jedną ręką — wynik pokazany podglądowo (niezapisany)"
        }
        if abs(bpmScale - 1.0) > 0.005 {
            return "Zmienione tempo — ustaw 100% tempa bazowego, aby zapisać wynik"
        }
        if startMeasureIndex != 0 || endMeasureIndex != totalMeasures - 1 {
            return "Fragment utworu — zagraj cały utwór od początku, aby zapisać wynik"
        }
        return nil
    }

    static func computeLevelsState(
        catalog: CatalogData,
        progressBySongId: [String: SongProgress]
    ) -> [LevelComputedState] {
        let sortedLevels = catalog.levels.sorted { $0.level < $1.level }
        var result: [LevelComputedState] = []
        var previousLevelPassed = true

        for (index, levelDef) in sortedLevels.enumerated() {
            let unlocked = (index == 0) || previousLevelPassed
            var progMap: [String: SongProgress] = [:]
            var totalStars = 0
            for song in levelDef.songs {
                let sp = progressBySongId[song.id] ?? SongProgress(profileId: 0, songId: song.id)
                progMap[song.id] = sp
                totalStars += sp.stars
            }
            let maxStars = levelDef.songs.count * 3

            let crown: CrownType
            if !levelDef.songs.isEmpty && levelDef.songs.allSatisfy({ (progMap[$0.id]?.bestPercent ?? 0) >= 100 }) {
                crown = .diamond
            } else if !levelDef.songs.isEmpty && levelDef.songs.allSatisfy({ (progMap[$0.id]?.stars ?? 0) >= 3 }) {
                crown = .gold
            } else {
                crown = .none
            }

            result.append(LevelComputedState(
                levelDef: levelDef,
                unlocked: unlocked,
                totalStars: totalStars,
                maxStars: maxStars,
                crown: crown,
                songProgressMap: progMap
            ))
            previousLevelPassed = unlocked && totalStars >= starsToUnlockNextLevel
        }
        return result
    }

    static func highestUnlockedLevelNumber(_ levelsState: [LevelComputedState]) -> Int {
        guard let highestUnlocked = levelsState.last(where: { $0.unlocked }) else { return 1 }
        let clearedBeyond = highestUnlocked.totalStars >= starsToUnlockNextLevel
            ? highestUnlocked.levelDef.level + 1
            : highestUnlocked.levelDef.level
        return max(highestUnlocked.levelDef.level, clearedBeyond)
    }

    static func isExtrasVaultUnlocked(_ levelsState: [LevelComputedState]) -> Bool {
        highestUnlockedLevelNumber(levelsState) >= extrasVaultUnlockLevel
    }

    /// Total stars across catalog levels & extras for mystery theme unlocks (excludes custom imports).
    static func totalStarsEarned(_ progressBySongId: [String: SongProgress]) -> Int {
        progressBySongId.values
            .filter { !$0.songId.hasPrefix(customSongIdPrefix) }
            .reduce(0) { $0 + $1.stars }
    }

    static func buildPerformanceResult(
        catalog: CatalogData,
        songId: String,
        percent: Int,
        hitCount: Int,
        totalNotes: Int,
        extraWrongHits: Int,
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Bool,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int,
        beforeProgress: [String: SongProgress]
    ) -> PerformanceResult {
        let clampedPercent = max(0, min(100, percent))
        let official = isOfficialEligible(
            mode: mode, hand: hand, hasTwoHands: hasTwoHands, bpmScale: bpmScale,
            startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex,
            totalMeasures: totalMeasures
        )
        let reason = official ? nil : unrecordedReasonPl(
            mode: mode, hand: hand, hasTwoHands: hasTwoHands, bpmScale: bpmScale,
            startMeasureIndex: startMeasureIndex, endMeasureIndex: endMeasureIndex,
            totalMeasures: totalMeasures
        )

        let prev = beforeProgress[songId]
        let prevBest = prev?.bestPercent ?? 0

        if !official {
            return PerformanceResult(
                percent: clampedPercent,
                hitCount: hitCount,
                totalNotes: totalNotes,
                extraWrongHits: extraWrongHits,
                starsEarned: 0,
                isPerfect100: false,
                isOfficialRecord: false,
                unrecordedReasonPl: reason,
                previousBestPercent: prevBest,
                isNewPersonalBest: false,
                confettiKind: .none,
                unlockedNewLevelNumber: nil,
                unlockedExtrasVault: false
            )
        }

        let starsEarned = starsForPercent(clampedPercent)
        let confetti = confettiForOfficialPercent(clampedPercent)
        let updated = SongProgress(
            profileId: prev?.profileId ?? 0,
            songId: songId,
            bestPercent: max(prevBest, clampedPercent),
            stars: max(prev?.stars ?? 0, starsEarned),
            attempts: (prev?.attempts ?? 0) + 1
        )
        var afterMap = beforeProgress
        afterMap[songId] = updated

        let beforeLevels = computeLevelsState(catalog: catalog, progressBySongId: beforeProgress)
        let afterLevels = computeLevelsState(catalog: catalog, progressBySongId: afterMap)

        let newlyUnlockedLevel = afterLevels.first(where: { afterL in
            afterL.unlocked && !beforeLevels.contains(where: { $0.levelDef.level == afterL.levelDef.level && $0.unlocked })
        })?.levelDef.level

        let beforeVault = isExtrasVaultUnlocked(beforeLevels)
        let afterVault = isExtrasVaultUnlocked(afterLevels)

        return PerformanceResult(
            percent: clampedPercent,
            hitCount: hitCount,
            totalNotes: totalNotes,
            extraWrongHits: extraWrongHits,
            starsEarned: starsEarned,
            isPerfect100: clampedPercent >= 100,
            isOfficialRecord: true,
            unrecordedReasonPl: nil,
            previousBestPercent: prevBest,
            isNewPersonalBest: clampedPercent > prevBest,
            confettiKind: confetti,
            unlockedNewLevelNumber: newlyUnlockedLevel,
            unlockedExtrasVault: !beforeVault && afterVault
        )
    }
}
