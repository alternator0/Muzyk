import Foundation

// MARK: - Score Models

enum ClefKind: String, Codable {
    case treble
    case bass
}

enum HandSelection: String, CaseIterable, Identifiable, Codable {
    case left
    case both
    case right

    var id: String { rawValue }

    var labelPl: String {
        switch self {
        case .left: return "Lewa"
        case .both: return "Obie"
        case .right: return "Prawa"
        }
    }
}

enum PlayMode: String, CaseIterable, Identifiable, Codable {
    case practice
    case normal
    case listen

    var id: String { rawValue }

    var labelPl: String {
        switch self {
        case .practice: return "Trening"
        case .normal: return "Normalny"
        case .listen: return "Odsłuch"
        }
    }
}

enum NoteEvalState: Equatable {
    case pending
    case hit
    case missed
}

enum NoteDurationType: Equatable {
    case whole
    case half
    case quarter
    case eighth
    case sixteenth
    case thirtySecond
}

struct TimeSignature: Equatable {
    var beats: Int = 4
    var beatType: Int = 4

    /// Number of quarter-note beats per measure (e.g. 4/4 -> 4.0, 3/4 -> 3.0, 6/8 -> 3.0, 2/4 -> 2.0).
    var quarterBeatsPerMeasure: Double {
        Double(beats) * (4.0 / Double(max(1, beatType)))
    }

    var label: String { "\(beats)/\(beatType)" }
}

/// Single musical event (note or rest) inside an unrolled, linear score timeline.
struct ScoreNote: Identifiable, Equatable {
    let id: Int
    let measureIndex: Int
    /// 1 = Right Hand (Treble), 2 = Left Hand (Bass).
    let staff: Int
    let voice: Int
    let isRest: Bool
    let isChordMember: Bool
    let step: Character
    let alter: Int
    let octave: Int
    /// MIDI note number (0...127), or -1 if rest.
    let midi: Int
    /// Diatonic staff position (`octave * 7 + letterIndex`, where C4 = 28).
    let staffPosition: Int
    let startBeatInMeasure: Double
    let startBeat: Double
    let durationBeats: Double
    let startTimeMs: Int64
    let durationMs: Int64
    let noteType: NoteDurationType
    let dotted: Bool
    let tieStart: Bool
    let tieStop: Bool

    /// True if this note requires a fresh key strike (not a rest and not a tied continuation).
    var isPlayableAttack: Bool {
        !isRest && !tieStop && midi >= 0 && midi <= 127
    }

    func matchesHand(_ hand: HandSelection, hasTwoHands: Bool) -> Bool {
        if !hasTwoHands { return true }
        switch hand {
        case .both: return true
        case .right: return staff == 1
        case .left: return staff == 2
        }
    }
}

struct ScoreMeasure: Identifiable, Equatable {
    var id: Int { index }
    let index: Int
    let displayNumber: Int
    let originalMeasureNumber: Int
    let fifths: Int
    let timeSignature: TimeSignature
    let bpm: Int
    let startBeat: Double
    let durationBeats: Double
    let startTimeMs: Int64
    let durationMs: Int64
    let notes: [ScoreNote]
}

final class ParsedScore {
    let songId: String
    let title: String
    let composer: String
    let baseBpm: Int
    let hasTwoHands: Bool
    let initialFifths: Int
    let initialTimeSignature: TimeSignature
    let measures: [ScoreMeasure]
    let allNotes: [ScoreNote]
    let playableNotes: [ScoreNote]
    let totalBeats: Double
    let totalDurationMs: Int64

