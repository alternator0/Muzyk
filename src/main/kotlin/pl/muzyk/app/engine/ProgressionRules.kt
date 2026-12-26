package pl.muzyk.app.engine

import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.ConfettiKind
import pl.muzyk.app.model.CrownType
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.LevelComputedState
import pl.muzyk.app.model.PerformanceResult
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.model.SongProgress
import kotlin.math.abs

/**
 * Single source of truth for Muzyk's star, crown, unlock, confetti, and official-record rules.
 *
 * Rules:
 * - Stars: 1★ >= 70%, 2★ >= 80%, 3★ >= 90%.
 * - Level unlock: >= 3 total stars earned in the current level unlocks the next level
 *   (e.g. 90% on 1 song, or 80%+70%, or 70%+70%+70%).
 * - Crowns: Gold = 3★ on EVERY song of the level (e.g. 9/9★), Diamond = 100% on ALL songs of the level.
 * - "Inne" Vault unlocks automatically upon reaching Level 10 (`highestUnlockedLevel >= 10`).
 * - Confetti (ONLY on official recorded runs):
 *   1★ (70-79%) -> GREEN
 *   2★ (80-89%) -> RED_GREEN
 *   3★ (90-99%) -> GREEN_RED_BLUE
 *   100%        -> GOLD
 *   < 70%       -> NONE (neutral "Spróbuj jeszcze raz" dialog, no extra confetti on level unlock!)
 * - Official record eligibility: Normal Mode + full song + 100% base tempo + BOTH hands (or single hand on 1-hand pieces).
 *   Playing 1 hand on a 2-hand piece still shows the % result, but NEVER saves it anywhere!
 */
object ProgressionRules {

    const val STARS_TO_UNLOCK_NEXT_LEVEL = 3
    const val EXTRAS_VAULT_UNLOCK_LEVEL = 10
    const val CUSTOM_SONG_ID_PREFIX = "custom_"

    fun starsForPercent(percent: Int): Int = when {
        percent >= 90 -> 3
        percent >= 80 -> 2
        percent >= 70 -> 1
        else -> 0
    }

    fun confettiForOfficialPercent(percent: Int): ConfettiKind = when {
        percent >= 100 -> ConfettiKind.GOLD
        percent >= 90 -> ConfettiKind.GREEN_RED_BLUE
        percent >= 80 -> ConfettiKind.RED_GREEN
        percent >= 70 -> ConfettiKind.GREEN
        else -> ConfettiKind.NONE
    }

    fun isOfficialEligible(
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Boolean,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int
    ): Boolean {
        if (mode != PlayMode.NORMAL) return false
        if (hasTwoHands && hand != HandSelection.BOTH) return false
        if (abs(bpmScale - 1.0f) > 0.005f) return false
        if (totalMeasures <= 0) return false
        if (startMeasureIndex != 0 || endMeasureIndex != totalMeasures - 1) return false
        return true
    }

    fun unrecordedReasonPl(
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Boolean,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int
    ): String? {
        if (mode != PlayMode.NORMAL) return "Tryb treningowy — wynik nie jest zapisywany"
        if (hasTwoHands && hand != HandSelection.BOTH) {
            return "Granie jedną ręką — wynik pokazany podglądowo (niezapisany)"
        }
        if (abs(bpmScale - 1.0f) > 0.005f) {
            return "Zmienione tempo — ustaw 100% tempa bazowego, aby zapisać wynik"
        }
        if (startMeasureIndex != 0 || endMeasureIndex != totalMeasures - 1) {
            return "Fragment utworu — zagraj cały utwór od początku, aby zapisać wynik"
        }
        return null
    }

    /**
     * Dynamically computes lock state, star totals, and crowns for every level present in `catalog`.
     */
    fun computeLevelsState(
        catalog: CatalogData,
        progressBySongId: Map<String, SongProgress>
    ): List<LevelComputedState> {
        val sortedLevels = catalog.levels.sortedBy { it.level }
        val result = mutableListOf<LevelComputedState>()
        var previousLevelPassed = true

        for ((index, levelDef) in sortedLevels.withIndex()) {
            val unlocked = (index == 0) || previousLevelPassed
            val progMap = levelDef.songs.associate { song ->
                song.id to (progressBySongId[song.id] ?: SongProgress(0L, song.id))
            }
            val totalStars = progMap.values.sumOf { it.stars }
            val maxStars = levelDef.songs.size * 3

            val crown = when {
                levelDef.songs.isNotEmpty() && levelDef.songs.all { (progMap[it.id]?.bestPercent ?: 0) >= 100 } ->
                    CrownType.DIAMOND
                levelDef.songs.isNotEmpty() && levelDef.songs.all { (progMap[it.id]?.stars ?: 0) >= 3 } ->
                    CrownType.GOLD
                else -> CrownType.NONE
            }

            result.add(
                LevelComputedState(
                    levelDef = levelDef,
                    unlocked = unlocked,
                    totalStars = totalStars,
                    maxStars = maxStars,
                    crown = crown,
                    songProgressMap = progMap
                )
            )
            previousLevelPassed = unlocked && totalStars >= STARS_TO_UNLOCK_NEXT_LEVEL
        }
        return result
    }

