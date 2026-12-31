package io.github.abdullahamr871.neuropad.haptics

import android.content.Context
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Remembers the last crash for the diagnostics report. The activity log lives in memory and is gone
 * when the app dies, so its last lines are kept as well. The file stays on the device; it only
 * leaves it inside a report that the user sends.
 */
object CrashLog {
    private const val MAX_TRACE_CHARS = 12_000
    private const val LOG_LINES = 40

    fun install(context: Context) {
        val file = file(context)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(describe(thread.name, error))
            } catch (_: Throwable) {
            }
            before?.uncaughtException(thread, error) // Android's own: shows the message and ends the app
        }
    }

    /** What is known about the last crash, or null when there was none. */
    fun last(context: Context): String? = try {
        file(context).takeIf { it.exists() }?.readText()
    } catch (_: Exception) {
        null
    }

    internal fun describe(threadName: String, error: Throwable): String = buildString {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        appendLine("$time, NeuroPad ${BuildConfig.VERSION_NAME}, thread $threadName")
        appendLine(error.stackTraceToString().take(MAX_TRACE_CHARS).trimEnd())
        appendLine("Log before it:")
        BridgeState.log.value.takeLast(LOG_LINES).forEach(::appendLine)
    }

    private fun file(context: Context) = File(context.filesDir, "last_crash.txt")
}