    init(
        songId: String,
        title: String,
        composer: String,
        baseBpm: Int,
        hasTwoHands: Bool,
        initialFifths: Int,
        initialTimeSignature: TimeSignature,
        measures: [ScoreMeasure],
        allNotes: [ScoreNote],
        totalBeats: Double,
        totalDurationMs: Int64
    ) {
        self.songId = songId
        self.title = title
        self.composer = composer
        self.baseBpm = baseBpm
        self.hasTwoHands = hasTwoHands
        self.initialFifths = initialFifths
        self.initialTimeSignature = initialTimeSignature
        self.measures = measures
        self.allNotes = allNotes
        self.playableNotes = allNotes.filter { $0.isPlayableAttack }
        self.totalBeats = totalBeats
        self.totalDurationMs = totalDurationMs
    }

    var durationSec: Int {
        max(1, Int((totalDurationMs + 500) / 1000))
    }

    func formattedDuration() -> String {
        Self.formatSecondsAsMinSec(durationSec)
    }

    func playableNotesForHand(_ hand: HandSelection) -> [ScoreNote] {
        playableNotes.filter { $0.matchesHand(hand, hasTwoHands: hasTwoHands) }
    }

    func playableNotesInRange(
        hand: HandSelection,
        startMeasureIndex: Int,
        endMeasureIndex: Int
    ) -> [ScoreNote] {
        playableNotes.filter {
            $0.measureIndex >= startMeasureIndex &&
                $0.measureIndex <= endMeasureIndex &&
                $0.matchesHand(hand, hasTwoHands: hasTwoHands)
        }
    }

    /// Converts a quarter-note beat position into elapsed ms at the given tempo scale (1.0 = base BPM).
    func beatToMs(_ beat: Double, bpmScale: Float = 1.0) -> Int64 {
        let scale = Double(max(0.25, min(2.5, bpmScale)))
        guard let first = measures.first else { return 0 }
        let clampedBeat = max(0.0, min(totalBeats, beat))
        let m = measures.last(where: { $0.startBeat <= clampedBeat + 1e-6 }) ?? first
        let deltaBeats = max(0.0, clampedBeat - m.startBeat)
        let msPerQuarter = 60_000.0 / Double(max(30, m.bpm))
        let baseMs = Double(m.startTimeMs) + deltaBeats * msPerQuarter
        return Int64((baseMs / scale).rounded())
    }

    /// Converts elapsed ms (at `bpmScale`) into quarter-note beat position.
    func msToBeat(_ ms: Int64, bpmScale: Float = 1.0) -> Double {
        let scale = Double(max(0.25, min(2.5, bpmScale)))
        guard let first = measures.first else { return 0.0 }
        let baseMs = min(Double(totalDurationMs), Double(max(0, ms)) * scale)
        let m = measures.last(where: { Double($0.startTimeMs) <= baseMs + 0.5 }) ?? first
        let deltaMs = max(0.0, baseMs - Double(m.startTimeMs))
        let msPerQuarter = 60_000.0 / Double(max(30, m.bpm))
        return max(0.0, min(totalBeats, m.startBeat + deltaMs / msPerQuarter))
    }

    static func formatSecondsAsMinSec(_ seconds: Int) -> String {
        let safe = max(0, seconds)
        let mins = safe / 60
        let secs = safe % 60
        return String(format: "%d:%02d", mins, secs)
    }
}

// MARK: - Catalog Models

struct SongEntry: Identifiable, Equatable, Codable {
    let id: String
    let title: String
    let composer: String
    let file: String
    let defaultBpm: Int
    let durationSec: Int
    let levelNumber: Int?
    let isExtra: Bool
    let isCustom: Bool

    init(
        id: String,
        title: String,
        composer: String = "",
        file: String,
        defaultBpm: Int = 96,
        durationSec: Int = 0,
        levelNumber: Int? = nil,
        isExtra: Bool = false,
        isCustom: Bool = false
    ) {
        self.id = id
        self.title = title
        self.composer = composer
        self.file = file
        self.defaultBpm = defaultBpm
        self.durationSec = durationSec
        self.levelNumber = levelNumber
        self.isExtra = isExtra
        self.isCustom = isCustom
    }

