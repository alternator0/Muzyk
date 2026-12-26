package pl.muzyk.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.muzyk.app.audio.AudioPlayerState
import pl.muzyk.app.data.CatalogRepository
import pl.muzyk.app.data.MuzykDatabase
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.ConfettiKind
import pl.muzyk.app.model.CrownType
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.MuzykThemeCatalog
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.model.UserProfile
import pl.muzyk.app.musicxml.MusicXmlParser
import pl.muzyk.app.ui.components.BarPracticeCanvas
import pl.muzyk.app.ui.components.MusicGlyphs
import pl.muzyk.app.ui.components.ScoreRollCanvas
import pl.muzyk.app.ui.components.drawMusicGlyph
import pl.muzyk.app.ui.screens.LevelsMapScreen
import pl.muzyk.app.ui.theme.MuzykTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import javax.imageio.ImageIO
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MuzykFoundationTest {

    private fun assetsCatalogDir(): File {
        val candidates = listOf(
            File("src/main/resources/catalog"),
            File("/mnt/dane/Muzyk/src/main/resources/catalog")
        )
        return candidates.first { it.exists() }
    }

    @Test
    fun catalogAndAll33TestMusicXmlFilesParseCleanly() {
        val catDir = assetsCatalogDir()
        val json = File(catDir, "catalog.json").readText(Charsets.UTF_8)
        val catalog = CatalogRepository.parseCatalogJson(json)

        assertEquals(10, catalog.levels.size)
        assertEquals(30, catalog.levels.sumOf { it.songs.size })
        assertEquals(3, catalog.extras.size)

        for (song in catalog.allSongs) {
            val xmlFile = File(catDir, song.file)
            assertTrue("Missing file ${xmlFile.path}", xmlFile.exists())
            val score = MusicXmlParser.parseBytes(
                bytes = xmlFile.readBytes(),
                fileName = song.file,
                songId = song.id,
                fallbackTitle = song.title,
                fallbackBpm = song.defaultBpm
            )
            assertTrue("${song.id} must have measures", score.measures.isNotEmpty())
            assertTrue("${song.id} must have playable notes", score.playableNotes.isNotEmpty())
            assertTrue("${song.id} durationSec must be positive", score.durationSec >= 5)
            // Level 1 and Level 2 are 1-hand RH; Levels 3..10 and Extras are 2-hand Grand Staff
            if (song.levelNumber != null && song.levelNumber <= 2) {
                assertFalse("${song.id} should be 1-hand", score.hasTwoHands)
            } else {
                assertTrue("${song.id} should be 2-hand", score.hasTwoHands)
            }
        }
    }

    @Test
    fun repeatAndVoltaUnrollingWorksCorrectly() {
        val catDir = assetsCatalogDir()
        // lvl01_03 (Panie Janie) has 8 raw measures, bars 1..4 repeated -> 12 unrolled measures!
        val panie = MusicXmlParser.parseXml(
            File(catDir, "songs/lvl01_03.musicxml").inputStream(),
            "lvl01_03"
        )
        assertEquals(12, panie.measures.size)

        // lvl09_01 (Etiuda Gwiazd) has 9 raw measures, bars 1..6 repeated with 1st ending on bar 6 and 2nd ending on bar 7:
        // Pass 1: bars 1,2,3,4,5,6 (6 bars). Pass 2: bars 1,2,3,4,5,7,8,9 (8 bars) -> total 14 unrolled bars!
        val etiuda = MusicXmlParser.parseXml(
            File(catDir, "songs/lvl09_01.musicxml").inputStream(),
            "lvl09_01"
        )
        assertEquals(14, etiuda.measures.size)

        // lvl05_03 (Zielona Polana) contains tied notes: tieStop notes must NOT count as playable attacks!
        val polana = MusicXmlParser.parseXml(
            File(catDir, "songs/lvl05_03.musicxml").inputStream(),
            "lvl05_03"
        )
        assertTrue("Expected tieStop notes in lvl05_03", polana.allNotes.any { it.tieStop })
        assertTrue("tieStop notes must not be playable attacks", polana.playableNotes.none { it.tieStop })
    }

    @Test
    fun mxlCompressedArchiveParsesCleanly() {
        val catDir = assetsCatalogDir()
        val rawXml = File(catDir, "songs/lvl01_01.musicxml").readBytes()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(
                """<?xml version="1.0"?><container><rootfiles><rootfile full-path="score.musicxml"/></rootfiles></container>"""
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("score.musicxml"))
            zos.write(rawXml)
            zos.closeEntry()
        }
        val parsed = MusicXmlParser.parseMxl(ByteArrayInputStream(baos.toByteArray()), "mxl_test")
        assertEquals(12, parsed.measures.size)
        assertTrue(parsed.playableNotes.isNotEmpty())
    }

    @Test
    fun starsConfettiCrownsUnlockAndVaultRulesMatchSpec() {
        val catDir = assetsCatalogDir()
        val catalog = CatalogRepository.parseCatalogJson(File(catDir, "catalog.json").readText(Charsets.UTF_8))

        // Stars thresholds: 70 / 80 / 90
        assertEquals(0, ProgressionRules.starsForPercent(69))
        assertEquals(1, ProgressionRules.starsForPercent(70))
        assertEquals(1, ProgressionRules.starsForPercent(79))
        assertEquals(2, ProgressionRules.starsForPercent(80))
        assertEquals(2, ProgressionRules.starsForPercent(89))
        assertEquals(3, ProgressionRules.starsForPercent(90))
        assertEquals(3, ProgressionRules.starsForPercent(100))

        // Exact 4 confetti tiers
        assertEquals(ConfettiKind.NONE, ProgressionRules.confettiForOfficialPercent(69))
        assertEquals(ConfettiKind.GREEN, ProgressionRules.confettiForOfficialPercent(70))
        assertEquals(ConfettiKind.RED_GREEN, ProgressionRules.confettiForOfficialPercent(82))
        assertEquals(ConfettiKind.GREEN_RED_BLUE, ProgressionRules.confettiForOfficialPercent(95))
        assertEquals(ConfettiKind.GOLD, ProgressionRules.confettiForOfficialPercent(100))

        // 70% + 70% + 70% on Level 1 (3 total stars!) unlocks Level 2, with GREEN confetti (no special level confetti!)
        val before70s = mapOf(
            "lvl01_01" to SongProgress(1, "lvl01_01", bestPercent = 72, stars = 1),
            "lvl01_02" to SongProgress(1, "lvl01_02", bestPercent = 75, stars = 1)
        )
        val resUnlock = ProgressionRules.buildPerformanceResult(
            catalog = catalog,
            songId = "lvl01_03",
            percent = 71,
            hitCount = 71,
            totalNotes = 100,
            extraWrongHits = 0,
            mode = PlayMode.NORMAL,
            hand = HandSelection.RIGHT,
            hasTwoHands = false,
            bpmScale = 1.0f,
            startMeasureIndex = 0,
            endMeasureIndex = 11,
            totalMeasures = 12,
            beforeProgress = before70s
        )
        assertTrue(resUnlock.isOfficialRecord)
        assertEquals(1, resUnlock.starsEarned)
        assertEquals(ConfettiKind.GREEN, resUnlock.confettiKind)
        assertEquals(2, resUnlock.unlockedNewLevelNumber)
        assertFalse(resUnlock.unlockedExtrasVault)

        // 1-hand play on a 2-hand song MUST show % but NEVER record official stars/confetti!
        val oneHandRes = ProgressionRules.buildPerformanceResult(
            catalog = catalog,
            songId = "lvl03_01",
            percent = 96,
            hitCount = 96,
            totalNotes = 100,
            extraWrongHits = 0,
            mode = PlayMode.NORMAL,
            hand = HandSelection.RIGHT,
            hasTwoHands = true,
            bpmScale = 1.0f,
            startMeasureIndex = 0,
            endMeasureIndex = 7,
            totalMeasures = 8,
            beforeProgress = emptyMap()
        )
        assertFalse(oneHandRes.isOfficialRecord)
        assertEquals(96, oneHandRes.percent)
        assertEquals(0, oneHandRes.starsEarned)
        assertEquals(ConfettiKind.NONE, oneHandRes.confettiKind)
        assertNotNull(oneHandRes.unrecordedReasonPl)

        // Gold Crown = 3★ on all 3 songs (9/9★); Diamond Crown = 3x 100%
        val goldMap = mapOf(
            "lvl01_01" to SongProgress(1, "lvl01_01", 92, 3),
            "lvl01_02" to SongProgress(1, "lvl01_02", 95, 3),
            "lvl01_03" to SongProgress(1, "lvl01_03", 100, 3)
        )
        assertEquals(CrownType.GOLD, ProgressionRules.computeLevelsState(catalog, goldMap).first().crown)

        val diamondMap = mapOf(
            "lvl01_01" to SongProgress(1, "lvl01_01", 100, 3),
            "lvl01_02" to SongProgress(1, "lvl01_02", 100, 3),
            "lvl01_03" to SongProgress(1, "lvl01_03", 100, 3)
        )
        assertEquals(CrownType.DIAMOND, ProgressionRules.computeLevelsState(catalog, diamondMap).first().crown)

        // "Inne" Vault stays locked through Level 9 and unlocks when Level 10 is reached!
        val thruLvl8 = (1..8).associate { lvl ->
            val sid = "lvl${lvl.toString().padStart(2, '0')}_01"
            sid to SongProgress(1, sid, 95, 3)
        }
        assertFalse(ProgressionRules.isExtrasVaultUnlocked(ProgressionRules.computeLevelsState(catalog, thruLvl8)))

        val thruLvl9 = thruLvl8 + ("lvl09_01" to SongProgress(1, "lvl09_01", 91, 3))
        val states9 = ProgressionRules.computeLevelsState(catalog, thruLvl9)
        assertTrue(states9.first { it.levelDef.level == 10 }.unlocked)
        assertTrue(ProgressionRules.isExtrasVaultUnlocked(states9))
    }

    @Test
    fun mysteryThemesAndProfileStartupRulesWorkCorrectly() {
        // At 0 stars: ONLY 1 unlocked theme + ONLY 1 next locked theme visible (total count hidden!)
        val view0 = MuzykThemeCatalog.visibleThemesForStars(0)
        assertEquals(1, view0.unlockedThemes.size)
        assertNotNull(view0.nextLockedTheme)
        assertEquals(3, view0.starsNeededForNext)

        // At 3 stars: 2 unlocked + 1 next locked (needs 3 more to hit 6)
        val view3 = MuzykThemeCatalog.visibleThemesForStars(3)
        assertEquals(2, view3.unlockedThemes.size)
        assertNotNull(view3.nextLockedTheme)
        assertEquals(3, view3.starsNeededForNext)

        // At 999 stars: nextLockedTheme is null
        val viewMax = MuzykThemeCatalog.visibleThemesForStars(999)
        assertNull(viewMax.nextLockedTheme)
        assertEquals(0, viewMax.starsNeededForNext)

        // Startup profile picker rules: skip when <= 1 profile OR when disabled
        assertFalse(MuzykDatabase.shouldShowProfilePicker(profileCount = 1, profilesDisabled = false))
        assertFalse(MuzykDatabase.shouldShowProfilePicker(profileCount = 3, profilesDisabled = true))
        assertTrue(MuzykDatabase.shouldShowProfilePicker(profileCount = 2, profilesDisabled = false))

        // Streak calculation
        val today = LocalDate.of(2026, 12, 26)
        val (cur, max) = MuzykDatabase.computeDayStreaks(
            setOf("2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23", "2026-12-25", "2026-12-26"),
            today
        )
        assertEquals(2, cur)
        assertEquals(4, max)
    }

    @Test
    fun allTwentyMusicGlyphsParseCleanly() {
        assertEquals(20, MusicGlyphs.all.size)
        for (glyph in MusicGlyphs.all) {
            assertTrue("${glyph.name} viewportWidth must be > 0", glyph.viewportWidth > 0f)
            assertTrue("${glyph.name} viewportHeight must be > 0", glyph.viewportHeight > 0f)
            assertTrue("${glyph.name} must contain at least one subpath", glyph.subPaths.isNotEmpty())
            for (sp in glyph.subPaths) {
                val nodes = PathParser().parsePathString(sp.pathData).toNodes()
                assertTrue("${glyph.name} path must parse to non-empty nodes", nodes.isNotEmpty())
            }
        }
    }

    @Test
    fun muzykDatabaseJsonPersistenceAndNonDestructiveDisableWork() {
        val tmpDir = Files.createTempDirectory("muzyk-db-test").toFile()
        try {
            val catalog = CatalogRepository.parseCatalogJson(
                File(assetsCatalogDir(), "catalog.json").readText(Charsets.UTF_8)
            )
            val db1 = MuzykDatabase(tmpDir)
            assertEquals(1, db1.getProfiles().size)
            assertFalse(db1.shouldShowProfilePickerOnStartup())

            val p2 = db1.addProfile("Zosia", avatarIndex = 2)
            assertEquals(2, db1.getProfiles().size)
            assertTrue(db1.shouldShowProfilePickerOnStartup())

            db1.activeProfileId = p2.id
            db1.recordOfficialAttempt(p2.id, "lvl01_01", 100)
            val today = LocalDate.of(2026, 12, 26)
            db1.recordActivePlaySeconds(p2.id, "lvl01_01", 180L, dateYmd = today.minusDays(1).toString())
            db1.recordActivePlaySeconds(p2.id, "lvl01_01", 120L, dateYmd = today.toString())
            db1.profilesDisabled = true
            db1.selectedThemeId = "ocean_calm"

            // Reload from disk and verify everything survived + disabling profiles deleted nothing
            val db2 = MuzykDatabase(tmpDir)
            assertEquals(2, db2.getProfiles().size)
            assertTrue(db2.profilesDisabled)
            assertFalse(db2.shouldShowProfilePickerOnStartup())
            assertEquals(p2.id, db2.activeProfileId)
            assertEquals("ocean_calm", db2.selectedThemeId)

            val prog = db2.getProgressForProfile(p2.id)["lvl01_01"]
            assertNotNull(prog)
            assertEquals(100, prog!!.bestPercent)
            assertEquals(3, prog.stars)

            val stats = db2.computeHiddenStats(p2.id, catalog, today = today)
            assertEquals("Zosia", stats.profileName)
            assertEquals(300L, stats.totalActiveSeconds)
            assertEquals(150L, stats.avgDailyActiveSeconds)
            assertEquals(2, stats.currentStreakDays)
            assertEquals(2, stats.longestStreakDays)
            assertEquals(1, stats.passedSongsCount)
            assertEquals(1, stats.perfect100SongsCount)
            assertEquals(3, stats.totalStars)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun allBundledAudioSamplesAndIconResourcesExist() {
        val loader = MuzykFoundationTest::class.java
        val iconStream = loader.getResourceAsStream("/icon.png")
        assertNotNull("/icon.png resource must exist", iconStream)
        val iconBytes = iconStream!!.use { it.readBytes() }
        assertTrue("/icon.png must not be empty", iconBytes.size > 100)
        assertNotNull("/icon.png must decode with ImageIO", ImageIO.read(ByteArrayInputStream(iconBytes)))

        val catalogStream = loader.getResourceAsStream("/catalog/catalog.json")
        assertNotNull("/catalog/catalog.json resource must exist", catalogStream)
        assertTrue(catalogStream!!.use { it.readBytes() }.isNotEmpty())

        val sampleMidis = (36..84 step 3).toList()
        assertEquals(17, sampleMidis.size)
        for (midi in sampleMidis) {
            val path = "/samples/piano/p_$midi.wav"
            val s = loader.getResourceAsStream(path)
            assertNotNull("Missing bundled piano sample $path", s)
            val bytes = s!!.use { it.readBytes() }
            assertTrue("Sample $path too small: ${bytes.size}", bytes.size > 1000)
            val header = String(bytes.copyOfRange(0, 4), Charsets.US_ASCII)
            assertEquals("Sample $path must start with RIFF header", "RIFF", header)
        }
    }

    @Test
    fun composeDesktopHeadlessSceneRendersScreensIconsAndAll20Glyphs() {
        val catDir = assetsCatalogDir()
        val catalog = CatalogRepository.parseCatalogJson(
            File(catDir, "catalog.json").readText(Charsets.UTF_8)
        )
        val levels = ProgressionRules.computeLevelsState(catalog, emptyMap())
        val score = MusicXmlParser.parseXml(
            File(catDir, "songs/lvl03_01.musicxml").inputStream(),
            "lvl03_01"
        )

        val scene = ImageComposeScene(width = 1024, height = 720)
        try {
            // Frame 1: LevelsMapScreen (verifies Material3 1.13.0 + material-icons-extended 1.7.3 compatibility)
            scene.setContent {
                MuzykTheme {
                    LevelsMapScreen(
                        levels = levels,
                        extrasVaultUnlocked = false,
                        extrasCount = catalog.extras.size,
                        customSongsCount = 0,
                        activeProfile = UserProfile(id = 1L, name = "Pianista", avatarIndex = 0, createdAtMs = 0L),
                        profilesEnabled = true,
                        audioState = AudioPlayerState(),
                        bannerMessage = null,
                        onDismissBanner = {},
                        onSelectSong = { _, _ -> },
                        onTogglePlaySong = {},
                        onSeekSongMs = { _, _ -> },
                        onOpenExtrasVault = {},
                        onOpenCustomSongs = {},
                        onOpenSettings = {}
                    )
                }
            }
            val img1 = scene.render()
            assertEquals(1024, img1.width)
            assertEquals(720, img1.height)
            img1.close()

            // Verify app icon converts cleanly to Compose Painter once Skia graphics are registered
            val iconPainter = MuzykFoundationTest::class.java.getResourceAsStream("/icon.png")
                ?.use { ImageIO.read(it) }?.toPainter()
            assertNotNull("App icon should convert to Compose Painter", iconPainter)

            // Frame 2: All 20 MusicGlyphs (real Skia Path parsing + drawing) + ScoreRollCanvas + BarPracticeCanvas
            scene.setContent {
                MuzykTheme {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                            MusicGlyphs.all.forEachIndexed { idx, glyph ->
                                assertTrue("${glyph.name} must produce non-empty Skia paths", glyph.parsedPaths.isNotEmpty())
                                drawMusicGlyph(
                                    glyph = glyph,
                                    left = 16f + idx * 44f,
                                    top = 24f,
                                    size = Size(28f, 48f),
                                    color = Color.Black
                                )
                            }
                        }
                        ScoreRollCanvas(
                            score = score,
                            currentBeatProvider = { 0.0 },
                            isPlaying = false,
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                        )
                        BarPracticeCanvas(
                            score = score,
                            currentMeasureIndex = 0,
                            isPlaying = false,
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                        )
                    }
                }
            }
            val img2 = scene.render()
            assertEquals(1024, img2.width)
            assertEquals(720, img2.height)
            img2.close()
        } finally {
            scene.close()
        }
    }
}
