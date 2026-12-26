import XCTest
@testable import Muzyk

final class MuzykTests: XCTestCase {

    // MARK: - 1. All 33 Bundled MusicXML Songs Parse Cleanly

    func testAllBundledCatalogAndMusicXmlSongsParse() throws {
        let repo = CatalogRepository()
        let catalog = repo.loadCatalog()
        XCTAssertFalse(catalog.levels.isEmpty, "Bundled catalog must have levels")
        XCTAssertEqual(catalog.allSongs.count, 33, "Expected 33 songs (30 levels + 3 extras)")

        for song in catalog.allSongs {
            let score = try repo.loadSongScore(song)
            XCTAssertFalse(score.measures.isEmpty, "\(song.id) must have measures")
            XCTAssertFalse(score.playableNotes.isEmpty, "\(song.id) must have playable notes")
            XCTAssertGreaterThan(score.totalDurationMs, 1000, "\(song.id) duration should be > 1s")
        }
    }

    // MARK: - 2. Repeat & Volta Unrolling + Tie Stop

    func testRepeatVoltaUnrollingAndTieStop() throws {
        let xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <work><work-title>Volta Test</work-title></work>
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes>
                <divisions>1</divisions>
                <key><fifths>0</fifths></key>
                <time><beats>4</beats><beat-type>4</beat-type></time>
              </attributes>
              <barline location="left"><repeat direction="forward"/></barline>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><tie type="start"/></note>
            </measure>
            <measure number="2">
              <barline location="left"><ending number="1" type="start"/></barline>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><tie type="stop"/></note>
              <barline location="right"><ending number="1" type="stop"/><repeat direction="backward"/></barline>
            </measure>
            <measure number="3">
              <barline location="left"><ending number="2" type="start"/></barline>
              <note><pitch><step>G</step><octave>4</octave></pitch><duration>4</duration><type>whole</type></note>
              <barline location="right"><ending number="2" type="stop"/></barline>
            </measure>
          </part>
        </score-partwise>
        """
        let score = try MusicXmlParser.parseXml(Data(xml.utf8), songId: "volta_test")
        // Unrolled: M1, M2(ending 1), M1, M3(ending 2) = 4 measures
        XCTAssertEqual(score.measures.count, 4)
        XCTAssertEqual(score.measures[0].originalMeasureNumber, 1)
        XCTAssertEqual(score.measures[1].originalMeasureNumber, 2)
        XCTAssertEqual(score.measures[2].originalMeasureNumber, 1)
        XCTAssertEqual(score.measures[3].originalMeasureNumber, 3)
        // Tied continuation note in M2 is NOT counted as a playable attack
        XCTAssertEqual(score.measures[1].notes.first?.isPlayableAttack, false)
        XCTAssertEqual(score.playableNotes.count, 3)
    }

    // MARK: - 3. DEFLATE .mxl, BOM, Multi-Part Piano, Pickup, Metronome Half=60 -> 120 BPM

    func testDeflateMxlWithBomMultiPartPianoPickupAndHalfNoteMetronome() throws {
        let bom: [UInt8] = [0xEF, 0xBB, 0xBF]
        let xmlString = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <work><work-title>MXL Hardened</work-title></work>
          <part-list>
            <score-part id="P1"><part-name>Violin</part-name></score-part>
            <score-part id="P2"><part-name>Piano</part-name></score-part>
          </part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
              <note><pitch><step>A</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>
            </measure>
          </part>
          <part id="P2">
            <measure number="0" implicit="yes">
              <attributes>
                <divisions>1</divisions>
                <key><fifths>1</fifths></key>
                <time><beats>4</beats><beat-type>4</beat-type></time>
                <staves>2</staves>
              </attributes>
              <direction><direction-type><metronome><beat-unit>half</beat-unit><per-minute>60</per-minute></metronome></direction-type></direction>
              <note><cue/><pitch><step>E</step><octave>5</octave></pitch><duration>1</duration><type>quarter</type><staff>1</staff></note>
              <note><pitch><step>D</step><octave>5</octave></pitch><duration>1</duration><type>quarter</type><staff>1</staff></note>
            </measure>
            <measure number="1">
              <note><pitch><step>G</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><staff>1</staff><notations><tied type="start"/></notations></note>
              <backup><duration>4</duration></backup>
              <note><pitch><step>G</step><octave>3</octave></pitch><duration>4</duration><type>whole</type><staff>2</staff></note>
            </measure>
          </part>
        </score-partwise>
        """
        var xmlData = Data(bom)
        xmlData.append(Data(xmlString.utf8))
        let containerXml = Data("""
        <?xml version="1.0" encoding="UTF-8"?>
        <container><rootfiles><rootfile full-path="score.musicxml"/></rootfiles></container>
        """.utf8)
        let mxlData = ZipWriter.createArchive(entries: [
            (name: "META-INF/container.xml", data: containerXml),
            (name: "score.musicxml", data: xmlData)
        ], compress: true)

        let score = try MusicXmlParser.parseData(mxlData, fileName: "test.mxl", songId: "mxl_1")
        XCTAssertEqual(score.title, "MXL Hardened")
        XCTAssertTrue(score.hasTwoHands, "Should pick 2-staff Piano part P2")
        XCTAssertEqual(score.baseBpm, 120, "half=60 must scale to quarter=120 BPM")
        XCTAssertEqual(score.measures[0].durationBeats, 1.0, accuracy: 0.001, "Pickup measure should keep 1 beat")
        XCTAssertEqual(score.measures[0].notes.count, 1, "<cue/> note must be skipped")
        XCTAssertEqual(score.measures[1].notes.first(where: { $0.staff == 1 })?.tieStart, true)
    }

