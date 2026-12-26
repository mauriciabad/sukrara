// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.icons

import android.content.Context
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.os.Process
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.mauri.sukrara.core.designsystem.R
import com.android.settingslib.spa.framework.compose.rememberDrawablePainter
import com.android.settingslib.spa.framework.theme.SettingsDimension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Another app or service that a row or a banner stands for, drawn as an app icon. [packages]: the installed app whose
 * real icon is used when present (the first one found; each is in this module's `<queries>`); [bundled]: Sukrara's copy
 * of the service's own icon, used when the app isn't installed (or the service has no app); null for [Sukrara] itself,
 * which is this app's own launcher icon (never a copy, so it can't drift from the brand). Every bundled icon is an
 * `<adaptive-icon>` (or, for an app whose launcher icon is legacy, that legacy bitmap), so it goes through the same
 * loader as an installed app. Sources and licences: docs/10-showcase.md "Service and app icons".
 */
enum class Service(
    val packages: List<String>,
    @param:DrawableRes val bundled: Int?,
) {
    Juggluco(listOf("tk.glucodata"), R.drawable.ds_ic_app_juggluco),
    Xdrip(listOf("com.eveningoutpost.dexdrip"), R.drawable.ds_ic_app_xdrip),

    // a system module since Android 14: Google's builds ship the first package, AOSP the second
    HealthConnect(
        listOf("com.google.android.healthconnect.controller", "com.android.healthconnect.controller"),
        R.drawable.ds_ic_app_health_connect,
    ),
    Nightscout(emptyList(), R.drawable.ds_ic_app_nightscout),
    LibreView(emptyList(), R.drawable.ds_ic_app_libreview),

    // the follower app whose account the LibreLinkUp source signs in with (not LibreView, the clinic's site)
    LibreLinkUp(listOf("org.nativescript.LibreLinkUp"), R.drawable.ds_ic_app_librelinkup),
    Tidepool(emptyList(), R.drawable.ds_ic_app_tidepool),

    // MiniMed Mobile (*MiniMed Mobile + CareLink*: the MiniMed source reads its notification) and CareLink (*MiniMed
    // CareLink*: CareLink alone; the CareLink rows): each its own app's icon (CareLink's: the CareLink Connect app), the
    // installed app's or Sukrara's copy. Medtronic's terms allow its marks only with its written permission; the owner
    // chose to show them anyway (docs/10-showcase.md "Service and app icons").
    MiniMed(listOf("com.medtronic.diabetes.minimedmobile.eu", "com.medtronic.diabetes.minimedmobile.us"), R.drawable.ds_ic_app_minimed),
    CareLink(listOf("com.medtronic.diabetes.carepartner", "com.medtronic.diabetes.carepartner.us"), R.drawable.ds_ic_app_carelink),

    // an Omnipod 5 pod's phone app, whose notifications Sukrara reads
    Omnipod5(listOf("com.insulet.myblue.pdm"), R.drawable.ds_ic_app_omnipod5),

    // a Medtrum Nano: EasyPatch, the app that runs it, and EasyView, the account Sukrara signs in to (EasyFollow's icon)
    EasyPatch(emptyList(), R.drawable.ds_ic_app_medtrum),
    EasyView(emptyList(), R.drawable.ds_ic_app_easyfollow),

    // AAPS's own legacy launcher icon (AGPL-3.0), unchanged
    Aaps(listOf("info.nightscout.androidaps", "info.nightscout.aapspumpcontrol"), R.drawable.ds_ic_app_aaps),

    // the app that has to stay beside a Dexcom G7 Sukrara reads, and the one that shares with Dexcom Share: the G7's, the
    // ONE+'s, the G6's. Dexcom Share has no app of its own, and Dexcom Follow's icon would name the wrong account
    Dexcom(listOf("com.dexcom.g7", "com.dexcom.d1plus", "com.dexcom.g6"), R.drawable.ds_ic_app_dexcom_g7),

    // the Libre app that sends to LibreLinkUp: many packages, so the caller names the installed one ([PackageIcon])
    LibreApp(emptyList(), R.drawable.ds_ic_app_libre3),

    // Garmin Connect, for the watches' row
    Garmin(listOf("com.garmin.android.apps.connectmobile"), R.drawable.ds_ic_app_garmin),

    // the two phone apps a Pebble is paired to: Pebble's own (the watches' row too) and its build without Google's services
    Pebble(listOf("coredevices.coreapp"), R.drawable.ds_ic_app_pebble),
    Gravel(listOf("com.anopticlabs.gravel"), R.drawable.ds_ic_app_gravel),

    // Tandem's site a t:slim's or a Mobi's history is downloaded from
    TandemSource(emptyList(), R.drawable.ds_ic_app_tandem_source),

    // Sukrara's pages on GitHub (the code, the releases)
    GitHub(emptyList(), R.drawable.ds_ic_app_github),

    // another Sukrara (the wearer's phone a follower reads): this app's own launcher icon
    Sukrara(emptyList(), null),
}

