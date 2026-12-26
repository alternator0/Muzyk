package pl.muzyk.app.data

import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.CrownType
import pl.muzyk.app.model.HiddenStats
import pl.muzyk.app.model.MetronomeSettings
import pl.muzyk.app.model.SongEntry
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.model.TimingCalibrationSettings
import pl.muzyk.app.model.UserProfile
import java.io.File
import java.time.LocalDate

/**
 * Zero-native-dependency atomic JSON persistence for Windows/Desktop (`%APPDATA%\Muzyk\muzyk_data.json`).
 * Exact 1:1 API parity with Android's SQLite `MuzykDatabase`:
 * - Multiple profiles (disabling profiles NEVER deletes profile data!)
 * - Song progress (bestPercent, stars, attempts) per profile
 * - Daily active play sessions (for Hidden Statistics inside Settings)
 * - Theme selection, metronome settings, timing calibration, and remote GitHub URLs.
 */
class MuzykDatabase(private val dataDir: File = defaultAppDataDir()) {

    private val lock = Any()
    private val dataFile = File(dataDir, "muzyk_data.json")

    private data class PlaySessionRow(
        val profileId: Long,
        val dateYmd: String,
        val songId: String,
        val activeSeconds: Long
    )

    private var _activeProfileId: Long = 1L
    private var _profilesDisabled: Boolean = false
    private var _selectedThemeId: String = "classic_light"
    private var _metronomeSettings: MetronomeSettings = MetronomeSettings()
    private var _timingCalibration: TimingCalibrationSettings = TimingCalibrationSettings()
    private var _remoteCatalogBaseUrl: String = CatalogRepository.DEFAULT_REMOTE_BASE_URL
    private var _githubUpdateRepo: String = AppUpdateManager.DEFAULT_GITHUB_REPO

    private val profiles = mutableListOf<UserProfile>()
    private val progressRows = LinkedHashMap<Pair<Long, String>, SongProgress>()
    private val sessions = mutableListOf<PlaySessionRow>()
    private var nextProfileId: Long = 1L

    init {
        dataDir.mkdirs()
        loadLocked()
        if (profiles.isEmpty()) {
            profiles.add(UserProfile(id = 1L, name = "Pianista", avatarIndex = 0, createdAtMs = System.currentTimeMillis()))
            nextProfileId = 2L
            _activeProfileId = 1L
            saveLocked()
        }
    }

    // ==================== SETTINGS ====================

    var activeProfileId: Long
        get() = synchronized(lock) {
            if (profiles.any { it.id == _activeProfileId }) _activeProfileId
            else profiles.firstOrNull()?.id ?: 1L
        }
        set(value) = synchronized(lock) {
            _activeProfileId = value
            saveLocked()
        }

    var profilesDisabled: Boolean
        get() = synchronized(lock) { _profilesDisabled }
        set(value) = synchronized(lock) {
            _profilesDisabled = value
            saveLocked()
        }

    fun shouldShowProfilePickerOnStartup(): Boolean = synchronized(lock) {
        shouldShowProfilePicker(profiles.size, _profilesDisabled)
    }

    var selectedThemeId: String
        get() = synchronized(lock) { _selectedThemeId }
        set(value) = synchronized(lock) {
            _selectedThemeId = value
            saveLocked()
        }

    var metronomeSettings: MetronomeSettings
        get() = synchronized(lock) { _metronomeSettings }
        set(value) = synchronized(lock) {
            _metronomeSettings = value.copy(
                defaultVolume = value.defaultVolume.coerceIn(0f, 1f),
                countInVolume = value.countInVolume.coerceIn(0.25f, 1f),
                clickStyle = value.clickStyle.coerceIn(0, 2)
            )
            saveLocked()
        }

    var timingCalibration: TimingCalibrationSettings
        get() = synchronized(lock) { _timingCalibration }
        set(value) = synchronized(lock) {
            _timingCalibration = value.copy(
                hitToleranceMs = value.hitToleranceMs.coerceIn(180, 400),
                earlyBonusMs = value.earlyBonusMs.coerceIn(0, 120),
                timingOffsetMs = value.timingOffsetMs.coerceIn(-200, 200),
                lastMeasuredMedianMs = value.lastMeasuredMedianMs.coerceAtLeast(0)
            )
            saveLocked()
        }

