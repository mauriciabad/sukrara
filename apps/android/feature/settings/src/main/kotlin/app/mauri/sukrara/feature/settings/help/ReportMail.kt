// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.designsystem.version.AppBuildInfo
import app.mauri.sukrara.feature.settings.R
import java.io.File

/** The provider that hands a report's files to the app that sends it. It lives in the help process (see [authority]). */
class ReportFilesProvider : FileProvider()

/**
 * A finished report and the two intents that hand it over: to an email app, with the address filled in, or to any app.
 * Nothing is sent by Sukrara, and Android never says whether it was.
 */
class ReportMail(
    private val context: Context,
    private val kind: ReportKind,
    private val body: String,
    /** What is attached: the report's text, then the pictures. */
    private val files: List<File>,
) {
    private val subject =
        context.getString(
            if (kind == ReportKind.Idea) R.string.st_rep_subject_idea else R.string.st_rep_subject_problem,
            AppBuildInfo.version(context),
        )

    /**
     * The email apps only: the mailto selector keeps every other app that takes files out. No type: Android looks for an
     * app that takes `mailto:` with that type, and none says so (the email app asks the provider what each file is).
     */
    fun email(): Intent =
        base()
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(SupportContact.EMAIL))
            .apply {
                type = null
                selector = MAILTO
            }

    /** Android's share sheet; the address goes in too, for the apps that read it. */
    fun other(): Intent =
        Intent
            .createChooser(
                base().putExtra(Intent.EXTRA_EMAIL, arrayOf(SupportContact.EMAIL)),
                context.getString(R.string.st_rep_share_title),
            )

    private fun base(): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, authority(context), it) }
        val send =
            when (uris.size) {
                0 -> {
                    Intent(Intent.ACTION_SEND).setType("text/plain")
                }

                1 -> {
                    Intent(Intent.ACTION_SEND).setType(typeOf(files[0])).putExtra(Intent.EXTRA_STREAM, uris[0])
                }

                else -> {
                    Intent(Intent.ACTION_SEND_MULTIPLE)
                        .setType("*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
            }
        return send
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                // the permission to read goes with the clip data, whatever the app does with the extras
                if (uris.isNotEmpty()) {
                    clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                }
            }
    }

    private fun typeOf(file: File): String =
        when (file.extension) {
            "png" -> "image/png"
            "jpg" -> "image/jpeg"
            else -> "text/plain"
        }

    companion object {
        private val MAILTO = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))

        fun authority(context: Context) = context.packageName + ".report"

        /** Whether an app on this phone writes emails (the manifest's `mailto` query lets Sukrara see them). */
        fun emailApp(context: Context): Boolean = context.packageManager.queryIntentActivities(MAILTO, 0).isNotEmpty()
    }
}
