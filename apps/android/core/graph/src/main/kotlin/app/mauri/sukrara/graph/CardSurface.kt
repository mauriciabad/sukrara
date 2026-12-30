// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

/**
 * Every place that shows the glucose card or its value: the Android side of contracts/graph/surfaces/surfaces.json
 * ("One graph everywhere", CLAUDE.md). A [Kind.CARD] surface draws card pixels only through the renderer (it chooses
 * its size, its place's settings and the part); a [Kind.GLYPH] surface (text and icons the system lays out) takes
 * the value, trend mark and freshness from `GlucoseCard.face`. tools/check `card-surface` and SurfacesRegistryTest
 * hold this list equal to the registry.
 */
enum class CardSurface(
    val id: String,
    val kind: Kind,
) {
    WIDGET_VALUE("widget-value", Kind.CARD),
    WIDGET_GRAPH("widget-graph", Kind.CARD),
    WIDGET_COMBINED("widget-combined", Kind.CARD),
    APP_PANEL("app-panel", Kind.CARD),
    NOTIFICATION("notification", Kind.CARD),

    /** The new-sensor flow's *Sensor ready* page: the first reading, value and arrow only. */
    SENSOR_READY("sensor-ready", Kind.CARD),

    /** The lock-screen widget around the fingerprint icon (#66): value, slots and chart in three boxes. */
    LOCK_WIDGET("lock-widget", Kind.CARD),

    /** An alarm's page over the lock screen (#368): the value, what to do and the chart, without metrics. */
    ALARM("alarm", Kind.CARD),

    /** The song's cover in the car (#366): the value, the mini graph or the graph and the metrics over it ([GlucoseCover]). */
    MUSIC_COVER("music-cover", Kind.CARD),
    ANDROID_AUTO("android-auto", Kind.CARD),

    /** The card guide (#303): each mark's example as the card draws it, one part per picture ([Guide]). */
    GUIDE("guide", Kind.CARD),

    /** The settings pages' example (#315): the whole card, its header, or one metric as a row's picture ([ExampleCard]). */
    SETTINGS_EXAMPLE("settings-example", Kind.CARD),
    NOTIFICATION_TEXT("notification-text", Kind.GLYPH),
    WIDGET_DESCRIPTION("widget-description", Kind.GLYPH),

    /** What the lock-screen widget says to TalkBack. */
    LOCK_DESCRIPTION("lock-description", Kind.GLYPH),
    STATUS_ICONS("status-icons", Kind.GLYPH),
    STATUS_HOOK("status-hook", Kind.GLYPH),
    QUICK_TILE("quick-tile", Kind.GLYPH),
    READ_ALOUD("read-aloud", Kind.GLYPH),

    /** An alert notification's body (#195): the newest reading's value and trend, its time once late, struck when stale. */
    ALERT_NOTIFICATION("alert-notification", Kind.GLYPH),

    /** Settings › Ranges › Trend arrow's live preview (#204): the newest value and its arrow under each choice. */
    TREND_PREVIEW("trend-preview", Kind.GLYPH),

    /**
     * Settings › Status bar › *What the icon shows* (docs/36 §14): the newest value drawn as each
     * notification icon, as the glucose notification draws it.
     */
    NOTIFICATION_ICON_PREVIEW("notification-icon-preview", Kind.GLYPH),

    /** The pen read's full-screen moment: the newest value and its arrow in a chip at the top. */
    PEN_GLUCOSE("pen-glucose", Kind.GLYPH),

    /** Picture sheets and fixtures (tests only; tools/check keeps it out of the app). */
    TEST("test", Kind.CARD),
    ;

    enum class Kind { CARD, GLYPH }
}