    var remoteCatalogBaseUrl: String
        get() = synchronized(lock) { _remoteCatalogBaseUrl }
        set(value) = synchronized(lock) {
            _remoteCatalogBaseUrl = value.trim()
            saveLocked()
        }

    var githubUpdateRepo: String
        get() = synchronized(lock) { _githubUpdateRepo }
        set(value) = synchronized(lock) {
            _githubUpdateRepo = value.trim()
            saveLocked()
        }

    // ==================== PROFILES ====================

    fun getProfiles(): List<UserProfile> = synchronized(lock) {
        profiles.toList()
    }

    fun addProfile(name: String, avatarIndex: Int = 0): UserProfile = synchronized(lock) {
        val clean = name.trim().ifBlank { "Pianista ${profiles.size + 1}" }
        val p = UserProfile(
            id = nextProfileId++,
            name = clean,
            avatarIndex = avatarIndex,
            createdAtMs = System.currentTimeMillis()
        )
        profiles.add(p)
        saveLocked()
        p
    }

    fun renameProfile(profileId: Long, newName: String) = synchronized(lock) {
        val clean = newName.trim()
        if (clean.isEmpty()) return@synchronized
        val idx = profiles.indexOfFirst { it.id == profileId }
        if (idx >= 0) {
            profiles[idx] = profiles[idx].copy(name = clean)
            saveLocked()
        }
    }

    // ==================== SONG PROGRESS ====================

    fun getProgressForProfile(profileId: Long): Map<String, SongProgress> = synchronized(lock) {
        val map = LinkedHashMap<String, SongProgress>()
        for ((key, sp) in progressRows) {
            if (key.first == profileId) map[key.second] = sp
        }
        map
    }

    fun recordOfficialAttempt(profileId: Long, songId: String, percent: Int) = synchronized(lock) {
        val key = profileId to songId
        val existing = progressRows[key]
        val clamped = percent.coerceIn(0, 100)
        val earnedStars = ProgressionRules.starsForPercent(clamped)
        progressRows[key] = SongProgress(
            profileId = profileId,
            songId = songId,
            bestPercent = maxOf(existing?.bestPercent ?: 0, clamped),
            stars = maxOf(existing?.stars ?: 0, earnedStars),
            attempts = (existing?.attempts ?: 0) + 1,
            updatedAtMs = System.currentTimeMillis()
        )
        saveLocked()
    }

    // ==================== PLAY SESSIONS & HIDDEN STATISTICS ====================

    fun recordActivePlaySeconds(
        profileId: Long,
        songId: String,
        activeSeconds: Long,
        dateYmd: String = LocalDate.now().toString()
    ) = synchronized(lock) {
        if (activeSeconds <= 0L) return@synchronized
        sessions.add(PlaySessionRow(profileId, dateYmd, songId, activeSeconds))
        saveLocked()
    }