    func formattedDuration() -> String {
        ParsedScore.formatSecondsAsMinSec(durationSec)
    }
}

struct LevelDef: Identifiable, Equatable {
    var id: Int { level }
    let level: Int
    let title: String
    let songs: [SongEntry]
}

struct CatalogData: Equatable {
    let catalogVersion: Int
    let levels: [LevelDef]
    let extras: [SongEntry]

    init(catalogVersion: Int = 1, levels: [LevelDef] = [], extras: [SongEntry] = []) {
        self.catalogVersion = catalogVersion
        self.levels = levels
        self.extras = extras
    }

    var allSongs: [SongEntry] {
        levels.flatMap { $0.songs } + extras
    }

    func findSong(_ songId: String) -> SongEntry? {
        allSongs.first(where: { $0.id == songId })
    }
}

// MARK: - Progress & Settings Models

enum CrownType: Equatable {
    case none
    case gold
    case diamond
}

enum ConfettiKind: Equatable {
    case none
    case green
    case redGreen
    case greenRedBlue
    case gold
}

struct UserProfile: Identifiable, Equatable {
    let id: Int64
    let name: String
    let avatarIndex: Int
    let createdAtMs: Int64

    init(id: Int64, name: String, avatarIndex: Int = 0, createdAtMs: Int64 = 0) {
        self.id = id
        self.name = name
        self.avatarIndex = avatarIndex
        self.createdAtMs = createdAtMs
    }
}

enum ProfileAvatars {
    static let avatars: [String] = ["🎹", "🦊", "🐼", "🦁", "🐰", "🦉", "🐬", "🌟"]

    static func avatar(for index: Int) -> String {
        let count = avatars.count
        let safeIndex = ((index % count) + count) % count
        return avatars[safeIndex]
    }
}

struct SongProgress: Equatable {
    let profileId: Int64
    let songId: String
    let bestPercent: Int
    let stars: Int
    let attempts: Int
    let updatedAtMs: Int64

    init(
        profileId: Int64,
        songId: String,
        bestPercent: Int = 0,
        stars: Int = 0,
        attempts: Int = 0,
        updatedAtMs: Int64 = 0
    ) {
        self.profileId = profileId
        self.songId = songId
        self.bestPercent = bestPercent
        self.stars = stars
        self.attempts = attempts
        self.updatedAtMs = updatedAtMs
    }

    var isPerfect100: Bool { bestPercent >= 100 }
}

struct LevelComputedState: Identifiable, Equatable {
    var id: Int { levelDef.level }
    let levelDef: LevelDef
    let unlocked: Bool
    let totalStars: Int
    let maxStars: Int
    let crown: CrownType
    let songProgressMap: [String: SongProgress]
}

struct MetronomeSettings: Equatable {
    var defaultVolume: Float = 0.70
    var countInVolume: Float = 0.85
    /// 0 = Klasyczny drewniany, 1 = Delikatny, 2 = Wyraźny dzwonek.
    var clickStyle: Int = 0
}

struct HiddenStats: Equatable {
    var profileName: String = ""
    var totalActiveSeconds: Int64 = 0
    var avgDailyActiveSeconds: Int64 = 0
    var todayActiveSeconds: Int64 = 0
    var last7DaysActiveSeconds: Int64 = 0
    var activeDaysCount: Int = 0
    var currentStreakDays: Int = 0
    var longestStreakDays: Int = 0
    var passedSongsCount: Int = 0
    var perfect100SongsCount: Int = 0
    var totalStars: Int = 0
    var goldCrowns: Int = 0
    var diamondCrowns: Int = 0
    var totalAttempts: Int = 0
    var mostPracticedSongTitle: String = "—"
    var mostPracticedSongAttempts: Int = 0
}

