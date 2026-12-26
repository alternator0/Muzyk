package pl.muzyk.app.model

data class SongEntry(
    val id: String,
    val title: String,
    val composer: String = "",
    /** Relative path inside catalog root, e.g. "songs/lvl01_01.musicxml". */
    val file: String,
    val defaultBpm: Int = 96,
    val durationSec: Int = 0,
    /** Level number (1, 2, ...), or null for standalone songs in the "Inne" vault or custom folder. */
    val levelNumber: Int? = null,
    val isExtra: Boolean = false,
    val isCustom: Boolean = false
) {
    fun formattedDuration(): String = ParsedScore.formatSecondsAsMinSec(durationSec)
}

data class LevelDef(
    val level: Int,
    val title: String,
    val songs: List<SongEntry>
)

data class CatalogData(
    val catalogVersion: Int = 1,
    val levels: List<LevelDef> = emptyList(),
    val extras: List<SongEntry> = emptyList()
) {
    val allSongs: List<SongEntry>
        get() = levels.flatMap { it.songs } + extras

    fun findSong(songId: String): SongEntry? = allSongs.firstOrNull { it.id == songId }
}
