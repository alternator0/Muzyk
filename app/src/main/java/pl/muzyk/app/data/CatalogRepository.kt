package pl.muzyk.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.muzyk.app.BuildConfig
import pl.muzyk.app.engine.ProgressionRules
import pl.muzyk.app.model.CatalogData
import pl.muzyk.app.model.LevelDef
import pl.muzyk.app.model.ParsedScore
import pl.muzyk.app.model.SongEntry
import pl.muzyk.app.musicxml.MusicXmlParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class CatalogSyncResult(
    val success: Boolean,
    val messagePl: String,
    val downloadedSongs: Int = 0,
    val catalog: CatalogData? = null
)

/**
 * Loads `catalog.json` and `.musicxml`/`.mxl` songs with seamless offline + GitHub remote sync:
 * 1) Bundled fallback in `assets/catalog/` always works 100% offline.
 * 2) Downloaded updates live in `filesDir/catalog/` and override bundled files when newer.
 * 3) Remote sync fetches `<baseUrl>/catalog.json` + missing/new song files over HTTPS without APK updates.
 */
class CatalogRepository(private val context: Context) {

    private val localCatalogDir = File(context.filesDir, "catalog")
    private val customDir = File(context.filesDir, "custom_songs")
    private val customFilesDir = File(customDir, "files")
    private val customIndexFile = File(customDir, "custom_catalog.json")
    private val scoreCache = ConcurrentHashMap<String, ParsedScore>()