struct PerformanceResult: Equatable {
    let percent: Int
    let hitCount: Int
    let totalNotes: Int
    let extraWrongHits: Int
    let starsEarned: Int
    let isPerfect100: Boolean
    let isOfficialRecord: Bool
    let unrecordedReasonPl: String?
    let previousBestPercent: Int
    let isNewPersonalBest: Bool
    let confettiKind: ConfettiKind
    let unlockedNewLevelNumber: Int?
    let unlockedExtrasVault: Bool
}

typealias Boolean = Bool

struct TimingCalibrationSettings: Equatable {
    var hitToleranceMs: Int = 240
    var earlyBonusMs: Int = 60
    var timingOffsetMs: Int = 0
    var lastMeasuredMedianMs: Int = 0

    var effectiveEarlyWindowMs: Int64 {
        Int64(max(180, min(460, hitToleranceMs + earlyBonusMs)))
    }

    var effectiveLateWindowMs: Int64 {
        Int64(max(180, min(400, hitToleranceMs)))
    }
}

enum CalibrationPhase: Equatable {
    case idle
    case waitingForGreen
    case greenNow
    case tooEarly
    case trialRecorded
    case finished
}

struct CalibrationUiState: Equatable {
    var active: Bool = false
    var phase: CalibrationPhase = .idle
    var currentTrialIndex: Int = 0
    var totalTrials: Int = 5
    var recordedTrialsMs: [Int64] = []
    var lastTrialMs: Int64? = nil
    var computedMedianMs: Int64 = 0
    var computedAvgMs: Int64 = 0
    var recommendedToleranceMs: Int = 240
}

// MARK: - Theme Models (Mystery Themes: NEVER expose total count!)

struct MuzykThemeDef: Identifiable, Equatable {
    let id: String
    let namePl: String
    let subtitlePl: String
    let requiredStars: Int
    let isDark: Bool
    let primaryHex: UInt32
    let secondaryHex: UInt32
    let backgroundHex: UInt32
    let surfaceHex: UInt32
    let accentHex: UInt32
}

struct ThemeCatalogView: Equatable {
    let unlockedThemes: [MuzykThemeDef]
    let nextLockedTheme: MuzykThemeDef?
    let starsNeededForNext: Int
}

