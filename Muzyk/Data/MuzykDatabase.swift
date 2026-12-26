import Foundation
import SQLite3

private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

/// Local SQLite3 + UserDefaults persistence matching Android MuzykDatabase.kt 1:1.
/// - Disabling profiles (`profilesDisabled`) NEVER deletes profile rows.
/// - Supports injectable database path & UserDefaults suite for isolated XCTest verification.
final class MuzykDatabase {
    private var db: OpaquePointer?
    private let defaults: UserDefaults

    init(dbURL: URL? = nil, defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let resolvedURL: URL
        if let custom = dbURL {
            resolvedURL = custom
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            let dir = appSupport.appendingPathComponent("Muzyk", isDirectory: true)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            resolvedURL = dir.appendingPathComponent("muzyk.sqlite")
        }

        if sqlite3_open(resolvedURL.path, &db) == SQLITE_OK {
            createSchemaIfNeeded()
            seedDefaultProfileIfEmpty()
        }
    }

    deinit {
        if let db = db {
            sqlite3_close(db)
        }
    }

    private func exec(_ sql: String) {
        guard let db = db else { return }
        sqlite3_exec(db, sql, nil, nil, nil)
    }

    private func createSchemaIfNeeded() {
        exec("""
        CREATE TABLE IF NOT EXISTS profiles (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            avatar_index INTEGER NOT NULL DEFAULT 0,
            created_at_ms INTEGER NOT NULL DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS song_progress (
            profile_id INTEGER NOT NULL,
            song_id TEXT NOT NULL,
            best_percent INTEGER NOT NULL DEFAULT 0,
            stars INTEGER NOT NULL DEFAULT 0,
            attempts INTEGER NOT NULL DEFAULT 0,
            updated_at_ms INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (profile_id, song_id)
        );
        CREATE TABLE IF NOT EXISTS play_sessions (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            profile_id INTEGER NOT NULL,
            date_ymd TEXT NOT NULL,
            song_id TEXT NOT NULL,
            active_seconds INTEGER NOT NULL DEFAULT 0,
            updated_at_ms INTEGER NOT NULL DEFAULT 0
        );
        """)
    }

    private func seedDefaultProfileIfEmpty() {
        if getProfiles().isEmpty {
            _ = addProfile(name: "Pianista", avatarIndex: 0)
        }
    }

    // MARK: - Settings

    var activeProfileId: Int64 {
        get {
            let saved = Int64(defaults.integer(forKey: "active_profile_id"))
            let profiles = getProfiles()
            if saved > 0 && profiles.contains(where: { $0.id == saved }) { return saved }
            return profiles.first?.id ?? 1
        }
        set {
            defaults.set(Int(newValue), forKey: "active_profile_id")
        }
    }

    var profilesDisabled: Bool {
        get { defaults.bool(forKey: "profiles_disabled") }
        set { defaults.set(newValue, forKey: "profiles_disabled") }
    }

    func shouldShowProfilePickerOnStartup() -> Bool {
        Self.shouldShowProfilePicker(profileCount: getProfiles().count, profilesDisabled: profilesDisabled)
    }

    var selectedThemeId: String {
        get { defaults.string(forKey: "selected_theme_id") ?? "classic_light" }
        set { defaults.set(newValue, forKey: "selected_theme_id") }
    }

    var metronomeSettings: MetronomeSettings {
        get {
            let hasDef = defaults.object(forKey: "metro_default_vol") != nil
            let hasCnt = defaults.object(forKey: "metro_countin_vol") != nil
            let defVol = hasDef ? defaults.float(forKey: "metro_default_vol") : 0.70
            let cntVol = hasCnt ? defaults.float(forKey: "metro_countin_vol") : 0.85
            let style = defaults.integer(forKey: "metro_click_style")
            return MetronomeSettings(
                defaultVolume: max(0.0, min(1.0, defVol)),
                countInVolume: max(0.25, min(1.0, cntVol)),
                clickStyle: max(0, min(2, style))
            )
        }
        set {
            defaults.set(max(0.0, min(1.0, newValue.defaultVolume)), forKey: "metro_default_vol")
            defaults.set(max(0.25, min(1.0, newValue.countInVolume)), forKey: "metro_countin_vol")
            defaults.set(max(0, min(2, newValue.clickStyle)), forKey: "metro_click_style")
        }
    }