    // MARK: - 4. Three-Bar Tie Chain Root Mapping

    func testThreeBarTieChainRootPropagation() throws {
        let xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><tie type="start"/></note>
            </measure>
            <measure number="2">
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><tie type="stop"/><tie type="start"/></note>
            </measure>
            <measure number="3">
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type><tie type="stop"/></note>
            </measure>
          </part>
        </score-partwise>
        """
        let score = try MusicXmlParser.parseXml(Data(xml.utf8), songId: "tie_chain")
        let rootMap = MusicNotationDrawing.buildTieChainRootMap(score: score)
        let n0 = score.allNotes[0]
        let n1 = score.allNotes[1]
        let n2 = score.allNotes[2]
        XCTAssertEqual(rootMap[n1.id], n0.id)
        XCTAssertEqual(rootMap[n2.id], n0.id)
        let states: [Int: NoteEvalState] = [n0.id: .hit]
        XCTAssertEqual(MusicNotationDrawing.resolveNoteEvalState(note: n2, noteStates: states, tieRootMap: rootMap), .hit)
    }

    // MARK: - 5. Performance Evaluator + Strict 99% Cap + Wrong Key Penalty

    func testEvaluatorWrongKeyPenaltyAndStrict99Guard() throws {
        let xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
              <direction><sound tempo="120"/></direction>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note>
              <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note>
              <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note>
              <note><pitch><step>F</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note>
            </measure>
          </part>
        </score-partwise>
        """
        let score = try MusicXmlParser.parseXml(Data(xml.utf8), songId: "eval_test")
        let eval = PerformanceEvaluator(score: score)
        _ = eval.startNormal(hand: .both, bpmScale: 1.0)
        // Hit all 4 target notes accurately
        _ = eval.onNormalNoteOn(midi: 60, playheadBeat: 0.0)
        _ = eval.onNormalNoteOn(midi: 62, playheadBeat: 1.0)
        _ = eval.onNormalNoteOn(midi: 64, playheadBeat: 2.0)
        _ = eval.onNormalNoteOn(midi: 65, playheadBeat: 3.0)
        XCTAssertEqual(eval.normalSnapshot().currentPercent, 100)

        // Adding a stray wrong key drops score below 100% (strict cap <= 99)
        _ = eval.onNormalNoteOn(midi: 61, playheadBeat: 3.2)
        XCTAssertEqual(eval.normalSnapshot().extraWrongHits, 1)
        XCTAssertLessThanOrEqual(eval.normalSnapshot().currentPercent, 99)
        XCTAssertEqual(eval.normalSnapshot().currentPercent, 75)
    }

