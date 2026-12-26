package pl.muzyk.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val releaseNotes: String,
    val apkName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

enum class AppUpdatePhase {
    IDLE,
    CHECKING,
    DOWNLOADING,
    NEEDS_INSTALL_PERMISSION,
    UP_TO_DATE,
    ERROR
}

data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.IDLE,
    val statusMessage: String? = null,
    val downloadProgress: Float = 0f,
    val latestTag: String? = null,
    val hasDownloadedApk: Boolean = false
)

/**
 * Strictly manual GitHub Releases self-updater (zero background checks, zero notifications).
 * Uses only JDK HttpURLConnection + zero-dependency SimpleJson + Android FileProvider.
 */
class AppUpdateManager(private val context: Context) {

    fun cachedUpdateApkFile(): File = File(File(context.cacheDir, "updates"), "muzyk-update.apk")

    suspend fun checkLatestRelease(repoInput: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        val pair = parseOwnerRepo(repoInput)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Wpisz repozytorium w formacie uzytkownik/Muzyk lub pełny link GitHub.")
            )
        val (owner, repo) = pair
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Muzyk-Android")
            }
            val code = conn.responseCode
            when (code) {
                in 200..299 -> {
                    val jsonText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    Result.success(parseLatestReleaseJson(jsonText))
                }
                404 -> Result.failure(
                    IllegalStateException("Brak opublikowanego wydania (Release) w repozytorium $owner/$repo.")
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

    suspend fun downloadApk(
        downloadUrl: String,
        expectedSizeBytes: Long,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val targetFile = cachedUpdateApkFile()
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")

        var currentUrl = downloadUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (redirects <= 5) {
                conn?.disconnect()
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 10000
                    readTimeout = 30000
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "Muzyk-Android")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: return@withContext Result.failure(IllegalStateException("Nieprawidłowe przekierowanie podczas pobierania."))
                    currentUrl = if (loc.startsWith("http", ignoreCase = true)) {
                        loc
                    } else {
                        URL(URL(currentUrl), loc).toString()
                    }
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("Nie udało się pobrać APK (HTTP $code)."))
                }

                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSizeBytes
                var downloaded = 0L
                var lastReportMs = 0L

                conn.inputStream.use { input ->
                    tmpFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (totalBytes > 0L && (now - lastReportMs >= 80L || downloaded >= totalBytes)) {
                                lastReportMs = now
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }

                if (tmpFile.length() < 100L) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException("Pobrany plik jest pusty lub uszkodzony."))
                }

                // Verify ZIP/APK magic bytes ('P', 'K')
                val magic = ByteArray(2)
                tmpFile.inputStream().use { it.read(magic) }
                if (magic[0] != 0x50.toByte() || magic[1] != 0x4B.toByte()) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException("Pobrany plik nie jest poprawnym archiwum APK."))
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                onProgress(1f)
                return@withContext Result.success(targetFile)
            }
            Result.failure(IllegalStateException("Zbyt wiele przekierowań podczas pobierania APK."))
        } catch (e: Exception) {
            tmpFile.delete()
            Result.failure(IllegalStateException("Błąd pobierania APK: ${e.message ?: "brak połączenia"}"))
        } finally {
            conn?.disconnect()
        }
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun createInstallPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        private val SLUG_REGEX = Regex("^[A-Za-z0-9._-]+$")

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
        fun parseLatestReleaseJson(jsonText: String): GitHubReleaseInfo {
            val clean = jsonText.trimStart()
            if (!clean.startsWith("{")) {
                throw IllegalArgumentException("Nieprawidłowa odpowiedź JSON z GitHub API.")
            }
            val root = SimpleJson.parseObject(clean)
            val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
            val releaseName = (root["name"] as? String)?.trim().orEmpty().ifBlank { tagName }
            val body = (root["body"] as? String)?.trim().orEmpty()
            val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()

            val assets = (root["assets"] as? List<Any?>).orEmpty().mapNotNull { it as? Map<String, Any?> }
            val apkAssets = assets.filter { asset ->
                val name = (asset["name"] as? String).orEmpty()
                name.endsWith(".apk", ignoreCase = true) &&
                    !(asset["browser_download_url"] as? String).isNullOrBlank()
            }
            val chosenApk = apkAssets.firstOrNull { asset ->
                val name = (asset["name"] as? String).orEmpty()
                !name.contains("debug", ignoreCase = true)
            } ?: apkAssets.firstOrNull()

            return GitHubReleaseInfo(
                tagName = tagName,
                releaseName = releaseName,
                releaseNotes = body,
                apkName = (chosenApk?.get("name") as? String)?.trim(),
                apkDownloadUrl = (chosenApk?.get("browser_download_url") as? String)?.trim(),
                apkSizeBytes = (chosenApk?.get("size") as? Number)?.toLong() ?: 0L,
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
                .removePrefix("v")
                .removePrefix("V")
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
