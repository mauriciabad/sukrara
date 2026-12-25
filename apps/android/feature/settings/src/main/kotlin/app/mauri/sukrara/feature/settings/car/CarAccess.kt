// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.RestrictedPhase
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.feature.settings.R
import kotlinx.coroutines.delay

/** What the page's *Notification access* row says, and so what a tap on it opens. */
enum class CarAccess {
    Allowed,

    /** Android's access page gives it. */
    Off,

    /** Sukrara came from a file: the access page refuses it once, and only then App info offers the way past it (docs/51). */
    RefusedOnce,

    /**
     * Back from Android's page without it. Android tells no app whether it refused (docs/51), so the row's words are true either way: App
     * info › ⋮ has *Allow restricted settings* only after a refusal, and Android's page opens again after it.
     */
    MaybeRefused,
    ;

    companion object {
        /**
         * [phase]: how far the person got (Android hides its own state from apps). [had]: the access was there before on this page, so
         * whoever is without it now turned it off, and Android refuses it no more.
         */
        fun of(
            car: CarState,
            phase: RestrictedPhase,
            had: Boolean = false,
        ): CarAccess =
            when {
                car.access -> Allowed
                had || car.restriction == AccessRestriction.None -> Off
                phase == RestrictedPhase.Refused -> MaybeRefused
                phase == RestrictedPhase.Start && car.restriction == AccessRestriction.Restricted -> RefusedOnce
                else -> Off
            }
    }
}

/**
 * Android's refusal of an app from a file, by the button of this phone's dialog: *Close* from Android 15 on, *OK* before (docs/51). The
 * version is 0 in a test without Android.
 */
internal object RefusalTexts {
    private val ok: Boolean
        get() = Build.VERSION.SDK_INT in 1 until Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** The access row's. */
    @get:StringRes
    val row: Int
        get() = if (ok) R.string.st_car_access_refused_13 else R.string.st_car_access_refused

    /** The question's before Android's page. */
    @get:StringRes
    val question: Int
        get() = if (ok) R.string.st_car_ask_refused_13 else R.string.st_car_ask_refused
}

/** [step] now, and [go]: what brings the access closer. */
class AccessWalk(
    val step: CarAccess,
    val go: () -> Unit,
)

/**
 * The way to the access and, where Android blocks it for an app installed from a file, past that: the access page, App info,
 * the access page again, which opens by itself on the way back (as in the MiniMed step of setup). The phase moves on when
 * the person comes back, by where from.
 */
@Composable
internal fun rememberAccessWalk(
    car: CarState,
    openAccess: () -> Unit,
    openAppInfo: () -> Unit,
): AccessWalk {
    var phase by rememberSaveable { mutableStateOf(RestrictedPhase.Start) }
    var had by rememberSaveable { mutableStateOf(car.access) }
    LaunchedEffect(car.access) { if (car.access) had = true }
    // where the person went, true = App info; null = nowhere
    var away by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var back by remember { mutableStateOf<Boolean?>(null) }
    val access by rememberUpdatedState(car.access)

    fun go(appInfo: Boolean) {
        away = appInfo
        if (appInfo) openAppInfo() else openAccess()
    }
    LifecycleResumeEffect(Unit) {
        back = away
        away = null
        onPauseOrDispose { }
    }
    LaunchedEffect(back) {
        val from = back ?: return@LaunchedEffect
        // the access re-read on resume lands first
        delay(SETTLE_MS)
        phase = phase.back(fromAppInfo = from, access = access)
        back = null
        if (from && !access) go(appInfo = false)
    }
    val step = CarAccess.of(car, phase, had)
    return AccessWalk(step) { go(appInfo = step == CarAccess.MaybeRefused) }
}

private const val SETTLE_MS = 400L

/**
 * What Android calls Sukrara's notification access, where the person looks for it: the listener's own label (the manifest's), so
 * the two can't differ. Null where there is none (a test).
 */
internal fun Context.accessName(): String? =
    packageManager
        .queryIntentServices(Intent(NotificationListenerService.SERVICE_INTERFACE).setPackage(packageName), 0)
        .firstOrNull()
        ?.loadLabel(packageManager)
        ?.toString()

/** Android Auto's page on Google Play, which installs it or turns it on again where the phone has it off. */
internal fun Context.getAndroidAuto() {
    openPage(
        Intent(Intent.ACTION_VIEW, "market://details?id=$ANDROID_AUTO".toUri()),
        Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$ANDROID_AUTO".toUri()),
    )
}

private const val ANDROID_AUTO = "com.google.android.projection.gearhead"
