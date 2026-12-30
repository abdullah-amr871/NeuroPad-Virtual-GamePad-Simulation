package io.github.abdullahamr871.neuropad.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks GitHub which release of NeuroPad is the newest. GitHub already has that list, so there is
 * no server or database behind it, and the request says nothing about the user or the device.
 */
object Updates {
    const val REPOSITORY = "abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation"
    private const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    private const val TIMEOUT_MS = 8000
    private const val MAX_CHARS = 512 * 1024
    private val VERSION = Regex("v?(\\d{1,4}(?:\\.\\d{1,4}){1,3})")

    /** Replaced by the tests. */
    internal var fetch: () -> String = ::download

    /**
     * Blocking. The version of the newest finished release, for example "3.1.0", or null when it has
     * no app attached yet: the files are built after a release is published.
     */
    @Throws(IOException::class)
    fun latest(): String? = parse(fetch())

    internal fun parse(json: String): String? {
        val release = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw IOException("GitHub sent something else than a release", e)
        }
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val assets = release.optJSONArray("assets") ?: return null
        val hasApp = (0 until assets.length()).any { assets.optJSONObject(it)?.optString("name").orEmpty().endsWith(".apk") }
        return if (hasApp) VERSION.matchEntire(release.optString("tag_name"))?.groupValues?.get(1) else null
    }

    /** Compares number by number: 3.10.0 is newer than 3.9.0. Test builds ("3.0.0-debug") count as their version. */
    fun isNewer(version: String, installed: String): Boolean {
        val a = numbers(version)
        val b = numbers(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    /** Made here from the version, so that nothing the network sends is ever opened. */
    fun page(version: String) = "https://github.com/$REPOSITORY/releases/tag/v$version"

    private fun download(): String {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            // Without this Android would send the model of the phone.
            connection.setRequestProperty("User-Agent", "NeuroPad")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("GitHub answered ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { reader ->
                val text = StringBuilder()
                val part = CharArray(8192)
                while (true) {
                    val n = reader.read(part)
                    if (n < 0) break
                    text.append(part, 0, n)
                    if (text.length > MAX_CHARS) throw IOException("The answer is too long")
                }
                text.toString()
            }
        } finally {
            connection.disconnect()
        }
    }
}
