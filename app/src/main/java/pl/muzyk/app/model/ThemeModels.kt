package pl.muzyk.app.model

data class MuzykThemeDef(
    val id: String,
    val namePl: String,
    val subtitlePl: String,
    val requiredStars: Int,
    val isDark: Boolean,
    val primaryArgb: Long,
    val secondaryArgb: Long,
    val backgroundArgb: Long,
    val surfaceArgb: Long,
    val accentArgb: Long
)

/**
 * Mystery theme projection: NEVER exposes how many themes exist in total!
 * Only shows already unlocked themes plus the SINGLE next locked theme.
 */
data class ThemeCatalogView(
    val unlockedThemes: List<MuzykThemeDef>,
    val nextLockedTheme: MuzykThemeDef?,
    val starsNeededForNext: Int
)

object MuzykThemeCatalog {
    private val ALL_THEMES: List<MuzykThemeDef> = listOf(
        MuzykThemeDef(
            id = "classic_light",
            namePl = "Słoneczne Pianino",
            subtitlePl = "Jasny, czysty motyw startowy",
            requiredStars = 0,
            isDark = false,
            primaryArgb = 0xFF2B6CB0,
            secondaryArgb = 0xFF38A169,
            backgroundArgb = 0xFFF7FAFC,
            surfaceArgb = 0xFFFFFFFF,
            accentArgb = 0xFFECC94B
        ),
        MuzykThemeDef(
            id = "ocean_breeze",
            namePl = "Morska Fala",
            subtitlePl = "Turkus i głęboki błękit oceanu",
            requiredStars = 3,
            isDark = false,
            primaryArgb = 0xFF0077B6,
            secondaryArgb = 0xFF00B4D8,
            backgroundArgb = 0xFFF0F9FF,
            surfaceArgb = 0xFFFFFFFF,
            accentArgb = 0xFFFFB703
        ),
        MuzykThemeDef(
            id = "emerald_forest",
            namePl = "Szmaragdowy Las",
            subtitlePl = "Spokojna zieleń i ciepły bursztyn",
            requiredStars = 6,
            isDark = false,
            primaryArgb = 0xFF2D6A4F,
            secondaryArgb = 0xFF52B788,
            backgroundArgb = 0xFFF2FAF5,
            surfaceArgb = 0xFFFFFFFF,
            accentArgb = 0xFFF4A261
        ),
        MuzykThemeDef(
            id = "midnight_cosmos",
            namePl = "Kosmiczna Noc",
            subtitlePl = "Ciemne niebo z fioletową mgławicą",
            requiredStars = 10,
            isDark = true,
            primaryArgb = 0xFF8B5CF6,
            secondaryArgb = 0xFF38BDF8,
            backgroundArgb = 0xFF0F172A,
            surfaceArgb = 0xFF1E293B,
            accentArgb = 0xFFFBBF24
        ),
        MuzykThemeDef(
            id = "sunset_adventure",
            namePl = "Zachód Słońca",
            subtitlePl = "Ciepły koral i złocisty pomarańcz",
            requiredStars = 15,
            isDark = false,
            primaryArgb = 0xFFEA580C,
            secondaryArgb = 0xFFF59E0B,
            backgroundArgb = 0xFFFFF7ED,
            surfaceArgb = 0xFFFFFFFF,
            accentArgb = 0xFFDB2777
        ),
        MuzykThemeDef(
            id = "neon_arcade",
            namePl = "Neonowy Salon",
            subtitlePl = "Ciemny motyw w stylu retro gier",
            requiredStars = 21,
            isDark = true,
            primaryArgb = 0xFF22D3EE,
            secondaryArgb = 0xFFF472B6,
            backgroundArgb = 0xFF090D16,
            surfaceArgb = 0xFF161D2E,
            accentArgb = 0xFFA3E635
        ),
        MuzykThemeDef(
            id = "berry_pastel",
            namePl = "Jagodowy Pastel",
            subtitlePl = "Delikatny lawendowy i malinowy",
            requiredStars = 28,
            isDark = false,
            primaryArgb = 0xFF7C3AED,
            secondaryArgb = 0xFFEC4899,
            backgroundArgb = 0xFFFAF5FF,
            surfaceArgb = 0xFFFFFFFF,
            accentArgb = 0xFF10B981
        ),
        MuzykThemeDef(
            id = "royal_gold",
            namePl = "Królewskie Złoto",
            subtitlePl = "Elegancki granat i złote klawisze",
            requiredStars = 36,
            isDark = true,
            primaryArgb = 0xFFF59E0B,
            secondaryArgb = 0xFF60A5FA,
            backgroundArgb = 0xFF111827,
            surfaceArgb = 0xFF1F2937,
            accentArgb = 0xFFFDE047
        ),
        MuzykThemeDef(
            id = "crimson_concert",
            namePl = "Sala Koncertowa",
            subtitlePl = "Głęboki aksamit i ciepłe światło sceny",
            requiredStars = 48,
            isDark = true,
            primaryArgb = 0xFFFB7185,
            secondaryArgb = 0xFFFBBF24,
            backgroundArgb = 0xFF1A1016,
            surfaceArgb = 0xFF291923,
            accentArgb = 0xFF34D399
        ),
        MuzykThemeDef(
            id = "diamond_master",
            namePl = "Diamentowa Korona",
            subtitlePl = "Lśniący błękit diamentu dla mistrzów",
            requiredStars = 65,
            isDark = true,
            primaryArgb = 0xFF67E8F9,
            secondaryArgb = 0xFFA5B4FC,
            backgroundArgb = 0xFF0A1622,
            surfaceArgb = 0xFF13263A,
            accentArgb = 0xFFFDE68A
        )
    )

    fun findById(id: String): MuzykThemeDef =
        ALL_THEMES.firstOrNull { it.id == id } ?: ALL_THEMES.first()

    fun isUnlocked(themeId: String, totalStars: Int): Boolean {
        val theme = findById(themeId)
        return totalStars >= theme.requiredStars
    }

    /**
     * Mystery progression: reveals ONLY already-unlocked themes and the SINGLE next locked theme.
     * Never exposes the remaining locked themes or total count!
     */
    fun visibleThemesForStars(totalStars: Int): ThemeCatalogView {
        val unlocked = ALL_THEMES.filter { totalStars >= it.requiredStars }
        val nextLocked = ALL_THEMES.firstOrNull { totalStars < it.requiredStars }
        val needed = if (nextLocked != null) (nextLocked.requiredStars - totalStars).coerceAtLeast(1) else 0
        return ThemeCatalogView(
            unlockedThemes = unlocked,
            nextLockedTheme = nextLocked,
            starsNeededForNext = needed
        )
    }
}