    fun highestUnlockedLevelNumber(levelsState: List<LevelComputedState>): Int {
        if (levelsState.isEmpty()) return 1
        val highestUnlocked = levelsState.lastOrNull { it.unlocked } ?: return 1
        // If even the final listed level already has >= 3 stars, player has cleared beyond it (e.g. clearing level 9 unlocks level 10).
        val clearedBeyond = if (highestUnlocked.totalStars >= STARS_TO_UNLOCK_NEXT_LEVEL) {
            highestUnlocked.levelDef.level + 1
        } else {
            highestUnlocked.levelDef.level
        }
        return maxOf(highestUnlocked.levelDef.level, clearedBeyond)
    }

    /** The "Inne" bonus vault unlocks automatically as soon as Level 10 is reached. */
    fun isExtrasVaultUnlocked(levelsState: List<LevelComputedState>): Boolean =
        highestUnlockedLevelNumber(levelsState) >= EXTRAS_VAULT_UNLOCK_LEVEL

    /** Total stars across ALL catalog levels AND extras for mystery theme unlocks (excludes custom imports). */
    fun totalStarsEarned(progressBySongId: Map<String, SongProgress>): Int =
        progressBySongId.values
            .filter { !it.songId.startsWith(CUSTOM_SONG_ID_PREFIX) }
            .sumOf { it.stars }

    /**
     * Evaluates a completed Normal-mode playthrough against prior progress to produce
     * the exact UI result (confetti tier, personal best flag, newly unlocked level banner, vault unlock).
     */
    fun buildPerformanceResult(
        catalog: CatalogData,
        songId: String,
        percent: Int,
        hitCount: Int,
        totalNotes: Int,
        extraWrongHits: Int,
        mode: PlayMode,
        hand: HandSelection,
        hasTwoHands: Boolean,
        bpmScale: Float,
        startMeasureIndex: Int,
        endMeasureIndex: Int,
        totalMeasures: Int,
        beforeProgress: Map<String, SongProgress>
    ): PerformanceResult {
        val clampedPercent = percent.coerceIn(0, 100)
        val official = isOfficialEligible(
            mode, hand, hasTwoHands, bpmScale, startMeasureIndex, endMeasureIndex, totalMeasures
        )
        val reason = if (official) null else unrecordedReasonPl(
            mode, hand, hasTwoHands, bpmScale, startMeasureIndex, endMeasureIndex, totalMeasures
        )

        val prev = beforeProgress[songId]
        val prevBest = prev?.bestPercent ?: 0

        if (!official) {
            return PerformanceResult(
                percent = clampedPercent,
                hitCount = hitCount,
                totalNotes = totalNotes,
                extraWrongHits = extraWrongHits,
                starsEarned = 0,
                isPerfect100 = false,
                isOfficialRecord = false,
                unrecordedReasonPl = reason,
                previousBestPercent = prevBest,
                isNewPersonalBest = false,
                confettiKind = ConfettiKind.NONE,
                unlockedNewLevelNumber = null,
                unlockedExtrasVault = false
            )
        }

        val starsEarned = starsForPercent(clampedPercent)
        val confetti = confettiForOfficialPercent(clampedPercent)
        val updatedProgress = SongProgress(
            profileId = prev?.profileId ?: 0L,
            songId = songId,
            bestPercent = maxOf(prevBest, clampedPercent),
            stars = maxOf(prev?.stars ?: 0, starsEarned),
            attempts = (prev?.attempts ?: 0) + 1
        )
        val afterMap = beforeProgress + (songId to updatedProgress)

        val beforeLevels = computeLevelsState(catalog, beforeProgress)
        val afterLevels = computeLevelsState(catalog, afterMap)

        val newlyUnlockedLevel = afterLevels.firstOrNull { afterL ->
            afterL.unlocked && beforeLevels.none { it.levelDef.level == afterL.levelDef.level && it.unlocked }
        }?.levelDef?.level

        val beforeVault = isExtrasVaultUnlocked(beforeLevels)
        val afterVault = isExtrasVaultUnlocked(afterLevels)

        return PerformanceResult(
            percent = clampedPercent,
            hitCount = hitCount,
            totalNotes = totalNotes,
            extraWrongHits = extraWrongHits,
            starsEarned = starsEarned,
            isPerfect100 = clampedPercent >= 100,
            isOfficialRecord = true,
            unrecordedReasonPl = null,
            previousBestPercent = prevBest,
            isNewPersonalBest = clampedPercent > prevBest,
            confettiKind = confetti,
            unlockedNewLevelNumber = newlyUnlockedLevel,
            unlockedExtrasVault = !beforeVault && afterVault
        )
    }
}