    func testCalibrationCalculatorMedianAndBounds() {
        let res = CalibrationCalculator.computeFromTrialsMs([300, 200, 250, 280, 240])
        XCTAssertEqual(res.medianMs, 250)
        XCTAssertEqual(res.recommendedToleranceMs, 225)
    }

    // MARK: - 6. Progression Rules, Confetti Tiers, Vault & Custom Exclusion

    func testProgressionRulesAndMysteryThemes() {
        XCTAssertEqual(ProgressionRules.starsForPercent(69), 0)
        XCTAssertEqual(ProgressionRules.starsForPercent(70), 1)
        XCTAssertEqual(ProgressionRules.starsForPercent(80), 2)
        XCTAssertEqual(ProgressionRules.starsForPercent(90), 3)

        XCTAssertEqual(ProgressionRules.confettiForOfficialPercent(69), .none)
        XCTAssertEqual(ProgressionRules.confettiForOfficialPercent(75), .green)
        XCTAssertEqual(ProgressionRules.confettiForOfficialPercent(85), .redGreen)
        XCTAssertEqual(ProgressionRules.confettiForOfficialPercent(95), .greenRedBlue)
        XCTAssertEqual(ProgressionRules.confettiForOfficialPercent(100), .gold)

        let prog: [String: SongProgress] = [
            "lvl01_01": SongProgress(profileId: 1, songId: "lvl01_01", bestPercent: 95, stars: 3),
            "custom_999": SongProgress(profileId: 1, songId: "custom_999", bestPercent: 100, stars: 3)
        ]
        XCTAssertEqual(ProgressionRules.totalStarsEarned(prog), 3, "custom_* songs must be excluded from totalStarsEarned")

        let view0 = MuzykThemeCatalog.visibleThemesForStars(0)
        XCTAssertEqual(view0.unlockedThemes.count, 1)
        XCTAssertNotNil(view0.nextLockedTheme)
        XCTAssertEqual(view0.starsNeededForNext, 3)

        let view65 = MuzykThemeCatalog.visibleThemesForStars(65)
        XCTAssertNil(view65.nextLockedTheme)
    }

    // MARK: - 7. PlayTimeTracker 25s Inactivity Cap

    func testPlayTimeTrackerInactivityCap() {
        var clock: Int64 = 100_000
        let tracker = PlayTimeTracker(inactivityTimeoutMs: 25_000, nowMs: { clock })
        tracker.start(songId: "lvl01_01")
        clock += 10_000
        tracker.recordActivity()
        clock += 60_000 // idle for 60s -> should cap at 25s
        XCTAssertEqual(tracker.totalTrackedSeconds(), 35)
        XCTAssertTrue(tracker.isPausedForInactivity)
    }

    // MARK: - 8. Metronome Beat Marks (4/4 vs 6/8)

