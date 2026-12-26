package pl.muzyk.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import pl.muzyk.app.BuildConfig
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.CrownType
import pl.muzyk.app.model.HiddenStats
import pl.muzyk.app.model.MetronomeSettings
import pl.muzyk.app.model.SongEntry
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.model.TimingCalibrationSettings
import pl.muzyk.app.model.UserProfile
import java.time.LocalDate

/**
 * Local SQLite + SharedPreferences persistence for Muzyk:
 * - Multiple profiles (disabling profiles NEVER deletes profile data!)
 * - Song progress (bestPercent, stars, attempts) per profile
 * - Daily active play sessions (for Hidden Statistics inside Settings)
 * - Theme selection, metronome settings, and remote GitHub catalog URL.
 */
class MuzykDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                avatar_index INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE song_progress (
                profile_id INTEGER NOT NULL,
                song_id TEXT NOT NULL,
                best_percent INTEGER NOT NULL DEFAULT 0,
                stars INTEGER NOT NULL DEFAULT 0,
                attempts INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (profile_id, song_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE play_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER NOT NULL,
                date_ymd TEXT NOT NULL,
                song_id TEXT NOT NULL,
                active_seconds INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        // Create default profile on first launch so app opens directly with zero prompt!
        val cv = ContentValues().apply {
            put("name", "Pianista")
            put("avatar_index", 0)
            put("created_at_ms", System.currentTimeMillis())
        }
        db.insert("profiles", null, cv)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ==================== SETTINGS ====================

    var activeProfileId: Long
        get() {
            val saved = prefs.getLong("active_profile_id", -1L)
            val profiles = getProfiles()
            if (profiles.any { it.id == saved }) return saved
            return profiles.firstOrNull()?.id ?: 1L
        }
        set(value) = prefs.edit().putLong("active_profile_id", value).apply()

    /**
     * When true, hides profile picker on startup and in navigation WITHOUT deleting any profile rows!
     */
    var profilesDisabled: Boolean
        get() = prefs.getBoolean("profiles_disabled", false)
        set(value) = prefs.edit().putBoolean("profiles_disabled", value).apply()

    /**
     * Startup prompt rule: skip picker completely whenever only 1 profile exists OR profiles are disabled!
     */
    fun shouldShowProfilePickerOnStartup(): Boolean =
        shouldShowProfilePicker(getProfiles().size, profilesDisabled)

    var selectedThemeId: String
        get() = prefs.getString("selected_theme_id", "classic_light") ?: "classic_light"
        set(value) = prefs.edit().putString("selected_theme_id", value).apply()

    var metronomeSettings: MetronomeSettings
        get() = MetronomeSettings(
            defaultVolume = prefs.getFloat("metro_default_vol", 0.70f).coerceIn(0f, 1f),
            countInVolume = prefs.getFloat("metro_countin_vol", 0.85f).coerceIn(0.25f, 1f),
            clickStyle = prefs.getInt("metro_click_style", 0).coerceIn(0, 2)
        )
        set(value) {
            prefs.edit()
                .putFloat("metro_default_vol", value.defaultVolume.coerceIn(0f, 1f))
                .putFloat("metro_countin_vol", value.countInVolume.coerceIn(0.25f, 1f))
                .putInt("metro_click_style", value.clickStyle.coerceIn(0, 2))
                .apply()
        }

    var timingCalibration: TimingCalibrationSettings
        get() = TimingCalibrationSettings(
            hitToleranceMs = prefs.getInt("timing_tolerance_ms", 240).coerceIn(180, 400),
            earlyBonusMs = prefs.getInt("timing_early_bonus_ms", 60).coerceIn(0, 120),
            timingOffsetMs = prefs.getInt("timing_offset_ms", 0).coerceIn(-200, 200),
            lastMeasuredMedianMs = prefs.getInt("timing_last_median_ms", 0).coerceAtLeast(0)
        )
        set(value) {
            prefs.edit()
                .putInt("timing_tolerance_ms", value.hitToleranceMs.coerceIn(180, 400))
                .putInt("timing_early_bonus_ms", value.earlyBonusMs.coerceIn(0, 120))
                .putInt("timing_offset_ms", value.timingOffsetMs.coerceIn(-200, 200))
                .putInt("timing_last_median_ms", value.lastMeasuredMedianMs.coerceAtLeast(0))
                .apply()
        }

    var remoteCatalogBaseUrl: String
        get() = prefs.getString("remote_catalog_url", CatalogRepository.DEFAULT_REMOTE_BASE_URL)
            ?: CatalogRepository.DEFAULT_REMOTE_BASE_URL
        set(value) = prefs.edit().putString("remote_catalog_url", value.trim()).apply()

    var githubUpdateRepo: String
        get() = prefs.getString("github_update_repo", BuildConfig.DEFAULT_GITHUB_REPO)
            ?: BuildConfig.DEFAULT_GITHUB_REPO
        set(value) = prefs.edit().putString("github_update_repo", value.trim()).apply()

    // ==================== PROFILES ====================

    fun getProfiles(): List<UserProfile> {
        val list = mutableListOf<UserProfile>()
        readableDatabase.rawQuery(
            "SELECT id, name, avatar_index, created_at_ms FROM profiles ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    UserProfile(
                        id = c.getLong(0),
                        name = c.getString(1),
                        avatarIndex = c.getInt(2),
                        createdAtMs = c.getLong(3)
                    )
                )
            }
        }
        return list
    }

    fun addProfile(name: String, avatarIndex: Int = 0): UserProfile {
        val clean = name.trim().ifBlank { "Pianista ${getProfiles().size + 1}" }
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("name", clean)
            put("avatar_index", avatarIndex)
            put("created_at_ms", now)
        }
        val id = writableDatabase.insert("profiles", null, cv)
        return UserProfile(id = id, name = clean, avatarIndex = avatarIndex, createdAtMs = now)
    }

    fun renameProfile(profileId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val cv = ContentValues().apply { put("name", clean) }
        writableDatabase.update("profiles", cv, "id = ?", arrayOf(profileId.toString()))
    }

    // ==================== SONG PROGRESS ====================

    fun getProgressForProfile(profileId: Long): Map<String, SongProgress> {
        val map = LinkedHashMap<String, SongProgress>()
        readableDatabase.rawQuery(
            "SELECT song_id, best_percent, stars, attempts, updated_at_ms FROM song_progress WHERE profile_id = ?",
            arrayOf(profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val sp = SongProgress(
                    profileId = profileId,
                    songId = c.getString(0),
                    bestPercent = c.getInt(1),
                    stars = c.getInt(2),
                    attempts = c.getInt(3),
                    updatedAtMs = c.getLong(4)
                )
                map[sp.songId] = sp
            }
        }
        return map
    }

    /**
     * Records an OFFICIAL Normal-mode attempt (100% BPM, full song, 2 hands).
     * Never call this for 1-hand or slowed-down runs!
     */
    fun recordOfficialAttempt(profileId: Long, songId: String, percent: Int) {
        val existing = getProgressForProfile(profileId)[songId]
        val clamped = percent.coerceIn(0, 100)
        val earnedStars = ProgressionRules.starsForPercent(clamped)
        val bestPercent = maxOf(existing?.bestPercent ?: 0, clamped)
        val bestStars = maxOf(existing?.stars ?: 0, earnedStars)
        val attempts = (existing?.attempts ?: 0) + 1
        val now = System.currentTimeMillis()

        val cv = ContentValues().apply {
            put("profile_id", profileId)
            put("song_id", songId)
            put("best_percent", bestPercent)
            put("stars", bestStars)
            put("attempts", attempts)
            put("updated_at_ms", now)
        }
        writableDatabase.insertWithOnConflict("song_progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ==================== ACTIVE PLAY TIME & HIDDEN STATISTICS ====================

    fun recordActivePlaySeconds(profileId: Long, songId: String, activeSeconds: Long) {
        if (activeSeconds <= 0L) return
        val today = LocalDate.now().toString()
        val cv = ContentValues().apply {
            put("profile_id", profileId)
            put("date_ymd", today)
            put("song_id", songId)
            put("active_seconds", activeSeconds)
            put("updated_at_ms", System.currentTimeMillis())
        }
        writableDatabase.insert("play_sessions", null, cv)
    }

    fun computeHiddenStats(
        profileId: Long,
        catalog: CatalogData,
        customSongs: List<SongEntry> = emptyList()
    ): HiddenStats {
        val profile = getProfiles().firstOrNull { it.id == profileId }
        val progressMap = getProgressForProfile(profileId)
        val levelsState = ProgressionRules.computeLevelsState(catalog, progressMap)

        val secondsByDay = LinkedHashMap<String, Long>()
        val secondsBySong = LinkedHashMap<String, Long>()
        readableDatabase.rawQuery(
            "SELECT date_ymd, song_id, active_seconds FROM play_sessions WHERE profile_id = ?",
            arrayOf(profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val day = c.getString(0)
                val sid = c.getString(1)
                val secs = c.getLong(2)
                secondsByDay[day] = (secondsByDay[day] ?: 0L) + secs
                secondsBySong[sid] = (secondsBySong[sid] ?: 0L) + secs
            }
        }

        val totalSecs = secondsByDay.values.sum()
        val activeDays = secondsByDay.keys.size
        val avgDailySecs = if (activeDays > 0) totalSecs / activeDays else 0L

        val todayDate = LocalDate.now()
        val todaySecs = secondsByDay[todayDate.toString()] ?: 0L
        var last7Secs = 0L
        for (d in 0L..6L) {
            last7Secs += secondsByDay[todayDate.minusDays(d).toString()] ?: 0L
        }

        val (curStreak, maxStreak) = computeDayStreaks(secondsByDay.keys, todayDate)

        val mostAttempted = progressMap.values.maxByOrNull { it.attempts }
        val mostPracticedTitle = mostAttempted?.let { sp ->
            catalog.findSong(sp.songId)?.title
                ?: customSongs.firstOrNull { it.id == sp.songId }?.title
                ?: sp.songId
        } ?: secondsBySong.maxByOrNull { it.value }?.key?.let { sid ->
            catalog.findSong(sid)?.title
                ?: customSongs.firstOrNull { it.id == sid }?.title
                ?: sid
        } ?: "—"

        return HiddenStats(
            profileName = profile?.name ?: "Pianista",
            totalActiveSeconds = totalSecs,
            avgDailyActiveSeconds = avgDailySecs,
            todayActiveSeconds = todaySecs,
            last7DaysActiveSeconds = last7Secs,
            activeDaysCount = activeDays,
            currentStreakDays = curStreak,
            longestStreakDays = maxStreak,
            passedSongsCount = progressMap.values.count { it.stars >= 1 },
            perfect100SongsCount = progressMap.values.count { it.isPerfect100 },
            totalStars = progressMap.values.sumOf { it.stars },
            goldCrowns = levelsState.count { it.crown == CrownType.GOLD },
            diamondCrowns = levelsState.count { it.crown == CrownType.DIAMOND },
            totalAttempts = progressMap.values.sumOf { it.attempts },
            mostPracticedSongTitle = mostPracticedTitle,
            mostPracticedSongAttempts = mostAttempted?.attempts ?: 0
        )
    }

    companion object {
        private const val DB_NAME = "muzyk.db"
        private const val DB_VERSION = 1
        private const val PREFS_NAME = "muzyk_prefs"

        fun shouldShowProfilePicker(profileCount: Int, profilesDisabled: Boolean): Boolean =
            !profilesDisabled && profileCount > 1

        fun computeDayStreaks(dateStrings: Set<String>, today: LocalDate): Pair<Int, Int> {
            val dates = dateStrings.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()
            if (dates.isEmpty()) return 0 to 0

            var longest = 1
            var run = 1
            for (i in 1 until dates.size) {
                if (dates[i] == dates[i - 1].plusDays(1)) {
                    run++
                    if (run > longest) longest = run
                } else {
                    run = 1
                }
            }

            val dateSet = dates.toSet()
            var current = 0
            var cursor = if (today in dateSet) today else today.minusDays(1)
            while (cursor in dateSet) {
                current++
                cursor = cursor.minusDays(1)
            }
            return current to longest
        }
    }
}