/** The test tag of a [ServiceIcon] (tests check which row carries which icon). */
fun serviceIconTag(service: Service) = "app-icon:${service.name}"

/** The test tag of a [PackageIcon]. */
fun packageIconTag(pkg: String) = "app-icon:$pkg"

/**
 * App icons exactly as AOSP Settings draws them in its app lists: SettingsLib's AppRepository loads
 * `IconDrawableFactory.newInstance(context).getBadgedIcon(app)` off the main thread and SPA's AppIcon draws it at
 * [SettingsDimension.appIconItemSize] (32 dp), unclipped. The factory takes the unbadged icon, puts the launcher
 * shadow under an adaptive icon (the device's mask shape comes from the AdaptiveIconDrawable itself) and adds the
 * work-profile badge. Every app or service icon in Sukrara goes through here, so they can't drift apart in size.
 */
object AppIcons {
    // LauncherIcons' constants (fractions of the icon size)
    private const val BLUR_FACTOR = 0.5f / 48
    private const val KEY_SHADOW_DELTA_FACTOR = 1f / 48
    private const val KEY_SHADOW_ALPHA = 61
    private const val AMBIENT_SHADOW_ALPHA = 30

    /** The installed app's icon, or null when it isn't installed (or not visible: see `<queries>`). */
    fun forPackage(
        ctx: Context,
        pkg: String,
    ): Drawable? {
        val app =
            runCatching { ctx.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)) }.getOrNull()
                ?: return null
        return badged(ctx, app)
    }

    /** One of Sukrara's own icon resources, loaded as if it were an app's icon (as Settings loads activity icons). */
    fun forResource(
        ctx: Context,
        @DrawableRes res: Int,
    ): Drawable {
        val item =
            PackageItemInfo().apply {
                packageName = ctx.packageName
                icon = res
            }
        return badged(ctx, item)
    }

    /** The service's installed app if there is one, else its bundled icon; Sukrara: this app's own launcher icon. */
    fun forService(
        ctx: Context,
        s: Service,
    ): Drawable =
        s.packages.firstNotNullOfOrNull { forPackage(ctx, it) }
            ?: s.bundled?.let { forResource(ctx, it) }
            ?: badged(ctx, ctx.applicationInfo)

    /** An installed app's icon; the system's default app icon when it isn't installed (any more). */
    fun forPackageOrDefault(
        ctx: Context,
        pkg: String,
    ): Drawable = forPackage(ctx, pkg) ?: shadowed(ctx, ctx.packageManager.defaultActivityIcon)

    /** IconDrawableFactory.getBadgedIcon with embedShadow = true (what newInstance(context) does). */
    private fun badged(
        ctx: Context,
        item: PackageItemInfo,
    ): Drawable {
        val pm = ctx.packageManager
        val icon = shadowed(ctx, item.loadUnbadgedIcon(pm))
        // the user's badge (work profile, clone…); the icon itself when this user has none
        return pm.getUserBadgedIcon(icon, Process.myUserHandle())
    }

    /** LauncherIcons.wrapIconDrawableWithShadow: legacy icons are drawn as they are, adaptive ones get the shadow. */
    fun shadowed(
        ctx: Context,
        d: Drawable,
    ): Drawable {
        if (d !is AdaptiveIconDrawable) return d
        val size = maxOf(ctx.resources.getDimensionPixelSize(android.R.dimen.app_icon_size), d.intrinsicHeight)
        return ShadowDrawable(shadowBitmap(d, size), d)
    }

    private fun shadowBitmap(
        d: AdaptiveIconDrawable,
        size: Int,
    ): Bitmap {
        d.setBounds(0, 0, size, size)
        val blur = BLUR_FACTOR * size
        val keyShadowDistance = KEY_SHADOW_DELTA_FACTOR * size
        val bitmapSize = (size + 2 * blur + keyShadowDistance).toInt()
        val shadow = Bitmap.createBitmap(bitmapSize, bitmapSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(shadow)
        canvas.translate(blur + keyShadowDistance / 2, blur)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.TRANSPARENT }
        // ambient shadow
        paint.setShadowLayer(blur, 0f, 0f, AMBIENT_SHADOW_ALPHA shl 24)
        canvas.drawPath(d.iconMask, paint)
        canvas.translate(0f, keyShadowDistance)
        // key shadow
        paint.setShadowLayer(blur, 0f, 0f, KEY_SHADOW_ALPHA shl 24)
        canvas.drawPath(d.iconMask, paint)
        canvas.setBitmap(null)
        return shadow
    }

    /** LauncherIcons.ShadowDrawable: the shadow bitmap over the bounds, the icon scaled into it. */
    private class ShadowDrawable(
        private val shadow: Bitmap,
        icon: Drawable,
    ) : DrawableWrapper(icon) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            canvas.drawBitmap(shadow, null, b, paint)
            canvas.save()
            val factor = 1 / (1 + 2 * BLUR_FACTOR + KEY_SHADOW_DELTA_FACTOR)
            canvas.translate(b.width() * factor * (BLUR_FACTOR + KEY_SHADOW_DELTA_FACTOR / 2), b.height() * factor * BLUR_FACTOR)
            canvas.scale(factor, factor)
            super.draw(canvas)
            canvas.restore()
        }
    }
}