    fun computeHiddenStats(
        profileId: Long,
        catalog: CatalogData,
        customSongs: List<SongEntry> = emptyList(),
        today: LocalDate = LocalDate.now()
    ): HiddenStats = synchronized(lock) {
        val profile = profiles.firstOrNull { it.id == profileId }
        val progressMap = getProgressForProfile(profileId)
        val levelsState = ProgressionRules.computeLevelsState(catalog, progressMap)

        val secondsByDay = LinkedHashMap<String, Long>()
        val secondsBySong = LinkedHashMap<String, Long>()
        for (row in sessions) {
            if (row.profileId != profileId) continue
            secondsByDay[row.dateYmd] = (secondsByDay[row.dateYmd] ?: 0L) + row.activeSeconds
            secondsBySong[row.songId] = (secondsBySong[row.songId] ?: 0L) + row.activeSeconds
        }

        val totalSecs = secondsByDay.values.sum()
        val activeDays = secondsByDay.keys.size
        val avgDailySecs = if (activeDays > 0) totalSecs / activeDays else 0L

        val todaySecs = secondsByDay[today.toString()] ?: 0L
        var last7Secs = 0L
        for (d in 0L..6L) {
            last7Secs += secondsByDay[today.minusDays(d).toString()] ?: 0L
        }

        val (curStreak, maxStreak) = computeDayStreaks(secondsByDay.keys, today)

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

        HiddenStats(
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

    // ==================== ATOMIC JSON SERIALIZATION ====================

    @Suppress("UNCHECKED_CAST")
    private fun loadLocked() {
        if (!dataFile.exists()) return
        val root = runCatching {
            SimpleJson.parseObject(dataFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: return

        _activeProfileId = (root["activeProfileId"] as? Number)?.toLong() ?: 1L
        _profilesDisabled = (root["profilesDisabled"] as? Boolean) ?: false
        _selectedThemeId = (root["selectedThemeId"] as? String)?.ifBlank { "classic_light" } ?: "classic_light"
        _remoteCatalogBaseUrl = (root["remoteCatalogBaseUrl"] as? String) ?: CatalogRepository.DEFAULT_REMOTE_BASE_URL
        _githubUpdateRepo = (root["githubUpdateRepo"] as? String) ?: AppUpdateManager.DEFAULT_GITHUB_REPO

        (root["metronome"] as? Map<String, Any?>)?.let { m ->
            _metronomeSettings = MetronomeSettings(
                defaultVolume = ((m["defaultVolume"] as? Number)?.toFloat() ?: 0.70f).coerceIn(0f, 1f),
                countInVolume = ((m["countInVolume"] as? Number)?.toFloat() ?: 0.85f).coerceIn(0.25f, 1f),
                clickStyle = ((m["clickStyle"] as? Number)?.toInt() ?: 0).coerceIn(0, 2)
            )
        }
        (root["calibration"] as? Map<String, Any?>)?.let { c ->
            _timingCalibration = TimingCalibrationSettings(
                hitToleranceMs = ((c["hitToleranceMs"] as? Number)?.toInt() ?: 240).coerceIn(180, 400),
                earlyBonusMs = ((c["earlyBonusMs"] as? Number)?.toInt() ?: 60).coerceIn(0, 120),
                timingOffsetMs = ((c["timingOffsetMs"] as? Number)?.toInt() ?: 0).coerceIn(-200, 200),
                lastMeasuredMedianMs = ((c["lastMeasuredMedianMs"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            )
        }

        profiles.clear()
        ((root["profiles"] as? List<Any?>).orEmpty()).forEach { item ->
            val obj = item as? Map<String, Any?> ?: return@forEach
            val id = (obj["id"] as? Number)?.toLong() ?: return@forEach
            val name = (obj["name"] as? String).orEmpty().ifBlank { "Pianista" }
            val avatar = (obj["avatarIndex"] as? Number)?.toInt() ?: 0
            val created = (obj["createdAtMs"] as? Number)?.toLong() ?: 0L
            profiles.add(UserProfile(id, name, avatar, created))
            if (id >= nextProfileId) nextProfileId = id + 1L
        }

        progressRows.clear()
        ((root["progress"] as? List<Any?>).orEmpty()).forEach { item ->
            val obj = item as? Map<String, Any?> ?: return@forEach
            val pid = (obj["profileId"] as? Number)?.toLong() ?: return@forEach
            val sid = (obj["songId"] as? String)?.takeIf { it.isNotBlank() } ?: return@forEach
            progressRows[pid to sid] = SongProgress(
                profileId = pid,
                songId = sid,
                bestPercent = (obj["bestPercent"] as? Number)?.toInt() ?: 0,
                stars = (obj["stars"] as? Number)?.toInt() ?: 0,
                attempts = (obj["attempts"] as? Number)?.toInt() ?: 0,
                updatedAtMs = (obj["updatedAtMs"] as? Number)?.toLong() ?: 0L
            )
        }

        sessions.clear()
        ((root["sessions"] as? List<Any?>).orEmpty()).forEach { item ->
            val obj = item as? Map<String, Any?> ?: return@forEach
            val pid = (obj["profileId"] as? Number)?.toLong() ?: return@forEach
            val day = (obj["dateYmd"] as? String)?.takeIf { it.isNotBlank() } ?: return@forEach
            val sid = (obj["songId"] as? String).orEmpty()
            val secs = (obj["activeSeconds"] as? Number)?.toLong() ?: 0L
            if (secs > 0L) sessions.add(PlaySessionRow(pid, day, sid, secs))
        }
    }

    private fun saveLocked() {
        val sb = StringBuilder(2048)
        sb.append("{\n")
        sb.append("  \"activeProfileId\": ").append(_activeProfileId).append(",\n")
        sb.append("  \"profilesDisabled\": ").append(_profilesDisabled).append(",\n")
        sb.append("  \"selectedThemeId\": \"").append(esc(_selectedThemeId)).append("\",\n")
        sb.append("  \"remoteCatalogBaseUrl\": \"").append(esc(_remoteCatalogBaseUrl)).append("\",\n")
        sb.append("  \"githubUpdateRepo\": \"").append(esc(_githubUpdateRepo)).append("\",\n")
        sb.append("  \"metronome\": {\n")
        sb.append("    \"defaultVolume\": ").append(_metronomeSettings.defaultVolume).append(",\n")
        sb.append("    \"countInVolume\": ").append(_metronomeSettings.countInVolume).append(",\n")
        sb.append("    \"clickStyle\": ").append(_metronomeSettings.clickStyle).append('\n')
        sb.append("  },\n")
        sb.append("  \"calibration\": {\n")
        sb.append("    \"hitToleranceMs\": ").append(_timingCalibration.hitToleranceMs).append(",\n")
        sb.append("    \"earlyBonusMs\": ").append(_timingCalibration.earlyBonusMs).append(",\n")
        sb.append("    \"timingOffsetMs\": ").append(_timingCalibration.timingOffsetMs).append(",\n")
        sb.append("    \"lastMeasuredMedianMs\": ").append(_timingCalibration.lastMeasuredMedianMs).append('\n')
        sb.append("  },\n")

        sb.append("  \"profiles\": [\n")
        profiles.forEachIndexed { idx, p ->
            sb.append("    {\"id\": ").append(p.id)
                .append(", \"name\": \"").append(esc(p.name))
                .append("\", \"avatarIndex\": ").append(p.avatarIndex)
                .append(", \"createdAtMs\": ").append(p.createdAtMs).append('}')
            if (idx < profiles.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ],\n")

        sb.append("  \"progress\": [\n")
        val progList = progressRows.values.toList()
        progList.forEachIndexed { idx, sp ->
            sb.append("    {\"profileId\": ").append(sp.profileId)
                .append(", \"songId\": \"").append(esc(sp.songId))
                .append("\", \"bestPercent\": ").append(sp.bestPercent)
                .append(", \"stars\": ").append(sp.stars)
                .append(", \"attempts\": ").append(sp.attempts)
                .append(", \"updatedAtMs\": ").append(sp.updatedAtMs).append('}')
            if (idx < progList.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ],\n")

        sb.append("  \"sessions\": [\n")
        sessions.forEachIndexed { idx, s ->
            sb.append("    {\"profileId\": ").append(s.profileId)
                .append(", \"dateYmd\": \"").append(esc(s.dateYmd))
                .append("\", \"songId\": \"").append(esc(s.songId))
                .append("\", \"activeSeconds\": ").append(s.activeSeconds).append('}')
            if (idx < sessions.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ]\n")
        sb.append("}\n")

        dataDir.mkdirs()
        val tmp = File(dataDir, "muzyk_data.json.tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(dataFile)) {
            dataFile.writeText(sb.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun esc(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    companion object {
        fun defaultAppDataDir(): File {
            val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            return if (appData != null) {
                File(appData, "Muzyk")
            } else {
                File(System.getProperty("user.home", "."), ".muzyk")
            }
        }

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