    fun loadCatalog(): CatalogData {
        val bundledJson = runCatching {
            context.assets.open("catalog/catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
        val bundled = bundledJson?.let { parseCatalogJson(it) } ?: CatalogData()

        val syncedFile = File(localCatalogDir, "catalog.json")
        val synced = if (syncedFile.exists()) {
            runCatching { parseCatalogJson(syncedFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else null

        val active = if (synced != null && synced.catalogVersion >= bundled.catalogVersion && synced.levels.isNotEmpty()) {
            synced
        } else {
            bundled
        }
        return active
    }

    fun loadSongScore(song: SongEntry): ParsedScore {
        scoreCache[song.id]?.let { return it }
        val bytes = if (song.isCustom) {
            File(context.filesDir, song.file.trimStart('/')).readBytes()
        } else {
            readSongBytes(song.file)
        }
        val parsed = MusicXmlParser.parseBytes(
            bytes = bytes,
            fileName = song.file,
            songId = song.id,
            fallbackTitle = song.title,
            fallbackBpm = song.defaultBpm
        )
        scoreCache[song.id] = parsed
        return parsed
    }

    fun loadCustomSongs(): List<SongEntry> {
        if (!customIndexFile.exists()) return emptyList()
        val parsed = runCatching {
            parseCustomCatalogJson(customIndexFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
        return parsed.filter { entry ->
            val f = File(context.filesDir, entry.file.trimStart('/'))
            f.exists() && f.length() > 0L
        }
    }

    fun importCustomSong(bytes: ByteArray, displayName: String): Result<SongEntry> = runCatching {
        require(bytes.isNotEmpty()) { "Wybrany plik jest pusty" }
        val cleanName = displayName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "utwor.musicxml" }
        val fallbackTitle = cleanName.substringBeforeLast('.').ifBlank { "Własny utwór" }
        val songId = "${ProgressionRules.CUSTOM_SONG_ID_PREFIX}${System.currentTimeMillis()}_${(1000..9999).random()}"

        val parsed = MusicXmlParser.parseBytes(
            bytes = bytes,
            fileName = cleanName,
            songId = songId,
            fallbackTitle = fallbackTitle
        )
        require(parsed.measures.isNotEmpty() && parsed.playableNotes.isNotEmpty()) {
            "Plik nie zawiera nut do zagrania"
        }

        val isZipMagic = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()
        val ext = if (cleanName.lowercase().endsWith(".mxl") || isZipMagic) ".mxl" else ".musicxml"
        val relPath = "custom_songs/files/$songId$ext"

        customFilesDir.mkdirs()
        val targetFile = File(customFilesDir, "$songId$ext")
        val tmpFile = File(customFilesDir, "$songId$ext.tmp")
        tmpFile.writeBytes(bytes)
        if (!tmpFile.renameTo(targetFile)) {
            targetFile.writeBytes(bytes)
            tmpFile.delete()
        }

        scoreCache[songId] = parsed

        val entry = SongEntry(
            id = songId,
            title = parsed.title,
            composer = parsed.composer,
            file = relPath,
            defaultBpm = parsed.baseBpm,
            durationSec = parsed.durationSec,
            levelNumber = null,
            isExtra = false,
            isCustom = true
        )

        val updated = listOf(entry) + loadCustomSongs()
        saveCustomIndex(updated)
        entry
    }

    fun deleteCustomSong(songId: String): Boolean {
        val current = loadCustomSongs()
        val target = current.firstOrNull { it.id == songId } ?: return false
        val backingFile = File(context.filesDir, target.file.trimStart('/'))
        backingFile.delete()
        scoreCache.remove(songId)
        val remaining = current.filterNot { it.id == songId }
        saveCustomIndex(remaining)
        return true
    }

    private fun saveCustomIndex(songs: List<SongEntry>) {
        customDir.mkdirs()
        val json = serializeCustomCatalogJson(songs)
        val tmp = File(customDir, "custom_catalog.json.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(customIndexFile)) {
            customIndexFile.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun clearScoreCache() {
        scoreCache.clear()
    }

    private fun readSongBytes(relativeFile: String): ByteArray {
        val cleanRel = relativeFile.trimStart('/')
        val localFile = File(localCatalogDir, cleanRel)
        if (localFile.exists() && localFile.length() > 0L) {
            return localFile.readBytes()
        }
        return context.assets.open("catalog/$cleanRel").use { it.readBytes() }
    }

    /**
     * Fetches remote `catalog.json` and any missing MusicXML files from GitHub RAW / HTTPS host.
     */
    suspend fun syncFromRemote(baseUrl: String): CatalogSyncResult = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isBlank() || !normalizedBase.startsWith("http")) {
            return@withContext CatalogSyncResult(
                success = false,
                messagePl = "Podaj poprawny adres HTTPS repozytorium z catalog.json"
            )
        }
        try {
            val catalogBytes = downloadBytes("$normalizedBase/catalog.json")
            val catalogText = String(catalogBytes, Charsets.UTF_8)
            val remoteCatalog = parseCatalogJson(catalogText)
            if (remoteCatalog.levels.isEmpty() && remoteCatalog.extras.isEmpty()) {
                return@withContext CatalogSyncResult(
                    success = false,
                    messagePl = "Zdalny catalog.json jest pusty lub niepoprawny"
                )
            }

            localCatalogDir.mkdirs()
            var downloadedCount = 0

            for (song in remoteCatalog.allSongs) {
                val cleanRel = song.file.trimStart('/')
                val targetFile = File(localCatalogDir, cleanRel)
                val existsInAssets = runCatching {
                    context.assets.open("catalog/$cleanRel").close()
                    true
                }.getOrDefault(false)

                if (!targetFile.exists() && !existsInAssets) {
                    val songBytes = downloadBytes("$normalizedBase/$cleanRel")
                    targetFile.parentFile?.mkdirs()
                    val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
                    tmp.writeBytes(songBytes)
                    tmp.renameTo(targetFile)
                    downloadedCount++
                }
            }

            val catFile = File(localCatalogDir, "catalog.json")
            val tmpCat = File(localCatalogDir, "catalog.json.tmp")
            tmpCat.writeText(catalogText, Charsets.UTF_8)
            tmpCat.renameTo(catFile)
            scoreCache.clear()

            val msg = if (downloadedCount > 0) {
                "Zaktualizowano katalog! Pobrano $downloadedCount nowych utworów."
            } else {
                "Katalog jest aktualny (wersja ${remoteCatalog.catalogVersion})."
            }
            CatalogSyncResult(true, msg, downloadedCount, remoteCatalog)
        } catch (e: Exception) {
            CatalogSyncResult(
                success = false,
                messagePl = "Nie udało się połączyć: ${e.message ?: "brak sieci"}"
            )
        }
    }

    private fun downloadBytes(urlString: String): ByteArray {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            requestMethod = "GET"
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Default GitHub RAW URL derived from MUZYK_GITHUB_REPO in gradle.properties. */
        val DEFAULT_REMOTE_BASE_URL: String = if (BuildConfig.DEFAULT_GITHUB_REPO.isNotBlank()) {
            "https://raw.githubusercontent.com/${BuildConfig.DEFAULT_GITHUB_REPO}/main"
        } else {
            ""
        }

        @Suppress("UNCHECKED_CAST")
        fun parseCatalogJson(jsonText: String): CatalogData {
            val root = SimpleJson.parseObject(jsonText)
            val version = (root["catalogVersion"] as? Number)?.toInt() ?: 1

            val rawLevels = (root["levels"] as? List<Any?>).orEmpty()
            val levels = rawLevels.mapNotNull { item ->
                val obj = item as? Map<String, Any?> ?: return@mapNotNull null
                val lvlNum = (obj["level"] as? Number)?.toInt() ?: return@mapNotNull null
                val title = (obj["title"] as? String)?.ifBlank { "Poziom $lvlNum" } ?: "Poziom $lvlNum"
                val songs = ((obj["songs"] as? List<Any?>).orEmpty()).mapNotNull { sItem ->
                    parseSongObj(sItem as? Map<String, Any?>, levelNumber = lvlNum, isExtra = false)
                }
                LevelDef(level = lvlNum, title = title, songs = songs)
            }.sortedBy { it.level }

            val rawExtras = (root["extras"] as? List<Any?>).orEmpty()
            val extras = rawExtras.mapNotNull { sItem ->
                parseSongObj(sItem as? Map<String, Any?>, levelNumber = null, isExtra = true)
            }

            return CatalogData(
                catalogVersion = version,
                levels = levels,
                extras = extras
            )
        }

        private fun parseSongObj(
            obj: Map<String, Any?>?,
            levelNumber: Int?,
            isExtra: Boolean,
            isCustom: Boolean = false
        ): SongEntry? {
            if (obj == null) return null
            val id = (obj["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            val title = (obj["title"] as? String)?.takeIf { it.isNotBlank() } ?: id
            val file = (obj["file"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            val composer = (obj["composer"] as? String).orEmpty()
            val bpm = (obj["defaultBpm"] as? Number)?.toInt()?.coerceIn(24, 280) ?: 96
            val dur = (obj["durationSec"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            return SongEntry(
                id = id,
                title = title,
                composer = composer,
                file = file,
                defaultBpm = bpm,
                durationSec = dur,
                levelNumber = levelNumber,
                isExtra = isExtra,
                isCustom = isCustom
            )
        }

        @Suppress("UNCHECKED_CAST")
        fun parseCustomCatalogJson(jsonText: String): List<SongEntry> {
            val root = SimpleJson.parseObject(jsonText)
            val rawSongs = (root["songs"] as? List<Any?>).orEmpty()
            return rawSongs.mapNotNull { item ->
                parseSongObj(item as? Map<String, Any?>, levelNumber = null, isExtra = false, isCustom = true)
            }
        }

        fun serializeCustomCatalogJson(songs: List<SongEntry>): String {
            val sb = StringBuilder()
            sb.append("{\n  \"songs\": [\n")
            songs.forEachIndexed { idx, s ->
                sb.append("    {\n")
                sb.append("      \"id\": \"").append(escapeJson(s.id)).append("\",\n")
                sb.append("      \"title\": \"").append(escapeJson(s.title)).append("\",\n")
                sb.append("      \"composer\": \"").append(escapeJson(s.composer)).append("\",\n")
                sb.append("      \"file\": \"").append(escapeJson(s.file)).append("\",\n")
                sb.append("      \"defaultBpm\": ").append(s.defaultBpm).append(",\n")
                sb.append("      \"durationSec\": ").append(s.durationSec).append("\n")
                sb.append("    }")
                if (idx < songs.lastIndex) sb.append(',')
                sb.append('\n')
            }
            sb.append("  ]\n}\n")
            return sb.toString()
        }

        private fun escapeJson(value: String): String {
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
    }
}
