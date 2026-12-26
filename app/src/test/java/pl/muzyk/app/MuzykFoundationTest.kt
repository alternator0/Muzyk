package pl.muzyk.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.muzyk.app.data.CatalogRepository
import pl.muzyk.app.data.MuzykDatabase
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.ConfettiKind
import pl.muzyk.app.model.CrownType
import pl.muzyk.app.model.HandSelection
import pl.muzyk.app.model.MuzykThemeCatalog
import pl.muzyk.app.model.PlayMode
import pl.muzyk.app.model.SongProgress
import pl.muzyk.app.musicxml.MusicXmlParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MuzykFoundationTest {

    private fun assetsCatalogDir(): File {
        val candidates = listOf(
            File("src/main/assets/catalog"),
            File("app/src/main/assets/catalog"),
            File("/mnt/dane/Muzyk/app/src/main/assets/catalog")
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
}