enum MuzykThemeCatalog {
    private static let allThemes: [MuzykThemeDef] = [
        MuzykThemeDef(
            id: "classic_light",
            namePl: "Słoneczne Pianino",
            subtitlePl: "Jasny, czysty motyw startowy",
            requiredStars: 0,
            isDark: false,
            primaryHex: 0x2B6CB0,
            secondaryHex: 0x38A169,
            backgroundHex: 0xF7FAFC,
            surfaceHex: 0xFFFFFF,
            accentHex: 0xECC94B
        ),
        MuzykThemeDef(
            id: "ocean_breeze",
            namePl: "Morska Fala",
            subtitlePl: "Turkus i głęboki błękit oceanu",
            requiredStars: 3,
            isDark: false,
            primaryHex: 0x0077B6,
            secondaryHex: 0x00B4D8,
            backgroundHex: 0xF0F9FF,
            surfaceHex: 0xFFFFFF,
            accentHex: 0xFFB703
        ),
        MuzykThemeDef(
            id: "emerald_forest",
            namePl: "Szmaragdowy Las",
            subtitlePl: "Spokojna zieleń i ciepły bursztyn",
            requiredStars: 6,
            isDark: false,
            primaryHex: 0x2D6A4F,
            secondaryHex: 0x52B788,
            backgroundHex: 0xF2FAF5,
            surfaceHex: 0xFFFFFF,
            accentHex: 0xF4A261
        ),
        MuzykThemeDef(
            id: "midnight_cosmos",
            namePl: "Kosmiczna Noc",
            subtitlePl: "Ciemne niebo z fioletową mgławicą",
            requiredStars: 10,
            isDark: true,
            primaryHex: 0x8B5CF6,
            secondaryHex: 0x38BDF8,
            backgroundHex: 0x0F172A,
            surfaceHex: 0x1E293B,
            accentHex: 0xFBBF24
        ),
        MuzykThemeDef(
            id: "sunset_adventure",
            namePl: "Zachód Słońca",
            subtitlePl: "Ciepły koral i złocisty pomarańcz",
            requiredStars: 15,
            isDark: false,
            primaryHex: 0xEA580C,
            secondaryHex: 0xF59E0B,
            backgroundHex: 0xFFF7ED,
            surfaceHex: 0xFFFFFF,
            accentHex: 0xDB2777
        ),
        MuzykThemeDef(
            id: "neon_arcade",
            namePl: "Neonowy Salon",
            subtitlePl: "Ciemny motyw w stylu retro gier",
            requiredStars: 21,
            isDark: true,
            primaryHex: 0x22D3EE,
            secondaryHex: 0xF472B6,
            backgroundHex: 0x090D16,
            surfaceHex: 0x161D2E,
            accentHex: 0xA3E635
        ),
        MuzykThemeDef(
            id: "berry_pastel",
            namePl: "Jagodowy Pastel",
            subtitlePl: "Delikatny lawendowy i malinowy",
            requiredStars: 28,
            isDark: false,
            primaryHex: 0x7C3AED,
            secondaryHex: 0xEC4899,
            backgroundHex: 0xFAF5FF,
            surfaceHex: 0xFFFFFF,
            accentHex: 0x10B981
        ),
        MuzykThemeDef(
            id: "royal_gold",
            namePl: "Królewskie Złoto",
            subtitlePl: "Elegancki granat i złote klawisze",
            requiredStars: 36,
            isDark: true,
            primaryHex: 0xF59E0B,
            secondaryHex: 0x60A5FA,
            backgroundHex: 0x111827,
            surfaceHex: 0x1F2937,
            accentHex: 0xFDE047
        ),
        MuzykThemeDef(
            id: "crimson_concert",
            namePl: "Sala Koncertowa",
            subtitlePl: "Głęboki aksamit i ciepłe światło sceny",
            requiredStars: 48,
            isDark: true,
            primaryHex: 0xFB7185,
            secondaryHex: 0xFBBF24,
            backgroundHex: 0x1A1016,
            surfaceHex: 0x291923,
            accentHex: 0x34D399
        ),
        MuzykThemeDef(
            id: "diamond_master",
            namePl: "Diamentowa Korona",
            subtitlePl: "Lśniący błękit diamentu dla mistrzów",
            requiredStars: 65,
            isDark: true,
            primaryHex: 0x67E8F9,
            secondaryHex: 0xA5B4FC,
            backgroundHex: 0x0A1622,
            surfaceHex: 0x13263A,
            accentHex: 0xFDE68A
        )
    ]

    static func findById(_ id: String) -> MuzykThemeDef {
        allThemes.first(where: { $0.id == id }) ?? allThemes[0]
    }

    static func isUnlocked(themeId: String, totalStars: Int) -> Bool {
        totalStars >= findById(themeId).requiredStars
    }

    /// Mystery progression: reveals ONLY unlocked themes and the SINGLE next locked theme.
    static func visibleThemesForStars(_ totalStars: Int) -> ThemeCatalogView {
        let unlocked = allThemes.filter { totalStars >= $0.requiredStars }
        let nextLocked = allThemes.first(where: { totalStars < $0.requiredStars })
        let needed = nextLocked.map { max(1, $0.requiredStars - totalStars) } ?? 0
        return ThemeCatalogView(
            unlockedThemes: unlocked,
            nextLockedTheme: nextLocked,
            starsNeededForNext: needed
        )
    }

    static func mysteryNextThemeHintPl(_ view: ThemeCatalogView) -> String? {
        guard view.nextLockedTheme != nil else { return nil }
        return "Tajemniczy motyw — jeszcze \(view.starsNeededForNext) ★ do odblokowania"
    }
}
