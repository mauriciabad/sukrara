// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.secure

/** The secrets the app keeps, one Keystore key (alias `sukrara.<name>`) and one file each. */
object SecretName {
    const val IDENTITY_OWNER = "identity.owner"
    const val IDENTITY_FOLLOWER = "identity.follower"
    const val NIGHTSCOUT = "nightscout"
    const val NIGHTSCOUT_API = "nightscout-api"

    /** The Nightscout API's home-network listener's own secret (it travels over Wi-Fi in cleartext). */
    const val NIGHTSCOUT_API_LAN = "nightscout-api-lan"
    const val TIDEPOOL = "tidepool"

    /** The Tidepool account's email (the page shows it; kept out of the plain state file). */
    const val TIDEPOOL_EMAIL = "tidepool-email"

    /** The LibreView upload's session token (from its own login with [LIBREVIEW_ACCOUNT]). */
    const val LIBREVIEW = "libreview"

    /** The LibreView upload's LibreLink-identity token (treatments beside the official Libre 3 app, docs/45). */
    const val LIBREVIEW_LIBRELINK = "libreview-librelink"

    /** THE LibreView account: email and password, signed in once and used by the sensor, the upload and the import. */
    const val LIBREVIEW_ACCOUNT = "libreview-account"
    const val SENSOR = "sensor"

    /** Juggluco's web-server API secret (schema `source.jugglucoSecret`, store `secure`). */
    const val JUGGLUCO = "juggluco"

    /** The Nightscout source's access token or API secret (schema `source.nightscoutSecret`), apart from the upload's. */
    const val NIGHTSCOUT_SOURCE = "nightscoutSource"

    /** The LibreLinkUp source's email, password and token (schema `source.libreLinkUpSecret`), apart from LibreView's. */
    const val LIBRE_LINK_UP_SOURCE = "libreLinkUpSource"

    /**
     * The Dexcom Share source's sign-in (schema `source.dexcomShareSecret`): one JSON of the region, name and password, the
     * account's id and the session. Never backed up or copied.
     */
    const val DEXCOM_SHARE_SOURCE = "dexcomShareSource"

    /**
     * The MiniMed source's CareLink sign-in (schema `source.careLinkSecret`): one JSON of the tokens, the region's config,
     * the username, role and patient (docs/51 "Tokens"). Never backed up or copied: a copy reuses a refresh token.
     */
    const val CARELINK_SOURCE = "careLinkSource"

    /** The Medtrum pump source's EasyView follower account (schema `pump.easyViewSecret`): email, password, cookie. */
    const val EASY_VIEW_PUMP = "easyViewPump"

    /** What Sukrara on a Garmin watch signs its entries and mutes with (`:integrations` WatchKey). */
    const val WATCH_KEY = "garmin-watch-key"

    /** The same on a Pebble: a key of its own, so that neither kind of watch gets one by the other's. */
    const val PEBBLE_WATCH = "pebble-watch-key"

    /** The key that the plugin in the Pebble app reads the glucose with, once the person allowed it (docs/68). */
    const val PEBBLE_PLUGIN = "pebble.plugin"

    val ALL =
        setOf(
            IDENTITY_OWNER,
            IDENTITY_FOLLOWER,
            NIGHTSCOUT,
            NIGHTSCOUT_API,
            NIGHTSCOUT_API_LAN,
            NIGHTSCOUT_SOURCE,
            LIBRE_LINK_UP_SOURCE,
            CARELINK_SOURCE,
            DEXCOM_SHARE_SOURCE,
            EASY_VIEW_PUMP,
            TIDEPOOL,
            TIDEPOOL_EMAIL,
            LIBREVIEW,
            LIBREVIEW_LIBRELINK,
            LIBREVIEW_ACCOUNT,
            SENSOR,
            JUGGLUCO,
            WATCH_KEY,
            PEBBLE_WATCH,
            PEBBLE_PLUGIN,
        )

    fun alias(name: String) = "sukrara.$name"
}
