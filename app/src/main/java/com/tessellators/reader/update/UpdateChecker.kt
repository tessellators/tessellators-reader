package com.tessellators.reader.update

import com.tessellators.reader.BuildConfig
import com.tessellators.reader.settings.SettingsStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/** The only network code in the app: one anonymous request to the GitHub release list, opt-in. */
class UpdateChecker(private val settings: SettingsStore) {

    sealed interface Result {
        data class Available(val version: String) : Result
        data object UpToDate : Result
        /** GitHub answers 404 while the repository is private. */
        data object NotPublic : Result
        data object Failed : Result
    }

    /** Quiet check at app start, at most once a day and only after opting in. */
    suspend fun checkIfDue() {
        val s = settings.settings.first()
        val now = System.currentTimeMillis()
        if (s.updateChecks == true && now - s.lastUpdateCheck !in 0..<DAY_MS) check()
    }

    suspend fun check(): Result {
        if (settings.settings.first().updateChecks != true) return Result.Failed
        return try {
            val tags = withContext(Dispatchers.IO) { fetchTags() } ?: return Result.NotPublic
            val newest = Version.newest(BuildConfig.VERSION_NAME, tags)?.toString()
            settings.setUpdateResult(System.currentTimeMillis(), newest)
            if (newest == null) Result.UpToDate else Result.Available(newest)
        } catch (_: IOException) {
            Result.Failed
        } catch (_: JSONException) {
            Result.Failed
        }
    }

    /** null when the repository is not visible. The list includes betas, unlike "releases/latest". */
    private fun fetchTags(): List<String>? {
        val connection = URL("https://api.github.com/repositories/$REPO_ID/releases?per_page=20").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "tessellators-reader")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
            val releases = JSONArray(connection.inputStream.use { it.readText(MAX_BYTES) })
            return (0 until releases.length()).map { releases.getJSONObject(it) }
                .filterNot { it.optBoolean("draft") }
                .map { it.getString("tag_name") }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val REPO = "tessellators/tessellators-reader"
        /** The same repository. Unlike the name it never changes, so a rename needs no redirect, which is refused. */
        private const val REPO_ID = 1511346946
        /** Twenty releases are about 50 KB. */
        private const val MAX_BYTES = 1024 * 1024
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Built from a parsed version, never from a URL in the response. */
        fun releasePage(version: String) = "https://github.com/$REPO/releases/tag/v$version"
    }
}

/** Everything as text, or an error as soon as there is more than [limit] bytes. */
internal fun InputStream.readText(limit: Int): String {
    val all = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return all.toString("UTF-8")
        if (all.size() + n > limit) throw IOException("Answer too large")
        all.write(buffer, 0, n)
    }
}
