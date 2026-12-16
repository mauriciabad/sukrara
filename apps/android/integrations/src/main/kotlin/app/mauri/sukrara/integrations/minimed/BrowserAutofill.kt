// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.autofill.AutofillManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.integrations.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Whether the browser a sign-in page opens in asks the person's password manager (#315). Chrome (and browsers built on
 * it) fills in only passwords saved with Google until *Autofill using another service* is chosen in its own settings,
 * whatever Android's password manager is; it says which through a content provider and opens that page for an intent
 * (https://android-developers.googleblog.com/2024/10/chrome-3p-autofill-services.html). Only those two answers are read:
 * never a password, a site or an account.
 */
object BrowserAutofill {
    /** A browser that won't ask the password manager this phone uses: its package and its name. */
    data class Unasked(
        val browser: String,
        val name: String,
    )

    /** The browser of CareLink's sign-in when it won't ask this phone's password manager; null = nothing to say. */
    fun unasked(context: Context): Unasked? {
        val browser = CareLinkSignInActivity.authTabBrowser(context) ?: return null
        if (!unasked(service(context), state(context, browser))) return null
        val pm = context.packageManager
        val name = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(browser, 0)).toString() }.getOrNull() ?: return null
        return Unasked(browser, name).takeIf { settings(browser).resolveActivity(pm) != null }
    }

    /** [service] = Android's autofill service (null = none on), [state] = the browser's answer (null = it didn't say). */
    internal fun unasked(
        service: ComponentName?,
        state: Int?,
    ): Boolean = service != null && service.packageName != GOOGLE && state == BUILT_IN

    /** The browser's *Autofill services* page. */
    fun settings(browser: String): Intent =
        Intent(Intent.ACTION_APPLICATION_PREFERENCES)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addCategory(Intent.CATEGORY_APP_BROWSER)
            .addCategory(Intent.CATEGORY_PREFERENCE)
            .setPackage(browser)

    private fun service(context: Context): ComponentName? =
        runCatching { context.getSystemService(AutofillManager::class.java)?.autofillServiceComponentName }.getOrNull()

    private fun state(
        context: Context,
        browser: String,
    ): Int? =
        runCatching {
            val uri = Uri.parse("content://$browser.AutofillThirdPartyModeContentProvider/autofill_third_party_mode")
            context.contentResolver.query(uri, arrayOf(STATE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getInt(c.getColumnIndexOrThrow(STATE)) else null
            }
        }.getOrNull()

    private const val STATE = "autofill_third_party_state"

    /** The browser's own autofill (passwords saved with Google); 1 = Android's. */
    private const val BUILT_IN = 0

    /** Google's autofill service: what the browser fills in by itself is the same account's. */
    private const val GOOGLE = "com.google.android.gms"
}

/**
 * Said beside a sign-in that opens in the browser: it won't offer this phone's password manager, with the browser's page
 * that turns it on. Gone by itself once it is (looked at again each time the page comes back).
 */
@Composable
internal fun BrowserAutofillNotice() {
    val context = LocalContext.current
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    val unasked by produceState<BrowserAutofill.Unasked?>(null, looks) {
        value = withContext(Dispatchers.IO) { BrowserAutofill.unasked(context) }
    }
    Reveal(unasked != null) { unasked?.let { BrowserAutofillCard(it.name) { openSettings(context, it.browser) } } }
}

@Composable
internal fun BrowserAutofillCard(
    browser: String,
    onOpen: () -> Unit,
) {
    NoticeCard(
        stringResource(R.string.in_browser_autofill, browser),
        Modifier.fillMaxWidth().testTag("browser-autofill"),
        icon = DsR.drawable.ds_ic_key,
        action = NoticeAction(stringResource(R.string.in_browser_autofill_open, browser), onOpen),
    )
}

private fun openSettings(
    context: Context,
    browser: String,
) {
    context.openPage(BrowserAutofill.settings(browser))
}
