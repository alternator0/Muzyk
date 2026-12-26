package pl.muzyk.app.model

enum class CrownType {
    NONE,
    GOLD,
    DIAMOND
}

enum class ConfettiKind {
    NONE,
    GREEN,
    RED_GREEN,
    GREEN_RED_BLUE,
    GOLD
}

data class UserProfile(
    val id: Long,
    val name: String,
    val avatarIndex: Int = 0,
    val createdAtMs: Long = 0L
)

data class SongProgress(
    val profileId: Long,
    val songId: String,
    val bestPercent: Int = 0,
    val stars: Int = 0,
    val attempts: Int = 0,
    val updatedAtMs: Long = 0L
) {
    val isPerfect100: Boolean get() = bestPercent >= 100
}

data class LevelComputedState(
    val levelDef: LevelDef,
    val unlocked: Boolean,
    val totalStars: Int,
    val maxStars: Int,
    val crown: CrownType,
    val songProgressMap: Map<String, SongProgress>
)

data class MetronomeSettings(
    /** Volume during gameplay (0.0f..1.0f). Count-in ALWAYS plays regardless of this setting! */
    val defaultVolume: Float = 0.70f,
    /** Volume of the mandatory 4-beat count-in before Practice and Normal mode (0.2f..1.0f). */
    val countInVolume: Float = 0.85f,
    /** 0 = Klasyczny drewniany, 1 = Delikatny, 2 = Wyraźny dzwonek. */
    val clickStyle: Int = 0
)

data class HiddenStats(
    val profileName: String = "",
    val totalActiveSeconds: Long = 0L,
    val avgDailyActiveSeconds: Long = 0L,
    val todayActiveSeconds: Long = 0L,
    val last7DaysActiveSeconds: Long = 0L,
    val activeDaysCount: Int = 0,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val passedSongsCount: Int = 0,
    val perfect100SongsCount: Int = 0,
    val totalStars: Int = 0,
    val goldCrowns: Int = 0,
    val diamondCrowns: Int = 0,
    val totalAttempts: Int = 0,
    val mostPracticedSongTitle: String = "—",
    val mostPracticedSongAttempts: Int = 0
)

data class PerformanceResult(
    val percent: Int,
    val hitCount: Int,
    val totalNotes: Int,
    val extraWrongHits: Int,
    val starsEarned: Int,
    val isPerfect100: Boolean,
    val isOfficialRecord: Boolean,
    val unrecordedReasonPl: String? = null,
    val previousBestPercent: Int = 0,
    val isNewPersonalBest: Boolean = false,
    val confettiKind: ConfettiKind = ConfettiKind.NONE,
    val unlockedNewLevelNumber: Int? = null,
    val unlockedExtrasVault: Boolean = false
)

data class TimingCalibrationSettings(
    /** Base late tolerance window in ms (180..400, default 240). */
    val hitToleranceMs: Int = 240,
    /** Extra tolerance for playing slightly BEFORE the note (default 60 ms -> 300 ms early!). */
    val earlyBonusMs: Int = 60,
    /** Timing offset in ms (-200..+200). Positive shifts evaluation earlier (helps if you feel forced to delay playing). */
    val timingOffsetMs: Int = 0,
    /** Last measured median reaction/latency from the 5-flash green test (0 if never calibrated). */
    val lastMeasuredMedianMs: Int = 0
) {
    val effectiveEarlyWindowMs: Long get() = (hitToleranceMs + earlyBonusMs).toLong().coerceIn(180L, 460L)
    val effectiveLateWindowMs: Long get() = hitToleranceMs.toLong().coerceIn(180L, 400L)
}

enum class CalibrationPhase {
    IDLE,
    WAITING_FOR_GREEN,
    GREEN_NOW,
    TOO_EARLY,
    TRIAL_RECORDED,
    FINISHED
}

data class CalibrationUiState(
    val active: Boolean = false,
    val phase: CalibrationPhase = CalibrationPhase.IDLE,
    val currentTrialIndex: Int = 0, // 0..4
    val totalTrials: Int = 5,
    val recordedTrialsMs: List<Long> = emptyList(),
    val lastTrialMs: Long? = null,
    val computedMedianMs: Long = 0L,
    val computedAvgMs: Long = 0L,
    val recommendedToleranceMs: Int = 240
)