    var timingCalibration: TimingCalibrationSettings {
        get {
            let hasTol = defaults.object(forKey: "timing_tolerance_ms") != nil
            let hasBonus = defaults.object(forKey: "timing_early_bonus_ms") != nil
            let tol = hasTol ? defaults.integer(forKey: "timing_tolerance_ms") : 240
            let bonus = hasBonus ? defaults.integer(forKey: "timing_early_bonus_ms") : 60
            let offset = defaults.integer(forKey: "timing_offset_ms")
            let median = defaults.integer(forKey: "timing_last_median_ms")
            return TimingCalibrationSettings(
                hitToleranceMs: max(180, min(400, tol)),
                earlyBonusMs: max(0, min(120, bonus)),
                timingOffsetMs: max(-200, min(200, offset)),
                lastMeasuredMedianMs: max(0, median)
            )
        }
        set {
            defaults.set(max(180, min(400, newValue.hitToleranceMs)), forKey: "timing_tolerance_ms")
            defaults.set(max(0, min(120, newValue.earlyBonusMs)), forKey: "timing_early_bonus_ms")
            defaults.set(max(-200, min(200, newValue.timingOffsetMs)), forKey: "timing_offset_ms")
            defaults.set(max(0, newValue.lastMeasuredMedianMs), forKey: "timing_last_median_ms")
        }
    }

    var remoteCatalogBaseUrl: String {
        get { defaults.string(forKey: "remote_catalog_url") ?? CatalogRepository.defaultRemoteBaseUrl }
        set { defaults.set(newValue.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "remote_catalog_url") }
    }

    var githubUpdateRepo: String {
        get { defaults.string(forKey: "github_update_repo") ?? AppUpdateChecker.defaultGitHubRepo }
        set { defaults.set(newValue.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "github_update_repo") }
    }

    // MARK: - Profiles