    func testMetronomeBeatMarksSimpleAndCompound() throws {
        let xml68 = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>2</divisions><time><beats>6</beats><beat-type>8</beat-type></time></attributes>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>6</duration><type>half</type><dot/></note>
            </measure>
          </part>
        </score-partwise>
        """
        let score = try MusicXmlParser.parseXml(Data(xml68.utf8), songId: "m68")
        let marks = SongAudioPlayer.buildMetronomeBeats(score: score, startBeat: 0.0, endBeat: 3.0)
        XCTAssertEqual(marks.count, 2)
        XCTAssertEqual(marks[0], MetronomeBeatMark(beat: 0.0, isDownbeat: true))
        XCTAssertEqual(marks[1], MetronomeBeatMark(beat: 1.5, isDownbeat: false))
    }

    // MARK: - 9. JSON Round-Trip & AppUpdateChecker

    func testCustomCatalogJsonRoundTripAndAppUpdateChecker() {
        let sample = [
            SongEntry(id: "custom_1", title: "Etiuda \"C\"", composer: "Chopin", file: "custom_songs/files/custom_1.mxl", defaultBpm: 120, durationSec: 45, isCustom: true)
        ]
        let json = CatalogRepository.serializeCustomCatalogJson(sample)
        let parsed = CatalogRepository.parseCustomCatalogJson(json)
        XCTAssertEqual(parsed.count, 1)
        XCTAssertEqual(parsed[0].title, "Etiuda \"C\"")
        XCTAssertEqual(parsed[0].isCustom, true)

        XCTAssertEqual(AppUpdateChecker.parseOwnerRepo("https://github.com/alternator0/Muzyk")?.0, "alternator0")
        XCTAssertEqual(AppUpdateChecker.parseOwnerRepo("alternator0/Muzyk")?.1, "Muzyk")
        XCTAssertTrue(AppUpdateChecker.isRemoteNewer(remoteTag: "ios-v1.2", currentVersion: "1.0"))
        XCTAssertFalse(AppUpdateChecker.isRemoteNewer(remoteTag: "ios-v1.0", currentVersion: "1.0"))
    }

    // MARK: - 10. SQLite CRUD, Non-Destructive Profile Disable & Streaks

    func testSqliteProfilesProgressAndStreaks() {
        let tmpUrl = FileManager.default.temporaryDirectory.appendingPathComponent("muzyk_test_\(UUID().uuidString).sqlite")
        let suiteName = "muzyk_test_\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suiteName)!
        defer {
            try? FileManager.default.removeItem(at: tmpUrl)
            defaults.removePersistentDomain(forName: suiteName)
        }

        let db = MuzykDatabase(dbURL: tmpUrl, defaults: defaults)
        XCTAssertEqual(db.getProfiles().count, 1)
        XCTAssertFalse(db.shouldShowProfilePickerOnStartup())

        let p2 = db.addProfile(name: "Kuzyn", avatarIndex: 2)
        XCTAssertEqual(db.getProfiles().count, 2)
        XCTAssertTrue(db.shouldShowProfilePickerOnStartup())

        db.profilesDisabled = true
        XCTAssertFalse(db.shouldShowProfilePickerOnStartup())
        XCTAssertEqual(db.getProfiles().count, 2, "Disabling profiles must NEVER delete profile rows")

        db.recordOfficialAttempt(profileId: p2.id, songId: "lvl01_01", percent: 92)
        db.recordActivePlaySeconds(profileId: p2.id, songId: "lvl01_01", activeSeconds: 120, dateYmd: "2026-12-25")
        db.recordActivePlaySeconds(profileId: p2.id, songId: "lvl01_01", activeSeconds: 180, dateYmd: "2026-12-26")

        let stats = db.computeHiddenStats(profileId: p2.id, catalog: CatalogData(), todayYmd: "2026-12-26")
        XCTAssertEqual(stats.totalActiveSeconds, 300)
        XCTAssertEqual(stats.currentStreakDays, 2)
        XCTAssertEqual(stats.longestStreakDays, 2)
        XCTAssertEqual(stats.totalStars, 3)

        let (cur, best) = MuzykDatabase.computeDayStreaks(
            dateStrings: ["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-10"],
            todayYmd: "2026-12-10"
        )
        XCTAssertEqual(cur, 1)
        XCTAssertEqual(best, 3)
    }

    // MARK: - 11. All 20 Music Glyphs Parse Non-Empty CGPaths

    func testAllTwentyMusicGlyphsParseNonEmpty() {
        XCTAssertEqual(MusicGlyphs.all.count, 20)
        for glyph in MusicGlyphs.all {
            let paths = glyph.parsedPaths
            XCTAssertFalse(paths.isEmpty, "\(glyph.name) must have at least one path")
            let anyNonEmpty = paths.contains { !$0.path.isEmpty && $0.path.boundingBox.width > 0 && $0.path.boundingBox.height > 0 }
            XCTAssertTrue(anyNonEmpty, "\(glyph.name) bounding box must be non-empty")
        }
    }
}