/**
 * SPA's AppIcon: the drawable loaded off the main thread, at the app-list size (32 dp, in a row's 40 dp icon slot).
 * Decorative: the row's title names the app. A load that fails leaves the slot empty (never a crash in Settings).
 */
@Composable
private fun AppIconImage(
    key: Any,
    tag: String,
    modifier: Modifier = Modifier,
    load: (Context) -> Drawable?,
) {
    val ctx = LocalContext.current
    val inPreview = LocalInspectionMode.current
    val safeLoad = { c: Context -> runCatching { load(c) }.getOrNull() }
    val d by produceState(if (inPreview) safeLoad(ctx) else null, key, ctx) {
        value = withContext(Dispatchers.IO) { safeLoad(ctx) }
    }
    Image(rememberDrawablePainter(d), contentDescription = null, modifier = modifier.size(SettingsDimension.appIconItemSize).testTag(tag))
}

/** The icon of a service or app Sukrara works with (its installed app's icon when there is one). */
@Composable
fun ServiceIcon(
    service: Service,
    modifier: Modifier = Modifier,
) = AppIconImage(service, serviceIconTag(service), modifier) { AppIcons.forService(it, service) }

/** An installed app's icon; the system's default app icon if it isn't installed (any more). */
@Composable
fun PackageIcon(
    pkg: String,
    modifier: Modifier = Modifier,
) = AppIconImage(pkg, packageIconTag(pkg), modifier) { AppIcons.forPackageOrDefault(it, pkg) }

/**
 * Sukrara's own launcher icon as Android puts it on a notification, round and 40 dp: only for a drawing of one
 * (Settings › Status bar), drawn at once as the rest of it is.
 */
@Composable
fun NotificationAppIcon(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val icon =
        remember(context) {
            context.applicationInfo
                .loadIcon(context.packageManager)
                .toBitmap(NOTIFICATION_ICON_PX, NOTIFICATION_ICON_PX)
                .asImageBitmap()
        }
    Image(icon, null, modifier.size(40.dp).clip(CircleShape))
}

private const val NOTIFICATION_ICON_PX = 160
