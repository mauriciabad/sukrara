// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import app.mauri.sukrara.core.designsystem.R

/**
 * Opens the first of [pages] the phone lets Sukrara open: THE way to a page of Android or of another app (a settings page,
 * a web page, an app). A phone may not have the page, or may refuse it (Android 17 refuses Health Connect's permissions
 * page with a `SecurityException`, which ended the app: #315), so give the next best ones after it. When none opens a
 * short message says so: a tap never does nothing, and never ends Sukrara. True = one opened.
 */
fun Context.openPage(vararg pages: Intent): Boolean = opensOneOf(*pages).also { if (!it) sayNoPage() }

/** [openPage] for a caller that says it in its own words, or has another way: no message. */
@Suppress("TooGenericExceptionCaught") // missing, refused, or whatever else the other side of it throws: it didn't open
fun Context.opensOneOf(vararg pages: Intent): Boolean =
    pages.any { page ->
        try {
            // not from a screen (a service, the application): a task of its own, as Android asks
            if (findActivity() == null) page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(page)
            true
        } catch (e: RuntimeException) {
            Log.w("Sukrara.open", "${page.action ?: page.component?.shortClassName}: ${e.javaClass.simpleName}")
            false
        }
    }

/** [openPage] for a page that answers (a file picker, a permission, a sign-in): false when the phone has none. */
@Suppress("TooGenericExceptionCaught") // as [opensOneOf]
fun <I> ActivityResultLauncher<I>.open(
    context: Context,
    input: I,
): Boolean =
    try {
        launch(input)
        true
    } catch (e: RuntimeException) {
        Log.w("Sukrara.open", "${contract.javaClass.simpleName}: ${e.javaClass.simpleName}")
        context.sayNoPage()
        false
    }

/** [url] in the browser (or the app that takes it). */
fun Context.openWeb(url: String): Boolean = openPage(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** Android's App info of [pkg] (permissions, battery, storage): the page every phone has, the last resort of the others. */
fun Context.appInfo(pkg: String = packageName): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Also from a background thread, where Android shows none. */
private fun Context.sayNoPage() {
    fun show() = Toast.makeText(this, R.string.ds_no_page, Toast.LENGTH_LONG).show()
    if (mainLooper.isCurrentThread) show() else mainExecutor.execute(::show)
}
