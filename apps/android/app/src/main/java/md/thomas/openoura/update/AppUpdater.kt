package md.thomas.openoura.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {
    const val GITHUB_REPO = "derrrene/open-oura-android"
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/$GITHUB_REPO/releases/latest"

    sealed class UpdateCheck {
        data class UpToDate(val current: String, val latestTag: String) : UpdateCheck()
        data class Available(
            val current: String,
            val latestTag: String,
            val notes: String,
            val apkName: String,
            val apkUrl: String,
            val sizeBytes: Long,
        ) : UpdateCheck()
        data class Failed(val message: String) : UpdateCheck()
    }

    internal fun normalizeVersion(raw: String): List<Int> {
        val core = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        if (core.isEmpty()) return listOf(0)
        return core.split('.').map { it.toIntOrNull() ?: 0 }
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val r = normalizeVersion(remote)
        val c = normalizeVersion(current)
        val len = maxOf(r.size, c.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    fun currentVersionName(context: Context): String = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.versionName ?: "0.0.0"
    } catch (_: Exception) {
        "0.0.0"
    }

    suspend fun checkForUpdate(context: Context): UpdateCheck = withContext(Dispatchers.IO) {
        val current = currentVersionName(context)
        try {
            val conn = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "OpenOura-Android")
            }
            try {
                val code = conn.responseCode
                if (code == 404) {
                    return@withContext UpdateCheck.Failed("No GitHub release published yet.")
                }
                if (code !in 200..299) {
                    return@withContext UpdateCheck.Failed("GitHub returned HTTP $code.")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                if (tag.isEmpty()) {
                    return@withContext UpdateCheck.Failed("Release is missing a version tag.")
                }
                val notes = json.optString("body", "").trim()
                val assets = json.optJSONArray("assets")
                var apkName: String? = null
                var apkUrl: String? = null
                var sizeBytes = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = a.optString("browser_download_url", "")
                            sizeBytes = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                if (!isNewerVersion(tag, current)) {
                    return@withContext UpdateCheck.UpToDate(current = current, latestTag = tag)
                }
                if (apkName.isNullOrEmpty() || apkUrl.isNullOrEmpty()) {
                    return@withContext UpdateCheck.Failed("Release $tag has no APK asset attached.")
                }
                UpdateCheck.Available(
                    current = current,
                    latestTag = tag,
                    notes = notes,
                    apkName = apkName,
                    apkUrl = apkUrl,
                    sizeBytes = sizeBytes,
                )
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            UpdateCheck.Failed("Couldn't check for updates: ${e.message ?: e}")
        }
    }

    /**
     * Downloads the APK and launches Android's package installer.
     * Returns null when the installer was launched, or a human-readable message otherwise.
     */
    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        apkName: String,
        onProgress: (Int) -> Unit,
    ): String? {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return "Allow 'Install unknown apps' for Open Oura in Settings, then tap Download & Install again."
        }

        val apkFile = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { if (it.isFile) it.delete() }
            val safeName = apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dst = File(dir, safeName)

            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "OpenOura-Android")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    dst.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (total <= 0L) onProgress(100)
                dst
            } finally {
                conn.disconnect()
            }
        }

        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            null
        } catch (e: Exception) {
            "Couldn't launch installer: ${e.message ?: e}"
        }
    }
}
