package com.sadaqah.kiosk.update

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads GitHub releases for a public repo. Unauthenticated — 60 req/hr is
 * plenty for once-per-day polling. All network on Dispatchers.IO.
 */
class GitHubReleasesClient(
    private val owner: String,
    private val repo: String
) {
    /** Newest releases first as GitHub sends them; null when they could not be read. */
    suspend fun listReleases(): List<ReleaseInfo>? = withContext(Dispatchers.IO) {
        val url = URL("https://api.github.com/repos/$owner/$repo/releases?per_page=30")
        val json = httpGet(url) ?: return@withContext null
        parseReleases(json) ?: run {
            Log.e("GitHubReleases", "Could not parse the release list")
            null
        }
    }

    private fun httpGet(url: URL): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SadaqahKiosk-Updater")
            }
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText()
            else {
                Log.w("GitHubReleases", "HTTP ${conn.responseCode} for $url")
                null
            }
        } catch (e: Exception) {
            Log.e("GitHubReleases", "GET $url failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}

/** The releases in a GitHub API answer, or null if [json] is missing or not a release list. */
internal fun parseReleases(json: String?): List<ReleaseInfo>? {
    if (json == null) return null
    return try {
        val arr = JsonParser.parseString(json) as? JsonArray ?: return null
        arr.mapNotNull { parseRelease(it.asJsonObject) }
    } catch (e: Exception) {
        null
    }
}

private fun parseRelease(o: com.google.gson.JsonObject): ReleaseInfo? {
    if (o.get("draft")?.asBoolean == true) return null
    // GitHub's pre-release checkbox is carried through rather than filtered:
    // it marks the release as a preview, same as a "-preview" tag suffix.
    val flaggedPreRelease = o.get("prerelease")?.asBoolean == true
    val tag = o.get("tag_name")?.asString ?: return null
    val version = SemVer.parse(tag) ?: return null

    val assets = o.getAsJsonArray("assets") ?: return null
    val apk = assets.firstOrNull {
        val name = it.asJsonObject.get("name")?.asString.orEmpty()
        name.endsWith(".apk", ignoreCase = true)
    }?.asJsonObject ?: return null
    val apkUrl = apk.get("browser_download_url")?.asString ?: return null
    val apkSize = apk.get("size")?.asLong ?: 0L

    return ReleaseInfo(
        tag = tag,
        version = version,
        name = o.text("name") ?: tag,
        body = o.text("body").orEmpty(),
        publishedAtIso = o.get("published_at")?.asString.orEmpty(),
        apkUrl = apkUrl,
        apkSizeBytes = apkSize,
        isPreview = version.isPreview || flaggedPreRelease
    )
}

/** The string at [key], or null if it is absent or JSON null. */
private fun com.google.gson.JsonObject.text(key: String): String? =
    get(key)?.takeUnless { it.isJsonNull }?.asString
