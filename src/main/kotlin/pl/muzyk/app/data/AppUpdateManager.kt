package pl.muzyk.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val releaseNotes: String,
    val assetName: String?,
    val assetDownloadUrl: String?,
    val assetSizeBytes: Long,
    val htmlUrl: String
)

enum class AppUpdatePhase {
    IDLE,
    CHECKING,
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    ERROR
}

data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.IDLE,
    val statusMessage: String? = null,
    val latestTag: String? = null,
    val releasePageUrl: String? = null,
    val msiDownloadUrl: String? = null
)

/**
 * Strictly manual GitHub Releases checker for Desktop (Windows `.msi` / Linux `.deb` & `.tar.gz`).
 * Zero background checks, zero notifications.
 */
class AppUpdateManager {

    suspend fun checkLatestRelease(repoInput: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        val pair = parseOwnerRepo(repoInput)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Wpisz repozytorium w formacie uzytkownik/Muzyk lub pełny link GitHub.")
            )
        val (owner, repo) = pair
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases?per_page=20"

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Muzyk-Desktop")
            }
            val code = conn.responseCode
            when (code) {
                in 200..299 -> {
                    val jsonText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val info = parseReleasesListJson(jsonText)
                        ?: return@withContext Result.failure(
                            IllegalStateException("Brak wydania desktopowego (Windows/Linux) w repozytorium $owner/$repo.")
                        )
                    Result.success(info)
                }
                404 -> Result.failure(
                    IllegalStateException("Brak opublikowanego wydania w repozytorium $owner/$repo.")
                )
                403 -> Result.failure(
                    IllegalStateException("Przekroczono limit zapytań GitHub API. Spróbuj później.")
                )
                else -> Result.failure(
                    IllegalStateException("Błąd odpowiedzi GitHub (HTTP $code).")
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("Nie udało się sprawdzić aktualizacji: ${e.message ?: "brak połączenia"}")
            )
        } finally {
            conn?.disconnect()
        }
    }

    fun openReleaseInBrowser(url: String) {
        val opened = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (!opened && isCurrentOsLinux()) {
            runCatching { ProcessBuilder("xdg-open", url).start() }
        }
    }

    companion object {
        const val DEFAULT_GITHUB_REPO = "alternator0/Muzyk"
        const val APP_VERSION_NAME = "1.0.0"
        const val APP_VERSION_CODE = 1

        private val SLUG_REGEX = Regex("^[A-Za-z0-9._-]+$")

        fun isCurrentOsLinux(): Boolean =
            System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("linux")

        fun parseOwnerRepo(input: String): Pair<String, String>? {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isBlank()) return null

            val candidate = when {
                trimmed.startsWith("https://github.com/", ignoreCase = true) ->
                    trimmed.substring("https://github.com/".length)
                trimmed.startsWith("http://github.com/", ignoreCase = true) ->
                    trimmed.substring("http://github.com/".length)
                trimmed.startsWith("https://raw.githubusercontent.com/", ignoreCase = true) ->
                    trimmed.substring("https://raw.githubusercontent.com/".length)
                trimmed.startsWith("http://raw.githubusercontent.com/", ignoreCase = true) ->
                    trimmed.substring("http://raw.githubusercontent.com/".length)
                trimmed.startsWith("github.com/", ignoreCase = true) ->
                    trimmed.substring("github.com/".length)
                trimmed.contains("://") -> return null
                else -> trimmed
            }

            val segments = candidate.split('/').filter { it.isNotBlank() }
            if (segments.size < 2) return null

            val owner = segments[0].trim()
            val repo = segments[1].trim().removeSuffix(".git")
            if (owner.isBlank() || repo.isBlank()) return null
            if (!SLUG_REGEX.matches(owner) || !SLUG_REGEX.matches(repo)) return null
            return owner to repo
        }

        @Suppress("UNCHECKED_CAST")
        fun parseReleasesListJson(
            jsonText: String,
            isLinuxOs: Boolean = isCurrentOsLinux()
        ): GitHubReleaseInfo? {
            val parsed = SimpleJson.parse(jsonText.trimStart()) as? List<Any?> ?: return null
            val releases = parsed.mapNotNull { it as? Map<String, Any?> }
                .mapNotNull { parseSingleReleaseObj(it, isLinuxOs) }
            return releases.firstOrNull { !it.assetDownloadUrl.isNullOrBlank() }
                ?: releases.firstOrNull {
                    it.tagName.startsWith("desktop-", ignoreCase = true) ||
                        it.tagName.startsWith("windows-", ignoreCase = true)
                }
        }

        @Suppress("UNCHECKED_CAST")
        fun parseSingleReleaseObj(
            root: Map<String, Any?>,
            isLinuxOs: Boolean = isCurrentOsLinux()
        ): GitHubReleaseInfo? {
            val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
            if (tagName.isEmpty()) return null
            val releaseName = (root["name"] as? String)?.trim().orEmpty().ifBlank { tagName }
            val body = (root["body"] as? String)?.trim().orEmpty()
            val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()

            val assets = (root["assets"] as? List<Any?>).orEmpty()
                .mapNotNull { it as? Map<String, Any?> }
                .filter { !(it["browser_download_url"] as? String).isNullOrBlank() }

            fun findByExt(ext: String): Map<String, Any?>? = assets.firstOrNull { asset ->
                (asset["name"] as? String).orEmpty().endsWith(ext, ignoreCase = true)
            }

            val chosenAsset = if (isLinuxOs) {
                findByExt(".deb") ?: findByExt(".tar.gz") ?: findByExt(".msi")
            } else {
                findByExt(".msi")
            }

            return GitHubReleaseInfo(
                tagName = tagName,
                releaseName = releaseName,
                releaseNotes = body,
                assetName = (chosenAsset?.get("name") as? String)?.trim(),
                assetDownloadUrl = (chosenAsset?.get("browser_download_url") as? String)?.trim(),
                assetSizeBytes = (chosenAsset?.get("size") as? Number)?.toLong() ?: 0L,
                htmlUrl = htmlUrl
            )
        }

        fun isRemoteNewer(remoteTag: String, currentVersion: String): Boolean {
            val remoteParts = parseVersionParts(remoteTag)
            val localParts = parseVersionParts(currentVersion)
            if (remoteParts.isEmpty()) return false
            val maxLen = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r > l) return true
                if (r < l) return false
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int> {
            val cleaned = raw.trim()
                .removePrefix("desktop-v").removePrefix("DESKTOP-V")
                .removePrefix("desktop-").removePrefix("DESKTOP-")
                .removePrefix("windows-v").removePrefix("WINDOWS-V")
                .removePrefix("windows-").removePrefix("WINDOWS-")
                .removePrefix("v").removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .trim()
            if (cleaned.isEmpty()) return emptyList()
            return cleaned.split('.').mapNotNull { it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } }
        }

        fun formatSizeMb(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }
    }
}