    func getProfiles() -> [UserProfile] {
        guard let db = db else { return [] }
        var stmt: OpaquePointer?
        let sql = "SELECT id, name, avatar_index, created_at_ms FROM profiles ORDER BY id ASC;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return [] }
        defer { sqlite3_finalize(stmt) }

        var list: [UserProfile] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            let id = sqlite3_column_int64(stmt, 0)
            let name = sqlite3_column_text(stmt, 1).map { String(cString: $0) } ?? "Pianista"
            let avatar = Int(sqlite3_column_int(stmt, 2))
            let created = sqlite3_column_int64(stmt, 3)
            list.append(UserProfile(id: id, name: name, avatarIndex: avatar, createdAtMs: created))
        }
        return list
    }

    @discardableResult
    func addProfile(name: String, avatarIndex: Int = 0) -> UserProfile {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let clean = trimmed.isEmpty ? "Pianista \(getProfiles().count + 1)" : trimmed
        let now = Self.nowMs()
        guard let db = db else { return UserProfile(id: 1, name: clean, avatarIndex: avatarIndex, createdAtMs: now) }
        var stmt: OpaquePointer?
        let sql = "INSERT INTO profiles (name, avatar_index, created_at_ms) VALUES (?, ?, ?);"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            return UserProfile(id: 1, name: clean, avatarIndex: avatarIndex, createdAtMs: now)
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, clean, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int(stmt, 2, Int32(avatarIndex))
        sqlite3_bind_int64(stmt, 3, now)
        sqlite3_step(stmt)
        let id = sqlite3_last_insert_rowid(db)
        return UserProfile(id: id, name: clean, avatarIndex: avatarIndex, createdAtMs: now)
    }

    func renameProfile(profileId: Int64, newName: String) {
        let clean = newName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, let db = db else { return }
        var stmt: OpaquePointer?
        let sql = "UPDATE profiles SET name = ? WHERE id = ?;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, clean, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 2, profileId)
        sqlite3_step(stmt)
    }

    // MARK: - Song Progress

    func getProgressForProfile(_ profileId: Int64) -> [String: SongProgress] {
        guard let db = db else { return [:] }
        var stmt: OpaquePointer?
        let sql = "SELECT song_id, best_percent, stars, attempts, updated_at_ms FROM song_progress WHERE profile_id = ?;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return [:] }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, profileId)

        var map: [String: SongProgress] = [:]
        while sqlite3_step(stmt) == SQLITE_ROW {
            let songId = sqlite3_column_text(stmt, 0).map { String(cString: $0) } ?? ""
            let bestPct = Int(sqlite3_column_int(stmt, 1))
            let stars = Int(sqlite3_column_int(stmt, 2))
            let attempts = Int(sqlite3_column_int(stmt, 3))
            let updated = sqlite3_column_int64(stmt, 4)
            map[songId] = SongProgress(
                profileId: profileId, songId: songId, bestPercent: bestPct,
                stars: stars, attempts: attempts, updatedAtMs: updated
            )
        }
        return map
    }

    func recordOfficialAttempt(profileId: Int64, songId: String, percent: Int) {
        let existing = getProgressForProfile(profileId)[songId]
        let clamped = max(0, min(100, percent))
        let earnedStars = ProgressionRules.starsForPercent(clamped)
        let bestPercent = max(existing?.bestPercent ?? 0, clamped)
        let bestStars = max(existing?.stars ?? 0, earnedStars)
        let attempts = (existing?.attempts ?? 0) + 1
        let now = Self.nowMs()

        guard let db = db else { return }
        var stmt: OpaquePointer?
        let sql = """
        INSERT OR REPLACE INTO song_progress (profile_id, song_id, best_percent, stars, attempts, updated_at_ms)
        VALUES (?, ?, ?, ?, ?, ?);
        """
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, profileId)
        sqlite3_bind_text(stmt, 2, songId, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int(stmt, 3, Int32(bestPercent))
        sqlite3_bind_int(stmt, 4, Int32(bestStars))
        sqlite3_bind_int(stmt, 5, Int32(attempts))
        sqlite3_bind_int64(stmt, 6, now)
        sqlite3_step(stmt)
    }

    // MARK: - Play Sessions & Hidden Statistics

    func recordActivePlaySeconds(profileId: Int64, songId: String, activeSeconds: Int64, dateYmd: String? = nil) {
        guard activeSeconds > 0, let db = db else { return }
        let day = dateYmd ?? Self.todayYmd()
        var stmt: OpaquePointer?
        let sql = "INSERT INTO play_sessions (profile_id, date_ymd, song_id, active_seconds, updated_at_ms) VALUES (?, ?, ?, ?, ?);"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, profileId)
        sqlite3_bind_text(stmt, 2, day, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 3, songId, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 4, activeSeconds)
        sqlite3_bind_int64(stmt, 5, Self.nowMs())
        sqlite3_step(stmt)
    }

    func computeHiddenStats(
        profileId: Int64,
        catalog: CatalogData,
        customSongs: [SongEntry] = [],
        todayYmd: String? = nil
    ) -> HiddenStats {
        let profile = getProfiles().first(where: { $0.id == profileId })
        let progressMap = getProgressForProfile(profileId)
        let levelsState = ProgressionRules.computeLevelsState(catalog: catalog, progressBySongId: progressMap)

        var secondsByDay: [String: Int64] = [:]
        var secondsBySong: [String: Int64] = [:]

        if let db = db {
            var stmt: OpaquePointer?
            let sql = "SELECT date_ymd, song_id, active_seconds FROM play_sessions WHERE profile_id = ?;"
            if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                sqlite3_bind_int64(stmt, 1, profileId)
                while sqlite3_step(stmt) == SQLITE_ROW {
                    let day = sqlite3_column_text(stmt, 0).map { String(cString: $0) } ?? ""
                    let sid = sqlite3_column_text(stmt, 1).map { String(cString: $0) } ?? ""
                    let secs = sqlite3_column_int64(stmt, 2)
                    secondsByDay[day, default: 0] += secs
                    secondsBySong[sid, default: 0] += secs
                }
                sqlite3_finalize(stmt)
            }
        }

        let totalSecs = secondsByDay.values.reduce(0, +)
        let activeDays = secondsByDay.keys.count
        let avgDailySecs = activeDays > 0 ? totalSecs / Int64(activeDays) : 0

        let todayStr = todayYmd ?? Self.todayYmd()
        let todayDate = Self.parseYmd(todayStr) ?? Date()
        let todaySecs = secondsByDay[todayStr] ?? 0
        var last7Secs: Int64 = 0
        let cal = Self.gregorianUtcCalendar()
        for d in 0...6 {
            if let dayDate = cal.date(byAdding: .day, value: -d, to: todayDate) {
                last7Secs += secondsByDay[Self.formatYmd(dayDate)] ?? 0
            }
        }

        let (curStreak, maxStreak) = Self.computeDayStreaks(dateStrings: Set(secondsByDay.keys), todayYmd: todayStr)

        let mostAttempted = progressMap.values.max(by: { $0.attempts < $1.attempts })
        let mostPracticedTitle: String
        if let ma = mostAttempted {
            mostPracticedTitle = catalog.findSong(ma.songId)?.title
                ?? customSongs.first(where: { $0.id == ma.songId })?.title
                ?? ma.songId
        } else if let topSongId = secondsBySong.max(by: { $0.value < $1.value })?.key {
            mostPracticedTitle = catalog.findSong(topSongId)?.title
                ?? customSongs.first(where: { $0.id == topSongId })?.title
                ?? topSongId
        } else {
            mostPracticedTitle = "—"
        }

        return HiddenStats(
            profileName: profile?.name ?? "Pianista",
            totalActiveSeconds: totalSecs,
            avgDailyActiveSeconds: avgDailySecs,
            todayActiveSeconds: todaySecs,
            last7DaysActiveSeconds: last7Secs,
            activeDaysCount: activeDays,
            currentStreakDays: curStreak,
            longestStreakDays: maxStreak,
            passedSongsCount: progressMap.values.filter { $0.stars >= 1 }.count,
            perfect100SongsCount: progressMap.values.filter { $0.isPerfect100 }.count,
            totalStars: progressMap.values.reduce(0) { $0 + $1.stars },
            goldCrowns: levelsState.filter { $0.crown == .gold }.count,
            diamondCrowns: levelsState.filter { $0.crown == .diamond }.count,
            totalAttempts: progressMap.values.reduce(0) { $0 + $1.attempts },
            mostPracticedSongTitle: mostPracticedTitle,
            mostPracticedSongAttempts: mostAttempted?.attempts ?? 0
        )
    }

    // MARK: - Pure Static Helpers

    static func shouldShowProfilePicker(profileCount: Int, profilesDisabled: Bool) -> Bool {
        !profilesDisabled && profileCount > 1
    }

    static func computeDayStreaks(dateStrings: Set<String>, todayYmd: String) -> (current: Int, longest: Int) {
        let cal = gregorianUtcCalendar()
        let dates = dateStrings.compactMap { parseYmd($0) }.sorted()
        guard !dates.isEmpty else { return (0, 0) }

        var longest = 1
        var run = 1
        for i in 1..<dates.count {
            if let expected = cal.date(byAdding: .day, value: 1, to: dates[i - 1]),
               cal.isDate(dates[i], inSameDayAs: expected) {
                run += 1
                if run > longest { longest = run }
            } else if !cal.isDate(dates[i], inSameDayAs: dates[i - 1]) {
                run = 1
            }
        }

        let dateSet = Set(dates.map { formatYmd($0) })
        let todayDate = parseYmd(todayYmd) ?? Date()
        var cursor: Date
        if dateSet.contains(formatYmd(todayDate)) {
            cursor = todayDate
        } else if let yesterday = cal.date(byAdding: .day, value: -1, to: todayDate) {
            cursor = yesterday
        } else {
            return (0, longest)
        }

        var current = 0
        while dateSet.contains(formatYmd(cursor)) {
            current += 1
            guard let prev = cal.date(byAdding: .day, value: -1, to: cursor) else { break }
            cursor = prev
        }
        return (current, longest)
    }

    static func todayYmd() -> String {
        let df = DateFormatter()
        df.calendar = Calendar(identifier: .gregorian)
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        return df.string(from: Date())
    }

    private static func gregorianUtcCalendar() -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        return cal
    }

    private static func parseYmd(_ ymd: String) -> Date? {
        let df = DateFormatter()
        df.calendar = gregorianUtcCalendar()
        df.timeZone = TimeZone(secondsFromGMT: 0)
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        return df.date(from: ymd)
    }

    private static func formatYmd(_ date: Date) -> String {
        let df = DateFormatter()
        df.calendar = gregorianUtcCalendar()
        df.timeZone = TimeZone(secondsFromGMT: 0)
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        return df.string(from: date)
    }

    private static func nowMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }
}
