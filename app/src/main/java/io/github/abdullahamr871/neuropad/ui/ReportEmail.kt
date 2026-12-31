package io.github.abdullahamr871.neuropad.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/**
 * The message behind "Report an issue". It is only opened in the user's own email app: they see it,
 * add what happened, and send it or not. NeuroPad itself sends nothing.
 */
object ReportEmail {
    const val ADDRESS = "abdullah.amr.makky+neuropad@gmail.com"

    /** Questions first, then the facts in short, in case the attachment gets lost on the way. */
    fun body(summary: String): String = buildString {
        for (question in listOf("What goes wrong?", "In which game or app?", "What did you do just before?")) {
            append(question).append("\n\n\n")
        }
        append("---\n").append(summary.trimEnd()).append("\n\nThe rest is in the attached report.\n")
    }

    /** @param emailAppsOnly false offers every app that can send a file, for devices without an email app. */
    fun intent(subject: String, body: String, report: Uri, emailAppsOnly: Boolean = true): Intent =
        Intent(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
            .putExtra(Intent.EXTRA_STREAM, report)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = ClipData.newRawUri(null, report) // what the read permission above is for
                // Attachments need ACTION_SEND, which every sharing app takes; only email apps take mailto.
                // Not with a type: Android compares it with their mailto filter, which has none, and finds nobody.
                if (emailAppsOnly) selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) else type = "text/plain"
            }
}
