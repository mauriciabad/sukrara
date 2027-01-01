// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.search

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.designsystem.rows.Category
import app.mauri.sukrara.designsystem.rows.CategoryIcon
import app.mauri.sukrara.designsystem.rows.nameRes
import app.mauri.sukrara.designsystem.rows.onThisAndroid
import app.mauri.sukrara.designsystem.rows.whyRes
import app.mauri.sukrara.feature.settings.OTHER_DEVICES
import app.mauri.sukrara.feature.settings.QuietKind
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.SwipeTexts
import app.mauri.sukrara.feature.settings.graph.MetricSlot
import app.mauri.sukrara.feature.settings.graph.PartWords
import app.mauri.sukrara.feature.settings.graph.formatName
import app.mauri.sukrara.feature.settings.quietFooter
import app.mauri.sukrara.feature.settings.quietLengthTitle
import app.mauri.sukrara.feature.settings.quietName
import app.mauri.sukrara.feature.settings.thresholdTitle
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings pages that belong to other features: the start page opens them ([SettingsSearchBar]'s `onOpenOther`). */
enum class OtherPage { Source, SourceService, Sensor, Sharing, Apps, Profile, Backup, Export, Import }

/** Where a search result leads: a settings page, or another feature's page. */
sealed interface SearchTarget {
    data class Page(val route: SettingsRoute) : SearchTarget

    data class Other(val page: OtherPage) : SearchTarget
}

/**
 * Whose phone shows a row: every phone, only the wearer's (your glucose read here), every other ([Follower]), only one
 * that follows a Sukrara ([Linked]: *Settings from*), or only one that follows with *Their settings* ([TheirSettings]:
 * the escalations it takes). A search never opens a page without its row (Appendix G §1, *Settings from*).
 */
enum class Seen { Everyone, Wearer, Follower, Linked, TheirSettings }

/**
 * One row the search finds: its [title] and [summary] as the page shows them (string resources, no format arguments),
 * the page it is [on] and the [trail] of page titles down to it with its [group]'s title (the result's breadcrumb:
 * "Alerts › Quiet times"), and what tapping the result opens: [target], at the row [highlight] (flashed, as
 * stock Settings' search does; the row itself, the group title it names, or null when the row opens a page of its own:
 * then the result opens that page, at its top). [keywords]: other words that find it, never shown (AOSP
 * `settings:keywords`). [pensOnly] rows exist only on a phone that reads insulin pens, [seen] says on whose phone the
 * row shows, [updaterOnly] rows only in the build with the updater (the GitHub version; docs/20-publishing.md ›
 * Flavors).
 */
data class SearchEntry(
    @StringRes val title: Int,
    val on: SearchTarget,
    val trail: List<Int>,
    val target: SearchTarget = on,
    @StringRes val summary: Int? = null,
    @StringRes val group: Int? = null,
    @StringRes val highlight: Int? = title,
    @StringRes val keywords: Int? = null,
    val pensOnly: Boolean = false,
    val seen: Seen = Seen.Everyone,
    val updaterOnly: Boolean = false,
    /** Only in a build that has Settings › Insulin pump (debug builds until a pump source ships). */
    val pumpOnly: Boolean = false,
) {
    /** The page the row is on (the trail's last page). */
    @get:StringRes
    val page: Int get() = trail.last()

    /** How deep the row is: the start page's rows 0, a page's rows 1, a page under a page 2 … (shallower ranks first). */
    val depth: Int get() = if (on == SearchTarget.Page(SettingsRoute.Overview)) 0 else trail.size

    /**
     * Whether this phone shows the row: [pens] = it reads insulin pens, [wearer] = the wearer's phone (else a
     * follower's), [updater] = this build has the updater, [linked] = it follows a Sukrara, [theirSettings] = with
     * *Their settings*.
     */
    fun shownOn(
        pens: Boolean,
        wearer: Boolean,
        updater: Boolean = true,
        linked: Boolean = !wearer,
        theirSettings: Boolean = linked,
    ): Boolean =
        (pens || !pensOnly) &&
            (updater || !updaterOnly) &&
            when (seen) {
                Seen.Everyone -> true
                Seen.Wearer -> wearer
                Seen.Follower -> !wearer
                Seen.Linked -> linked
                Seen.TheirSettings -> linked && theirSettings
            }
}

/**
 * A section of the start page (its row's icon): every result shows the icon of the section it is in, as stock
 * Settings' search does. The start page draws its rows with the same table, so the two can't differ.
 */
enum class Section(
    @param:DrawableRes val icon: Int,
    val color: Category,
) {
    Alerts(DsR.drawable.ds_ic_notifications, Category.Red),
    Reliability(DsR.drawable.ds_ic_fact_check, Category.Red),
    Source(DsR.drawable.ds_ic_input, Category.Green),
    SettingsFrom(DsR.drawable.ds_ic_manage_accounts, Category.Blue),
    Readings(DsR.drawable.ds_ic_water_drop, Category.Purple),
    Graph(DsR.drawable.ds_ic_monitoring, Category.Purple),
    Metrics(DsR.drawable.ds_ic_speed, Category.Purple),
    StatusBar(DsR.drawable.ds_ic_status_bar_notification, Category.Indigo),
    LockScreen(DsR.drawable.ds_ic_screen_lock_portrait, Category.Teal),
    AndroidAuto(DsR.drawable.ds_ic_directions_car, Category.Orange),
    Sensor(DsR.drawable.ds_ic_dia_sensor, Category.Green),
    SensorEnd(DsR.drawable.ds_ic_sports_score, Category.Orange),
    Sharing(DsR.drawable.ds_ic_group, Category.Blue),
    Apps(DsR.drawable.ds_ic_apps, Category.Orange),
    Pens(DsR.drawable.ds_ic_dia_pen, Category.Blue),
    Pump(DsR.drawable.ds_ic_dia_pump, Category.Blue),
    InfusionSet(DsR.drawable.ds_ic_dia_set, Category.Orange),
    Profile(DsR.drawable.ds_ic_account_circle, Category.Blue),
    Backup(DsR.drawable.ds_ic_backup, Category.Green),
    ImportExport(DsR.drawable.ds_ic_file_export, Category.Yellow),

    /** Not a row of the overview: the links to Import history, with the icon its own row has. */
    ImportHistory(DsR.drawable.ds_ic_download, Category.Yellow),
    Advanced(DsR.drawable.ds_ic_code, Category.Grey),

    /** Not a row of the overview: Advanced's way to Root. */
    Root(DsR.drawable.ds_ic_lock_open, Category.Grey),
    Guides(DsR.drawable.ds_ic_menu_book, Category.Teal),
    Help(DsR.drawable.ds_ic_help, Category.Purple),
    About(DsR.drawable.ds_ic_info, Category.Grey),
    ;

    companion object {
        /** The section a page is in (an alert's page is in Alerts, the log in Advanced…). */
        fun of(target: SearchTarget): Section =
            when (target) {
                is SearchTarget.Other -> {
                    when (target.page) {
                        OtherPage.Source, OtherPage.SourceService -> Source
                        OtherPage.Sensor -> Sensor
                        OtherPage.Sharing -> Sharing
                        OtherPage.Apps -> Apps
                        OtherPage.Profile -> Profile
                        OtherPage.Backup -> Backup
                        OtherPage.Export, OtherPage.Import -> ImportExport
                    }
                }

                is SearchTarget.Page -> {
                    when (SettingsIndex.path(target.route).first()) {
                        SettingsRoute.Reliability -> Reliability

                        SettingsRoute.SettingsFrom -> SettingsFrom

                        SettingsRoute.Readings -> Readings

                        SettingsRoute.Graph -> Graph

                        SettingsRoute.Metrics -> Metrics

                        SettingsRoute.StatusBar -> StatusBar

                        SettingsRoute.LockScreen -> LockScreen

                        SettingsRoute.AndroidAuto -> AndroidAuto

                        // inside Sensor
                        SettingsRoute.SensorEnd -> Sensor

                        SettingsRoute.Pens -> Pens

                        SettingsRoute.Pump -> Pump

                        SettingsRoute.InfusionSet -> InfusionSet

                        SettingsRoute.ImportExport -> ImportExport

                        SettingsRoute.Advanced -> Advanced

                        SettingsRoute.Root -> Root

                        SettingsRoute.About -> About

                        SettingsRoute.Guides -> Guides

                        SettingsRoute.Help -> Help

                        else -> Alerts
                    }
                }
            }
    }
}

/**
 * THE search index: one entry per row of every settings page, in page order, with the group it is in. A row added to a
 * page is added here (the same string resources), so search and pages can't drift apart; [pageTitle] is exhaustive, so
 * a new page doesn't compile until it has a title here, and `SettingsIndexTest` renders every page and checks each row
 * on it is here with its group (and each entry is on its page, and its result flashes its row there).
 */
object SettingsIndex {
    /** The title of each page; null for the start page (its rows are the pages) and per-pen pages (no fixed rows). */
    @StringRes
    fun pageTitle(route: SettingsRoute): Int? =
        when (route) {
            SettingsRoute.Overview, is SettingsRoute.Pen, is SettingsRoute.PenDoses, is SettingsRoute.OneSet -> null
            is SettingsRoute.PenModel -> null
            SettingsRoute.Alerts -> R.string.st_alerts_title
            is SettingsRoute.AlertKindPage -> kindNames.getValue(route.kind)
            is SettingsRoute.NightKindPage -> kindNames.getValue(route.kind)
            SettingsRoute.NightAlerts -> R.string.st_night_title
            SettingsRoute.AlertSources -> DsR.string.ds_rings_title
            SettingsRoute.AlertsFineTuning -> R.string.st_finetune_title
            is SettingsRoute.QuietRulePage -> quietName(route.which)
            SettingsRoute.Readings -> R.string.st_readings_title
            SettingsRoute.TrendArrow -> R.string.st_trend_title
            SettingsRoute.Graph -> R.string.st_graph_title
            SettingsRoute.Metrics -> R.string.st_metrics_title
            is SettingsRoute.MetricPage -> route.slot.title
            SettingsRoute.LastTreatment -> R.string.st_last
            SettingsRoute.TirRings -> R.string.st_tir_title
            SettingsRoute.MetricsShown -> R.string.st_shown
            SettingsRoute.MetricsOrder -> R.string.st_order
            SettingsRoute.PumpStatus -> R.string.st_pstatus
            SettingsRoute.ImportExport -> R.string.st_files_title
            SettingsRoute.GraphMarks -> R.string.st_marks_title
            SettingsRoute.TimeShown -> R.string.st_graph_hours
            is SettingsRoute.PartPage -> PartWords.of(route.part).title
            SettingsRoute.InsulinShape -> R.string.st_iob_shape
            SettingsRoute.ShapeScale -> R.string.st_scale
            SettingsRoute.LockScreen -> R.string.st_lock_title
            SettingsRoute.AndroidAuto -> R.string.st_car_title
            SettingsRoute.Pens -> R.string.st_pens_title
            SettingsRoute.PenDetection -> R.string.st_pens_detection
            SettingsRoute.Pump -> R.string.st_pump_title
            SettingsRoute.ModeNames -> R.string.st_modes_title
            SettingsRoute.InfusionSet -> R.string.st_set_title
            SettingsRoute.MySets -> R.string.st_set_mine
            SettingsRoute.AddSet -> R.string.st_set_add
            is SettingsRoute.SetBrand -> R.string.st_set_brands
            SettingsRoute.CustomSet -> R.string.st_set_custom
            SettingsRoute.Reliability -> R.string.st_reliability_title
            SettingsRoute.StatusBar -> R.string.st_statusbar_title
            SettingsRoute.Placement -> R.string.st_root_placement
            SettingsRoute.SensorEnd -> R.string.st_sensorend_title
            SettingsRoute.About -> R.string.st_about_title
            SettingsRoute.Guides -> R.string.st_guides_title
            SettingsRoute.Guide -> DsR.string.ds_guide_title
            SettingsRoute.Help -> R.string.st_help_title
            SettingsRoute.ThresholdReview -> R.string.st_review_title
            SettingsRoute.Advanced -> R.string.st_adv_title
            SettingsRoute.Root -> R.string.st_root
            SettingsRoute.Log -> R.string.st_rep_activity
            SettingsRoute.SettingsFrom -> R.string.st_from_title
        }

    /**
     * The page whose row opens [route] (null: the start page's): an alert's page is under Alerts. Back walks up these when
     * the page was opened from outside (a notification, a link) or from a search result. No `else`: a new page says its
     * parent to compile.
     */
    fun parent(route: SettingsRoute): SettingsRoute? =
        when (route) {
            is SettingsRoute.AlertKindPage,
            SettingsRoute.NightAlerts,
            SettingsRoute.AlertSources,
            SettingsRoute.ThresholdReview,
            SettingsRoute.AlertsFineTuning,
            is SettingsRoute.QuietRulePage,
            -> {
                SettingsRoute.Alerts
            }

            is SettingsRoute.NightKindPage -> {
                SettingsRoute.NightAlerts
            }

            SettingsRoute.GraphMarks, SettingsRoute.TimeShown, is SettingsRoute.PartPage -> {
                SettingsRoute.Graph
            }

            // the shape is how active insulin looks: from the metric that shows it
            SettingsRoute.InsulinShape -> {
                SettingsRoute.MetricPage(MetricSlot.Main)
            }

            SettingsRoute.ShapeScale -> {
                SettingsRoute.InsulinShape
            }

            is SettingsRoute.MetricPage,
            SettingsRoute.LastTreatment,
            SettingsRoute.MetricsShown,
            SettingsRoute.MetricsOrder,
            SettingsRoute.PumpStatus,
            -> {
                SettingsRoute.Metrics
            }

            // the ring is how a metric looks: from the second, which shows one with a pump and without
            SettingsRoute.TirRings -> {
                SettingsRoute.MetricPage(MetricSlot.Second)
            }

            SettingsRoute.TrendArrow -> {
                SettingsRoute.Readings
            }

            SettingsRoute.Log, SettingsRoute.Root -> {
                SettingsRoute.Advanced
            }

            SettingsRoute.Guide -> {
                SettingsRoute.Guides
            }

            SettingsRoute.PenDetection, is SettingsRoute.Pen -> {
                SettingsRoute.Pens
            }

            SettingsRoute.ModeNames -> {
                SettingsRoute.Pump
            }

            SettingsRoute.Placement -> {
                SettingsRoute.StatusBar
            }

            SettingsRoute.MySets -> {
                SettingsRoute.InfusionSet
            }

            SettingsRoute.AddSet, is SettingsRoute.OneSet -> {
                SettingsRoute.MySets
            }

            is SettingsRoute.SetBrand, SettingsRoute.CustomSet -> {
                SettingsRoute.AddSet
            }

            is SettingsRoute.PenDoses -> {
                SettingsRoute.Pen(route.serial)
            }

            is SettingsRoute.PenModel -> {
                SettingsRoute.Pen(route.serial)
            }

            // the start page's own rows, and the start page
            SettingsRoute.Overview,
            SettingsRoute.Alerts,
            SettingsRoute.Readings,
            SettingsRoute.Graph,
            SettingsRoute.Metrics,
            SettingsRoute.ImportExport,
            SettingsRoute.LockScreen,
            SettingsRoute.AndroidAuto,
            SettingsRoute.Pens,
            SettingsRoute.Pump,
            SettingsRoute.InfusionSet,
            SettingsRoute.Reliability,
            SettingsRoute.StatusBar,
            SettingsRoute.SensorEnd,
            SettingsRoute.About,
            SettingsRoute.Help,
            SettingsRoute.Guides,
            SettingsRoute.Advanced,
            SettingsRoute.SettingsFrom,
            -> {
                null
            }
        }

    /** The pages the menus pass through to [route], the start page's row first: a result opens them all (Back walks up). */
    fun path(route: SettingsRoute): List<SettingsRoute> = generateSequence(route, ::parent).toList().reversed()

    /** Another feature's page that has [route]'s row: *Sensor end* is inside Sensor. Null: the start page, or a page of [path], has it. */
    fun inside(route: SettingsRoute): OtherPage? = OtherPage.Sensor.takeIf { route == SettingsRoute.SensorEnd }

    /** The titles along [path]: the breadcrumb down to [route] ("Alerts", "Night alerts"; "Sensor", "Sensor end"). */
    private fun trail(route: SettingsRoute): List<Int> {
        val pages = path(route)
        val outer = if (inside(pages.first()) == OtherPage.Sensor) listOf(R.string.st_sensor) else emptyList()
        return outer + pages.map { checkNotNull(pageTitle(it)) { "$it has no page title" } }
    }

    /** [rows] of [route] in [group] (title to summary). */
    private fun MutableList<SearchEntry>.rows(
        route: SettingsRoute,
        @StringRes group: Int?,
        vararg rows: Pair<Int, Int?>,
        pensOnly: Boolean = false,
        seen: Seen = Seen.Everyone,
        updaterOnly: Boolean = false,
        pumpOnly: Boolean = false,
        @StringRes keywords: Int? = null,
    ) {
        val on = SearchTarget.Page(route)
        val trail = trail(route)
        for ((t, s) in rows) {
            add(
                SearchEntry(
                    t,
                    on,
                    trail,
                    summary = s,
                    group = group,
                    keywords = keywords,
                    pensOnly = pensOnly,
                    seen = seen,
                    updaterOnly = updaterOnly,
                    pumpOnly = pumpOnly,
                ),
            )
        }
    }

    /**
     * A *See also* row of [route] that opens another page ([target], titled [title]): found as that page (the result is
     * the page, at its top). AOSP Settings links pages the same way (a Preference whose fragment or intent opens the
     * other screen; SettingsLib SPA's `SettingsEntryBuilder.createLinkFrom`): one page reachable from several.
     */
    private fun MutableList<SearchEntry>.link(
        route: SettingsRoute,
        @StringRes title: Int,
        target: SearchTarget,
        @StringRes summary: Int? = null,
        seen: Seen = Seen.Everyone,
        @StringRes group: Int? = R.string.st_see_also,
    ) {
        val on = SearchTarget.Page(route)
        add(SearchEntry(title, on, trail(route), target, summary, group, highlight = null, seen = seen))
    }

    /** The row of [route]'s parent page that opens [route] (titled with [route]'s title, or the [row]'s own): the result opens [route]. */
    private fun MutableList<SearchEntry>.pageRow(
        route: SettingsRoute,
        @StringRes group: Int?,
        @StringRes summary: Int? = null,
        @StringRes keywords: Int? = null,
        pensOnly: Boolean = false,
        pumpOnly: Boolean = false,
        seen: Seen = Seen.Everyone,
        @StringRes row: Int? = null,
    ) {
        val parent = checkNotNull(parent(route))
        val title = row ?: checkNotNull(pageTitle(route))
        add(
            SearchEntry(
                title,
                SearchTarget.Page(parent),
                trail(parent),
                SearchTarget.Page(route),
                summary,
                group,
                highlight = null,
                keywords = keywords,
                pensOnly = pensOnly,
                pumpOnly = pumpOnly,
                seen = seen,
            ),
        )
    }

    /** The place rows of a setting's page (docs/38), in its *Notification and widgets* group. */
    private fun MutableList<SearchEntry>.places(route: SettingsRoute) =
        rows(
            route,
            R.string.st_places_group,
            R.string.st_place_notification to null,
            R.string.st_place_widgets to null,
        )

    private val overviewTrail = listOf(R.string.st_settings_title)

    /** A row of the start page: a page; the result opens it at its top. */
    private fun overview(
        title: Int,
        summary: Int?,
        target: SearchTarget,
        pensOnly: Boolean = false,
        seen: Seen = Seen.Everyone,
        keywords: Int? = null,
        pumpOnly: Boolean = false,
    ) = SearchEntry(
        title,
        SearchTarget.Page(SettingsRoute.Overview),
        overviewTrail,
        target,
        summary,
        highlight = null,
        keywords = keywords,
        pensOnly = pensOnly,
        seen = seen,
        pumpOnly = pumpOnly,
    )

    /** Rows of Settings › Sensor (another feature's page) in [group]. */
    private fun MutableList<SearchEntry>.sensor(
        @StringRes group: Int?,
        vararg rows: Pair<Int, Int?>,
    ) {
        val on = SearchTarget.Other(OtherPage.Sensor)
        for ((t, s) in rows) add(SearchEntry(t, on, listOf(R.string.st_sensor), summary = s, group = group))
    }

    private val kindNames =
        mapOf(
            AlertKind.VERY_LOW to R.string.st_kind_very_low,
            AlertKind.LOW to R.string.st_kind_low,
            AlertKind.HIGH to R.string.st_kind_high,
            AlertKind.VERY_HIGH to R.string.st_kind_very_high,
            AlertKind.EXTREMELY_HIGH to R.string.st_kind_extremely_high,
            AlertKind.FALLING_FAST to R.string.st_kind_falling_fast,
            AlertKind.RISING_FAST to R.string.st_kind_rising_fast,
            AlertKind.NO_DATA to R.string.st_kind_no_data,
        )

    /** The group each alert is listed in (Alerts and Night alerts). */
    private val kindGroups =
        mapOf(
            AlertKind.VERY_LOW to R.string.st_group_lows,
            AlertKind.LOW to R.string.st_group_lows,
            AlertKind.HIGH to R.string.st_group_highs,
            AlertKind.VERY_HIGH to R.string.st_group_highs,
            AlertKind.EXTREMELY_HIGH to R.string.st_group_highs,
            AlertKind.FALLING_FAST to R.string.st_group_rates,
            AlertKind.RISING_FAST to R.string.st_group_rates,
            AlertKind.NO_DATA to R.string.st_group_signal,
        )

    /** What people also call an alert, its old name among them, so it is still found by it. */
    @StringRes
    private fun kindKeywords(kind: AlertKind): Int =
        when (kind) {
            AlertKind.VERY_LOW, AlertKind.LOW -> R.string.st_lows_keywords
            AlertKind.FALLING_FAST, AlertKind.RISING_FAST -> R.string.st_fast_keywords
            AlertKind.NO_DATA -> R.string.st_no_data_keywords
            else -> R.string.st_highs_keywords
        }

    val entries: List<SearchEntry> =
        buildList {
            // the start page's rows: the pages themselves, in the start page's order (docs/35); a moved page's old name is
            // among its keywords, so muscle memory still finds it ("Ranges" → Readings, "Rings" → Metrics)
            add(overview(R.string.st_alerts_title, R.string.st_overview_alerts_on, SearchTarget.Page(SettingsRoute.Alerts)))
            add(overview(R.string.st_reliability_title, R.string.st_reliability_ready, SearchTarget.Page(SettingsRoute.Reliability)))
            add(overview(R.string.st_from_title, null, SearchTarget.Page(SettingsRoute.SettingsFrom), seen = Seen.Linked))
            add(
                overview(
                    R.string.st_readings_title,
                    R.string.st_overview_readings,
                    SearchTarget.Page(SettingsRoute.Readings),
                    keywords = R.string.st_readings_keywords,
                ),
            )
            add(
                overview(
                    R.string.st_graph_title,
                    R.string.st_overview_graph,
                    SearchTarget.Page(SettingsRoute.Graph),
                    keywords = R.string.st_graph_keywords,
                ),
            )
            add(
                overview(
                    R.string.st_metrics_title,
                    R.string.st_overview_metrics,
                    SearchTarget.Page(SettingsRoute.Metrics),
                    keywords = R.string.st_metrics_keywords,
                ),
            )
            add(
                overview(
                    R.string.st_statusbar_title,
                    R.string.st_overview_statusbar,
                    SearchTarget.Page(SettingsRoute.StatusBar),
                    keywords = R.string.st_bar_keywords,
                ),
            )
            add(overview(R.string.st_lock_title, R.string.st_overview_lock, SearchTarget.Page(SettingsRoute.LockScreen)))
            add(
                overview(
                    R.string.st_car_title,
                    R.string.st_overview_car,
                    SearchTarget.Page(SettingsRoute.AndroidAuto),
                    keywords = R.string.st_car_keywords,
                ),
            )
            add(overview(R.string.st_source_title, R.string.st_source_summary, SearchTarget.Other(OtherPage.Source)))
            add(overview(R.string.st_sensor, R.string.st_sensor_summary, SearchTarget.Other(OtherPage.Sensor)))
            add(
                overview(
                    R.string.st_pens_title,
                    R.string.st_overview_pens,
                    SearchTarget.Page(SettingsRoute.Pens),
                    keywords = R.string.st_pens_keywords,
                ),
            )
            add(
                overview(
                    R.string.st_set_title,
                    R.string.st_set_overview,
                    SearchTarget.Page(SettingsRoute.InfusionSet),
                    keywords = R.string.st_set_keywords,
                    pumpOnly = true,
                ),
            )
            add(
                overview(
                    R.string.st_pump_title,
                    R.string.st_overview_pump,
                    SearchTarget.Page(SettingsRoute.Pump),
                    keywords = R.string.st_pump_keywords,
                    pumpOnly = true,
                ),
            )
            add(overview(R.string.st_sharing, R.string.st_sharing_summary, SearchTarget.Other(OtherPage.Sharing)))
            add(overview(R.string.st_apps, R.string.st_apps_summary, SearchTarget.Other(OtherPage.Apps)))
            add(overview(R.string.st_backup_title, null, SearchTarget.Other(OtherPage.Backup), seen = Seen.Wearer))
            add(
                overview(
                    R.string.st_files_title,
                    R.string.st_overview_files,
                    SearchTarget.Page(SettingsRoute.ImportExport),
                    keywords = R.string.st_files_keywords,
                ),
            )
            add(overview(R.string.st_adv_title, R.string.st_adv_overview_summary, SearchTarget.Page(SettingsRoute.Advanced)))
            add(
                overview(
                    R.string.st_guides_title,
                    R.string.st_guides_summary,
                    SearchTarget.Page(SettingsRoute.Guides),
                    keywords = R.string.st_guides_keywords,
                ),
            )
            add(
                overview(
                    R.string.st_help_title,
                    R.string.st_help_summary,
                    SearchTarget.Page(SettingsRoute.Help),
                    keywords = R.string.st_help_keywords,
                ),
            )
            add(overview(R.string.st_about_title, null, SearchTarget.Page(SettingsRoute.About)))
            add(overview(R.string.st_profile_title, R.string.st_profile_summary, SearchTarget.Other(OtherPage.Profile), seen = Seen.Wearer))
            // Settings › Sensor's own rows (another feature's page)
            sensor(
                null,
                R.string.st_sensor_reading_from to null,
                R.string.st_sensor_status to null,
                R.string.st_sensor_serial to null,
                R.string.st_sensor_started to null,
                R.string.st_sensor_lasts to R.string.st_sensor_lasts_title,
                R.string.st_sensor_pair_new to R.string.st_sensor_pair_new_summary,
                R.string.st_sensor_choose to R.string.st_sensor_choose_summary,
            )
            // Settings › Source's own rows (the app's page: it holds another Sukrara's follow too)
            val source = SearchTarget.Other(OtherPage.Source)
            add(SearchEntry(R.string.st_source_whose, source, listOf(R.string.st_source_title)))
            add(
                SearchEntry(
                    DsR.string.ds_choose_pump,
                    source,
                    listOf(R.string.st_source_title),
                    keywords = R.string.st_source_pump_keywords,
                ),
            )
            add(
                SearchEntry(
                    DsR.string.ds_choose_source,
                    source,
                    listOf(R.string.st_source_title),
                    keywords = R.string.st_source_source_keywords,
                ),
            )
            // on the pump's own page (an EasyView account's, this phone's Omnipod 5 or AAPS), which Source's row opens
            add(
                SearchEntry(
                    DsR.string.ds_whose_pump,
                    source,
                    listOf(R.string.st_source_title),
                    highlight = null,
                    keywords = R.string.st_source_whose_keywords,
                ),
            )
            // the service in use has a page of its own, which its row opens: these rows are there
            val service = SearchTarget.Other(OtherPage.SourceService)
            add(
                SearchEntry(
                    R.string.st_sensor_juggluco_secret,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_sensor_juggluco,
                ),
            )
            // a Nightscout site's rows (`:integrations`' NightscoutSourceRows): the site (its token with it), both ways
            add(SearchEntry(R.string.st_source_ns_site, service, listOf(R.string.st_source_title), group = R.string.st_source_ns))
            add(SearchEntry(R.string.st_source_ns_treatments, service, listOf(R.string.st_source_title), group = R.string.st_source_ns))
            // LibreLinkUp's rows (`:integrations`' LibreLinkUpSourceRows): the account (its password with it), whose glucose
            add(SearchEntry(R.string.st_source_llu_account, service, listOf(R.string.st_source_title), group = R.string.st_source_llu))
            add(SearchEntry(R.string.st_source_llu_whose, service, listOf(R.string.st_source_title), group = R.string.st_source_llu))
            // Dexcom Share's (`:integrations`' DexcomShareSourceRows): the account (its country, name and password)
            add(
                SearchEntry(
                    R.string.st_source_dexcom_account,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_dexcom,
                ),
            )
            // MiniMed's CareLink (`:integrations`' CareLinkPage): the account (its tokens with it), the region, whose glucose,
            // the pump's boluses and meals
            add(
                SearchEntry(
                    R.string.st_source_carelink_account,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_carelink,
                ),
            )
            add(
                SearchEntry(
                    R.string.st_source_carelink_region,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_carelink,
                ),
            )
            add(
                SearchEntry(
                    R.string.st_source_carelink_whose,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_carelink,
                ),
            )
            add(
                SearchEntry(
                    R.string.st_source_carelink_treatments,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_carelink,
                ),
            )
            // your MiniMed's notification read too, or CareLink alone (the picker's two MiniMed rows)
            add(
                SearchEntry(
                    R.string.st_source_minimed_read,
                    service,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_minimed,
                ),
            )
            // what this phone keeps for a source not in use (Appendix G finding 12)
            add(
                SearchEntry(
                    R.string.st_source_saved_carelink,
                    source,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_saved_title,
                ),
            )
            add(SearchEntry(R.string.st_source_saved_llu, source, listOf(R.string.st_source_title), group = R.string.st_source_saved_title))
            add(
                SearchEntry(
                    R.string.st_source_saved_dexcom,
                    source,
                    listOf(R.string.st_source_title),
                    group = R.string.st_source_saved_title,
                ),
            )
            add(SearchEntry(R.string.st_source_saved_ns, source, listOf(R.string.st_source_title), group = R.string.st_source_saved_title))
            // Sensor → Source: where the glucose comes from is chosen there
            add(
                SearchEntry(
                    R.string.st_source_title,
                    SearchTarget.Other(OtherPage.Sensor),
                    listOf(R.string.st_sensor),
                    SearchTarget.Other(OtherPage.Source),
                    R.string.st_sensor_see_source,
                    R.string.st_see_also,
                    highlight = null,
                ),
            )
            // Sensor › Sensor end (docs/35 §7): its row is on the Sensor page
            add(
                SearchEntry(
                    R.string.st_sensorend_title,
                    SearchTarget.Other(OtherPage.Sensor),
                    listOf(R.string.st_sensor),
                    SearchTarget.Page(SettingsRoute.SensorEnd),
                    R.string.st_overview_sensorend,
                    highlight = null,
                ),
            )
            sensor(
                R.string.st_sensor_this_phone,
                R.string.st_sensor_open_on_scan to null,
                R.string.st_sensor_forget to R.string.st_sensor_forget_summary,
            )
            sensor(
                R.string.st_sensor_libreview,
                R.string.st_sensor_libreview to null,
                R.string.st_sensor_signed_in_as to null,
                R.string.st_sensor_receiver_id to null,
            )

            // Settings › Alert reliability: the checklist's items (the setup's), then its test
            val reliability = SettingsRoute.Reliability
            for (r in AlertRequirement.entries.filter { it.inSetup && it.onThisAndroid }) {
                add(SearchEntry(r.nameRes(), SearchTarget.Page(reliability), trail(reliability), summary = r.whyRes()))
            }
            rows(reliability, R.string.st_reliability_test_title, R.string.st_send_test to null)
            link(reliability, R.string.st_alerts_title, SearchTarget.Page(SettingsRoute.Alerts), R.string.st_see_alerts)

            val alerts = SettingsRoute.Alerts
            rows(alerts, null, R.string.st_alerts_main to null, R.string.st_mute_all to null)
            // a pump user's Alert sources (SPEC §2): its row, then its check boxes on its page
            pageRow(SettingsRoute.AlertSources, null, R.string.st_rings_what, R.string.st_rings_keywords, pumpOnly = true)
            rows(
                SettingsRoute.AlertSources,
                null,
                DsR.string.ds_rings_pump to null,
                DsR.string.ds_rings_app to null,
                DsR.string.ds_rings_sukrara to null,
                pumpOnly = true,
            )
            // the unexplained-high checklist's switch (SPEC §9), beside Alert sources
            rows(alerts, null, R.string.st_high_check to R.string.st_high_check_summary, pumpOnly = true)
            // each alert's row opens its page
            for ((kind, group) in kindGroups) pageRow(SettingsRoute.AlertKindPage(kind), group, keywords = kindKeywords(kind))
            // *Sensor ended* where another device reads the sensor (SPEC §10)
            rows(
                alerts,
                R.string.st_group_signal,
                R.string.st_sensor_ended_title to R.string.st_sensor_ended_alert_summary,
                seen = Seen.Follower,
            )
            pageRow(SettingsRoute.NightAlerts, null, R.string.st_night_use_summary)
            rows(
                alerts,
                R.string.st_escalation_title,
                R.string.st_escalation_on to R.string.st_escalation_on_summary,
                R.string.st_escalation_min to SwipeTexts.escalation,
                seen = Seen.Wearer,
            )
            rows(
                alerts,
                R.string.st_escalation_title,
                R.string.st_escalation_follow to R.string.st_escalation_follow_summary,
                seen = Seen.TheirSettings,
            )
            // a follower's pump alarms (SPEC §8)
            rows(
                alerts,
                R.string.st_pump_alarms_title,
                R.string.st_pump_alarm_pump_stopped to R.string.st_pump_alarm_pump_stopped_summary,
                R.string.st_pump_alarm_pump_blocked to null,
                R.string.st_pump_alarm_pump_empty to null,
                R.string.st_pump_alarm_pump_insulin_low to null,
                R.string.st_pump_alarm_pump_battery_low to null,
                R.string.st_pump_alarm_pump_automation to null,
                R.string.st_pump_alarm_pump_bg to R.string.st_pump_alarms_footer,
                seen = Seen.Linked,
            )
            pageRow(SettingsRoute.ThresholdReview, null, keywords = R.string.st_review_keywords)
            // each quiet rule's row opens its page: its switch and its length are there
            for (which in QuietKind.entries) {
                pageRow(SettingsRoute.QuietRulePage(which), R.string.st_quiet_title, keywords = R.string.st_quiet_keywords)
            }
            rows(
                alerts,
                R.string.st_sounds_title,
                R.string.st_sound_pack to null,
                R.string.st_shuffle to null,
            )
            rows(
                alerts,
                R.string.st_sounds_title,
                R.string.st_alerts_separate to R.string.st_alerts_separate_on,
                keywords = R.string.st_alerts_separate_keywords,
            )
            rows(
                alerts,
                R.string.st_sounds_title,
                R.string.st_notification_settings to R.string.st_notification_settings_summary,
            )
            // the rarely touched rows: one named subpage at the end of Alerts (docs/35: no global advanced mode)
            add(
                SearchEntry(
                    R.string.st_finetune_title,
                    SearchTarget.Page(alerts),
                    trail(alerts),
                    SearchTarget.Page(SettingsRoute.AlertsFineTuning),
                    R.string.st_finetune_summary,
                    highlight = null,
                    keywords = R.string.st_finetune_keywords,
                ),
            )
            link(alerts, R.string.st_reliability_title, SearchTarget.Page(SettingsRoute.Reliability), R.string.st_help_reliability_summary)
            link(alerts, R.string.st_readings_title, SearchTarget.Page(SettingsRoute.Readings), R.string.st_overview_readings)
            for (which in QuietKind.entries) {
                rows(SettingsRoute.QuietRulePage(which), null, R.string.st_quiet_use to null, quietLengthTitle(which) to quietFooter(which))
            }
            val fine = SettingsRoute.AlertsFineTuning
            rows(
                fine,
                R.string.st_wait_title,
                R.string.st_wait_low to R.string.st_wait_footer,
                R.string.st_wait_high to R.string.st_wait_footer,
                R.string.st_wait_margin to R.string.st_wait_footer,
            )
            rows(
                fine,
                R.string.st_actions_title,
                R.string.st_action_mute to null,
                R.string.st_action_relax to null,
                R.string.st_action_back_mgdl to null,
                R.string.st_action_back_min to null,
            )
            rows(fine, null, R.string.st_finetune_reset to null)
            // each alert's own page, so a hit opens that alert ("Remind every · Alerts › Low › Alert when")
            for (kind in kindNames.keys) {
                val page = SettingsRoute.AlertKindPage(kind)
                rows(page, R.string.st_alert_when, thresholdTitle(kind) to null, keywords = R.string.st_level_keywords)
                rows(page, R.string.st_alert_when, R.string.st_repeat to null, keywords = R.string.st_repeat_keywords)
                rows(
                    page,
                    R.string.st_sound_title,
                    R.string.st_alarm to R.string.st_alarm_summary,
                    R.string.st_sound to null,
                    R.string.st_notification_settings to R.string.st_notification_settings_summary,
                )
                rows(
                    page,
                    R.string.st_try_title,
                    R.string.st_play_sound to null,
                    R.string.st_play_vibrate to null,
                    R.string.st_send_test to R.string.st_send_test_summary,
                    R.string.st_channel_settings to R.string.st_channel_settings_summary,
                )
            }
            // the fast alerts use the trend arrow: its choice is on their pages too (docs/35 §7: the same setting), as
            // *How the trend is calculated* in a *Trend arrow* group of its own (under *Alert when* it read as a condition)
            for (kind in listOf(AlertKind.FALLING_FAST, AlertKind.RISING_FAST)) {
                rows(SettingsRoute.AlertKindPage(kind), R.string.st_trend_title, R.string.st_trend_from to R.string.st_trend_shared_footer)
            }
            // Alerts › Night alerts, and each alert's night rule
            rows(
                SettingsRoute.NightAlerts,
                null,
                R.string.st_night_use to null,
                R.string.st_night_from to null,
                R.string.st_night_to to null,
            )
            for ((kind, group) in kindGroups) pageRow(SettingsRoute.NightKindPage(kind), group)
            // THE night also keeps the sensor reminders quiet: Night alerts links Sensor end (the wearer's phone)
            link(
                SettingsRoute.NightAlerts,
                R.string.st_sensorend_title,
                SearchTarget.Page(SettingsRoute.SensorEnd),
                R.string.st_overview_sensorend,
                seen = Seen.Wearer,
            )
            for (kind in kindNames.keys) {
                rows(
                    SettingsRoute.NightKindPage(kind),
                    R.string.st_alert_when,
                    thresholdTitle(kind) to null,
                    R.string.st_repeat to null,
                    R.string.st_alarm to R.string.st_alarm_summary,
                )
            }
            rows(SettingsRoute.ThresholdReview, null, R.string.st_review_confirm to null)

            val readings = SettingsRoute.Readings
            rows(readings, null, R.string.st_unit to R.string.st_unit_footer)
            // the Trend arrow row opens its page: found by its words (arrow, trend, delay …) too
            add(
                SearchEntry(
                    R.string.st_trend_title,
                    SearchTarget.Page(readings),
                    trail(readings),
                    SearchTarget.Page(SettingsRoute.TrendArrow),
                    R.string.st_trend_summary,
                    highlight = null,
                    keywords = R.string.st_trend_keywords,
                ),
            )
            // the parent, by what she has: one row, named after the pump or the sensor's app
            rows(SettingsRoute.TrendArrow, null, R.string.st_trend_same_pump to null, R.string.st_trend_same_sensor to null)
            rows(
                SettingsRoute.TrendArrow,
                R.string.st_trend_from,
                R.string.st_trend_quick to R.string.st_trend_quick_summary,
                R.string.st_trend_balanced to R.string.st_trend_balanced_summary,
                R.string.st_trend_smooth to R.string.st_trend_smooth_summary,
                R.string.st_trend_sensor to R.string.st_trend_sensor_summary,
                R.string.st_trend_pump to R.string.st_trend_pump_summary,
            )
            rows(
                SettingsRoute.TrendArrow,
                R.string.st_arrow_style,
                R.string.st_arrow_style_turning to R.string.st_arrow_style_turning_summary,
                R.string.st_arrow_style_stepped to R.string.st_arrow_style_stepped_summary,
                R.string.st_arrow_style_stacked to R.string.st_arrow_style_stacked_summary,
            )
            rows(
                readings,
                R.string.st_ranges_title,
                R.string.st_band_very_low to null,
                R.string.st_band_low to null,
                R.string.st_band_tight to null,
                R.string.st_band_high to null,
                R.string.st_band_very_high to null,
                R.string.st_band_extremely_high to null,
            )
            rows(readings, null, R.string.st_ranges_reset to R.string.st_ranges_reset_summary)
            // the ranges aren't the alert levels (LibreLink keeps them apart too): Readings links Alerts
            link(readings, R.string.st_alerts_title, SearchTarget.Page(SettingsRoute.Alerts), R.string.st_see_alerts)

            val graph = SettingsRoute.Graph
            // the ranges colour the graph: a Ranges row atop opens them in Readings (docs/35 §7)
            add(
                SearchEntry(
                    R.string.st_ranges_title,
                    SearchTarget.Page(graph),
                    trail(graph),
                    SearchTarget.Page(readings),
                    group = R.string.st_graph_main,
                    highlight = null,
                ),
            )
            // Time shown: the app's value and the places that differ; its page has them all (docs/38)
            pageRow(SettingsRoute.TimeShown, R.string.st_graph_main, keywords = R.string.st_places_keywords)
            places(SettingsRoute.TimeShown)
            // what shows under and beside it: each row is its switch and opens its page
            for (w in PartWords.entries) {
                val page = SettingsRoute.PartPage(w.part)
                val under = w == PartWords.Iob || w == PartWords.Line
                pageRow(
                    page,
                    if (under) R.string.st_graph_under else R.string.st_graph_left,
                    w.summary,
                    keywords = if (under) R.string.st_graph_keywords else R.string.st_places_keywords,
                    row = w.row,
                )
                rows(page, null, (if (under) R.string.st_part_under else R.string.st_part_beside) to w.note)
                places(page)
                // the treatments stand under the graph too, after the pump's two
                if (w == PartWords.Line) pageRow(SettingsRoute.GraphMarks, R.string.st_graph_under, R.string.st_marks_row)
            }
            val line = SettingsRoute.PartPage(GraphPart.LINE)
            rows(
                line,
                R.string.st_part_shows,
                R.string.st_pstatus_stopped to R.string.st_pstatus_stopped_sub,
                R.string.st_pstatus_paused to R.string.st_pstatus_paused_sub,
                R.string.st_line_zero to null,
                R.string.st_pstatus_limited to null,
                R.string.st_pstatus_manual to null,
                R.string.st_pstatus_less to R.string.st_pstatus_less_sub,
            )
            rows(
                line,
                R.string.st_pstatus_others,
                R.string.st_pstatus_more to R.string.st_pstatus_more_sub,
                R.string.st_pstatus_sleep to R.string.st_pstatus_sleep_sub,
            )
            for (part in listOf(GraphPart.RESERVOIR, GraphPart.BATTERY)) {
                val names = BadgeFormat.entries.map { formatName(it, part == GraphPart.RESERVOIR) to null }
                rows(SettingsRoute.PartPage(part), R.string.st_part_shows, *names.toTypedArray())
                link(
                    SettingsRoute.PartPage(part),
                    R.string.st_pump_title,
                    SearchTarget.Page(SettingsRoute.Pump),
                    R.string.st_left_pump_see_none,
                )
            }
            val metricsPage = SearchTarget.Page(SettingsRoute.Metrics)
            link(SettingsRoute.PartPage(GraphPart.IOB), R.string.st_metrics_title, metricsPage, R.string.st_iobgraph_see)
            link(line, R.string.st_metrics_title, metricsPage, R.string.st_line_see)
            link(
                SettingsRoute.PartPage(GraphPart.SENSOR),
                R.string.st_sensorend_title,
                SearchTarget.Page(SettingsRoute.SensorEnd),
                R.string.st_left_sensor_see,
            )
            link(
                SettingsRoute.PartPage(GraphPart.SET),
                R.string.st_set_title,
                SearchTarget.Page(SettingsRoute.InfusionSet),
                R.string.st_left_set_see,
            )
            rows(
                graph,
                R.string.st_graph_beside_graph,
                R.string.st_graph_side to R.string.st_graph_side_summary,
                R.string.st_graph_crown to R.string.st_graph_crown_summary,
            )
            rows(
                graph,
                R.string.st_graph_lines,
                R.string.st_graph_lines to null,
                R.string.st_graph_line_add to null,
                R.string.st_graph_grid to R.string.st_graph_grid_summary,
            )
            rows(graph, null, R.string.st_graph_reset_all to null)
            rows(
                SettingsRoute.GraphMarks,
                R.string.st_marks_rapid,
                R.string.st_marks_point to R.string.st_marks_point_summary,
                R.string.st_marks_line to R.string.st_marks_line_summary,
                R.string.st_marks_amount to null,
                R.string.st_marks_time to null,
            )
            rows(SettingsRoute.GraphMarks, null, R.string.st_marks_reset to null)

            // Metrics (docs/39, #315): the three metrics, the temporary ones, how many and in which order
            val metrics = SettingsRoute.Metrics
            for (slot in MetricSlot.entries) pageRow(SettingsRoute.MetricPage(slot), R.string.st_metrics_yours)
            pageRow(
                SettingsRoute.PumpStatus,
                R.string.st_metrics_temporary,
                R.string.st_pstatus_summary,
                keywords = R.string.st_pstatus_keywords,
            )
            pageRow(SettingsRoute.LastTreatment, R.string.st_metrics_temporary)
            pageRow(SettingsRoute.MetricsShown, R.string.st_metrics_all)
            pageRow(SettingsRoute.MetricsOrder, R.string.st_metrics_all)
            rows(metrics, null, R.string.st_metrics_reset_all to null)
            for (slot in MetricSlot.entries) {
                val page = SettingsRoute.MetricPage(slot)
                rows(
                    page,
                    R.string.st_metric_shows,
                    R.string.st_metric_kind_iob to R.string.st_metric_kind_iob_summary,
                    R.string.st_metric_kind_tir to R.string.st_metric_kind_tir_summary,
                    R.string.st_metric_kind_gmi to R.string.st_metric_kind_gmi_summary,
                    R.string.st_metric_kind_average to null,
                    R.string.st_metric_kind_cv to R.string.st_metric_kind_cv_summary,
                )
                rows(
                    page,
                    R.string.st_metric_only,
                    R.string.st_metric_period to R.string.st_metric_period_summary,
                    R.string.st_metric_dimmed to R.string.st_metric_dimmed_summary,
                )
                link(
                    page,
                    R.string.st_tir_title,
                    SearchTarget.Page(SettingsRoute.TirRings),
                    R.string.st_ring_row,
                    group = R.string.st_metric_looks,
                )
            }
            link(
                SettingsRoute.MetricPage(MetricSlot.Main),
                R.string.st_iob_shape,
                SearchTarget.Page(SettingsRoute.InsulinShape),
                group = R.string.st_metric_looks,
            )
            rows(SettingsRoute.LastTreatment, null, R.string.st_last_show to R.string.st_last_note)
            rows(
                SettingsRoute.LastTreatment,
                R.string.st_last_long,
                R.string.st_last_rapid to R.string.st_last_rapid_sub,
                R.string.st_last_carbs to R.string.st_last_carbs_sub,
            )
            link(SettingsRoute.LastTreatment, R.string.st_order, SearchTarget.Page(SettingsRoute.MetricsOrder))
            val shown = SettingsRoute.MetricsShown
            rows(
                shown,
                R.string.st_place_app,
                R.string.st_shown_0 to R.string.st_shown_0_sub,
                R.string.st_shown_1 to R.string.st_shown_1_sub,
                R.string.st_shown_2 to R.string.st_shown_2_sub,
                R.string.st_shown_3 to R.string.st_shown_3_sub,
            )
            rows(
                shown,
                R.string.st_shown_fit,
                R.string.st_shown_fewer to R.string.st_shown_fewer_sub,
                R.string.st_shown_smaller to R.string.st_shown_smaller_sub,
            )
            rows(shown, R.string.st_places_group, R.string.st_place_notification to null, R.string.st_place_widgets to null)
            link(shown, R.string.st_car_title, SearchTarget.Page(SettingsRoute.AndroidAuto), R.string.st_car_metrics_see)
            val order = SettingsRoute.MetricsOrder
            rows(
                order,
                R.string.st_metric_main,
                R.string.st_order_right to R.string.st_order_right_sub,
                R.string.st_order_left to R.string.st_order_left_sub,
            )
            rows(
                order,
                R.string.st_metrics_temporary,
                R.string.st_order_after to R.string.st_order_after_sub,
                R.string.st_order_before to R.string.st_order_before_sub,
            )
            val status = SettingsRoute.PumpStatus
            rows(
                status,
                null,
                R.string.st_pstatus_stopped to R.string.st_pstatus_stopped_sub,
                R.string.st_pstatus_paused to R.string.st_pstatus_paused_sub,
                R.string.st_pstatus_limited to null,
                R.string.st_pstatus_manual to null,
                R.string.st_pstatus_less to R.string.st_pstatus_less_sub,
                R.string.st_pstatus_bolus to R.string.st_pstatus_bolus_sub,
                R.string.st_pstatus_extended to R.string.st_pstatus_extended_sub,
                R.string.st_pstatus_more to R.string.st_pstatus_more_sub,
                R.string.st_pstatus_sleep to R.string.st_pstatus_sleep_sub,
            )
            link(status, R.string.st_order, SearchTarget.Page(order))
            link(status, R.string.st_graph_title, SearchTarget.Page(graph), R.string.st_pstatus_line)
            val rings = SettingsRoute.TirRings
            rows(rings, R.string.st_tir_number, R.string.st_tir_in_range to null, R.string.st_tir_tight to null)
            rows(rings, null, R.string.st_tir_rewards to R.string.st_tir_rewards_summary)
            rows(rings, R.string.st_tir_order, R.string.st_tir_order to R.string.st_tir_order_footer)
            link(rings, R.string.st_readings_title, SearchTarget.Page(readings), R.string.st_overview_readings)

            val lock = SettingsRoute.LockScreen
            add(
                SearchEntry(
                    R.string.st_lock_time,
                    SearchTarget.Page(lock),
                    trail(lock),
                    group = R.string.st_lock_treatment,
                    keywords = R.string.st_lock_time_keywords,
                ),
            )
            rows(lock, R.string.st_lock_treatment, R.string.st_lock_treatment to null)
            rows(
                lock,
                null,
                R.string.st_lock_widget to R.string.st_lock_widget_on,
                R.string.st_lock_hide to R.string.st_lock_hide_on,
                R.string.st_lock_background to null,
                R.string.st_lock_appearance to null,
            )

            val car = SettingsRoute.AndroidAuto
            rows(
                car,
                null,
                R.string.st_car_screen to R.string.st_car_screen_what,
                R.string.st_car_large to R.string.st_car_large_what,
                R.string.st_car_header_space to R.string.st_car_header_space_what,
                R.string.st_car_full_area to R.string.st_car_full_area_what,
                R.string.st_car_compact to R.string.st_car_compact_what,
                R.string.st_car_on to R.string.st_car_on_what,
                R.string.st_car_access to R.string.st_car_access_what,
                R.string.st_car_now to null,
                R.string.st_car_look to null,
                R.string.st_car_labels to R.string.st_car_labels_what,
                R.string.st_shown to R.string.st_car_metrics_what,
            )
            rows(
                car,
                R.string.st_car_size,
                R.string.st_car_size_any to R.string.st_car_size_any_what,
                R.string.st_car_size_whole to R.string.st_car_size_whole_what,
            )
            rows(car, R.string.st_car_no_music, R.string.st_car_own to R.string.st_car_own_what)
            link(car, R.string.st_metrics_title, SearchTarget.Page(SettingsRoute.Metrics), R.string.st_overview_metrics)
            link(car, R.string.st_graph_title, SearchTarget.Page(graph), R.string.st_overview_graph)

            val pens = SettingsRoute.Pens
            rows(pens, null, R.string.st_pens_reading to null, pensOnly = true)
            add(
                SearchEntry(
                    R.string.st_pens_notify,
                    SearchTarget.Page(pens),
                    trail(pens),
                    summary = R.string.st_pens_notify_summary,
                    keywords = R.string.st_pens_notify_keywords,
                    pensOnly = true,
                ),
            )
            pageRow(SettingsRoute.PenDetection, null, pensOnly = true)
            rows(pens, R.string.st_pens_yours, R.string.st_pens_yours to null, pensOnly = true)
            val detection = SettingsRoute.PenDetection
            rows(
                detection,
                R.string.st_pens_priming_group,
                R.string.st_pens_prime_below to null,
                R.string.st_pens_prime_before to null,
                pensOnly = true,
            )
            rows(
                detection,
                R.string.st_pens_injections_group,
                R.string.st_pens_cluster to null,
                R.string.st_pens_pending to null,
                R.string.st_pens_offer to null,
                pensOnly = true,
            )
            rows(
                detection,
                R.string.st_pens_typed_group,
                R.string.st_pens_match to null,
                R.string.st_pens_match_units to null,
                R.string.st_pens_match_share to null,
                pensOnly = true,
            )
            rows(detection, null, R.string.st_pens_reset to null, pensOnly = true)

            // Settings › Infusion set (#315) and the pages of her sets; a set's own page has only her set's words
            val set = SettingsRoute.InfusionSet
            rows(set, null, R.string.st_set_last_change to null, pumpOnly = true)
            // her list is on her phone: a follower's search doesn't offer one that changes nothing
            pageRow(SettingsRoute.MySets, null, R.string.st_set_mine_summary, pumpOnly = true, seen = Seen.Wearer)
            rows(
                set,
                null,
                R.string.st_set_auto to R.string.st_set_auto_summary,
                R.string.st_set_reminders_on to null,
                R.string.st_set_reminder_daily to null,
                DsR.string.ds_reminder_add to null,
                pumpOnly = true,
            )
            // its time left on the graph, the same row as Graph's
            link(
                set,
                R.string.st_left_set_title,
                SearchTarget.Page(SettingsRoute.PartPage(GraphPart.SET)),
                R.string.st_left_set_row,
                group = R.string.st_on_graph,
            )
            link(set, R.string.st_pump_title, SearchTarget.Page(SettingsRoute.Pump), R.string.st_set_see_pump)
            link(set, R.string.st_sensorend_title, SearchTarget.Page(SettingsRoute.SensorEnd), R.string.st_set_see_sensor_end)
            pageRow(SettingsRoute.AddSet, null, pumpOnly = true, seen = Seen.Wearer)
            pageRow(SettingsRoute.SetBrand(), null, pumpOnly = true, seen = Seen.Wearer)
            pageRow(SettingsRoute.CustomSet, null, R.string.st_set_custom_summary, pumpOnly = true, seen = Seen.Wearer)
            rows(SettingsRoute.CustomSet, null, R.string.st_set_lasts to null, pumpOnly = true, seen = Seen.Wearer)

            // Settings › Insulin pump (#315): only in a build that has it; found also without a pump. *Choose pump* is Source's
            val pump = SettingsRoute.Pump
            // what she looks after: each row opens the page that has it
            for ((title, route, what) in listOf(
                Triple(R.string.st_set_title, SettingsRoute.InfusionSet, R.string.st_ipump_set),
                Triple(R.string.st_left_reservoir, SettingsRoute.PartPage(GraphPart.RESERVOIR), R.string.st_ipump_reservoir),
                Triple(R.string.st_left_battery, SettingsRoute.PartPage(GraphPart.BATTERY), R.string.st_ipump_battery),
            )) {
                link(pump, title, SearchTarget.Page(route), what, group = null)
            }
            rows(
                pump,
                null,
                R.string.st_pump_clock to R.string.st_pump_clock_summary,
                R.string.st_pump_apart to R.string.st_pump_apart_summary,
                pumpOnly = true,
            )
            pageRow(SettingsRoute.ModeNames, null, R.string.st_modes_summary, pumpOnly = true)
            for ((title, route, what) in listOf(
                Triple(R.string.st_metrics_title, SettingsRoute.Metrics, R.string.st_ipump_metrics),
                Triple(R.string.st_graph_title, SettingsRoute.Graph, R.string.st_ipump_graph),
                Triple(R.string.st_statusbar_title, SettingsRoute.StatusBar, R.string.st_ipump_statusbar),
                Triple(R.string.st_alerts_title, SettingsRoute.Alerts, R.string.st_ipump_alerts),
            )) {
                link(pump, title, SearchTarget.Page(route), what, group = R.string.st_ipump_shown)
            }
            rows(
                SettingsRoute.ModeNames,
                null,
                R.string.st_mode_temp_target to R.string.st_modes_on_minimed,
                R.string.st_mode_activity to R.string.st_modes_on_omnipod_aaps,
                R.string.st_mode_exercise to R.string.st_modes_on_tandem,
                R.string.st_mode_hypo to R.string.st_modes_on_aaps,
                R.string.st_mode_eating_soon to R.string.st_modes_on_aaps,
                R.string.st_mode_sleep to R.string.st_modes_on_tandem,
                pumpOnly = true,
            )
            val shape = SettingsRoute.InsulinShape
            // the shape's tiles: found as their group (the tiles are one choice, no row of their own)
            add(
                SearchEntry(
                    R.string.st_shape,
                    SearchTarget.Page(shape),
                    trail(shape),
                    group = R.string.st_shape,
                    highlight = R.string.st_shape,
                    pumpOnly = true,
                ),
            )
            pageRow(SettingsRoute.ShapeScale, null, pumpOnly = true)
            rows(
                shape,
                R.string.st_shape_rate_group,
                R.string.st_pump_window to R.string.st_shape_window_sub,
                R.string.st_pump_corrections to R.string.st_shape_corrections_sub,
                pumpOnly = true,
            )
            val scale = SettingsRoute.ShapeScale
            rows(scale, null, R.string.st_scale_auto to R.string.st_scale_auto_note, pumpOnly = true)
            for ((top, times) in listOf(
                R.string.st_scale_colour to R.string.st_scale_colour_times_sub,
                R.string.st_scale_tip to R.string.st_scale_tip_times_sub,
            )) {
                rows(
                    scale,
                    top,
                    R.string.st_scale_times to times,
                    R.string.st_scale_days to R.string.st_scale_days_sub,
                    R.string.st_scale_extra to R.string.st_scale_extra_sub,
                    pumpOnly = true,
                )
            }

            val statusBar = SettingsRoute.StatusBar
            // THE choice (docs/36 §11, §14): each option by its name
            rows(
                statusBar,
                DsR.string.ds_notif_style_heading,
                DsR.string.ds_notif_style_chip to DsR.string.ds_notif_style_chip_summary,
                DsR.string.ds_notif_style_icon to DsR.string.ds_notif_style_icon_summary,
                DsR.string.ds_notif_style_off to DsR.string.ds_notif_style_off_summary,
                DsR.string.ds_notif_style_root to DsR.string.ds_notif_style_root_summary,
            )
            rows(
                statusBar,
                R.string.st_bar_text_group,
                R.string.st_bar_glucose to R.string.st_bar_glucose_summary,
                R.string.st_bar_with_insulin to R.string.st_bar_with_insulin_summary,
                R.string.st_bar_insulin_first to R.string.st_bar_insulin_first_summary,
            )
            rows(
                statusBar,
                R.string.st_statusbar_icon_group,
                R.string.st_statusbar_icon_value_trend to R.string.st_statusbar_icon_value_trend_summary,
                R.string.st_statusbar_icon_value to R.string.st_statusbar_icon_value_summary,
                R.string.st_statusbar_icon_trend to R.string.st_statusbar_icon_trend_summary,
                R.string.st_statusbar_icon_insulin to R.string.st_statusbar_icon_insulin_summary,
                R.string.st_statusbar_icon_app to R.string.st_statusbar_icon_app_summary,
                R.string.st_statusbar_icon_none to R.string.st_statusbar_icon_none_summary,
            )
            pageRow(SettingsRoute.Placement, DsR.string.ds_notif_style_root)
            rows(statusBar, DsR.string.ds_notif_style_root, R.string.st_root_colour to R.string.st_root_colour_summary)
            rows(
                statusBar,
                R.string.st_statusbar_notification,
                R.string.st_statusbar_glucose_notification to R.string.st_bar_in_android,
                R.string.st_statusbar_colorize to R.string.st_statusbar_colorize_on,
                R.string.st_statusbar_lock_screen to R.string.st_statusbar_lock_screen_on,
                R.string.st_statusbar_alerts to R.string.st_statusbar_alerts_on,
            )
            rows(
                SettingsRoute.Placement,
                null,
                R.string.st_root_pos_after_clock to null,
                R.string.st_root_pos_before_clock to null,
                R.string.st_root_pos_left_of_icons to R.string.st_root_pos_left_of_icons_summary,
                R.string.st_root_pos_with_icons to R.string.st_root_pos_with_icons_summary,
                R.string.st_root_pos_after_vpn to null,
                R.string.st_root_pos_after_bluetooth to null,
                R.string.st_root_pos_before_mobile to null,
                R.string.st_root_pos_after_mobile to null,
                R.string.st_root_pos_after_wifi to null,
            )

            val sensorEnd = SettingsRoute.SensorEnd
            rows(sensorEnd, null, R.string.st_sensorend_current to null)
            rows(sensorEnd, R.string.st_sensorend_reminders, R.string.st_sensorend_reminders to null, DsR.string.ds_reminder_add to null)
            rows(sensorEnd, null, R.string.st_sensorend_unlock to R.string.st_sensorend_unlock_summary)
            // THE night (docs/35 §7): the same time range as Night alerts, edited here too
            rows(
                sensorEnd,
                R.string.st_sensorend_night,
                R.string.st_sensorend_evening to null,
                R.string.st_sensorend_bedtime to null,
                R.string.st_sensorend_wakeup to null,
            )
            rows(
                sensorEnd,
                R.string.st_sensorend_countdowns,
                R.string.st_sensorend_countdown to R.string.st_sensorend_countdown_summary,
                R.string.st_sensorend_countdown_hours to null,
                R.string.st_sensorend_warmup to R.string.st_sensorend_warmup_summary,
            )
            // the sensor's time left on the graph: its home is here, Graph has the same row (docs/35 §7, docs/38); here
            // its group says where it shows
            link(
                sensorEnd,
                R.string.st_left_sensor_title,
                SearchTarget.Page(SettingsRoute.PartPage(GraphPart.SENSOR)),
                R.string.st_left_sensor_row,
                group = R.string.st_on_graph,
            )
            rows(sensorEnd, R.string.st_sensorend_after, R.string.st_sensorend_again to null)
            // the sensor's end in the calendar (the wearer's phone)
            rows(
                sensorEnd,
                R.string.st_calendar_group,
                R.string.st_calendar_title to null,
                R.string.st_calendar_where to null,
                R.string.st_calendar_gcal_title to R.string.st_calendar_gcal_hint,
                seen = Seen.Wearer,
            )
            link(sensorEnd, R.string.st_sensor, SearchTarget.Other(OtherPage.Sensor), R.string.st_sensor_summary_other)
            link(sensorEnd, R.string.st_night_title, SearchTarget.Page(SettingsRoute.NightAlerts), R.string.st_see_night)

            val help = SettingsRoute.Help
            rows(
                help,
                null,
                DsR.string.ds_report_problem to R.string.st_help_report_summary,
                R.string.st_help_idea to R.string.st_help_idea_summary,
            )
            // the same page as the start page's Alert reliability
            add(
                SearchEntry(
                    R.string.st_reliability_title,
                    SearchTarget.Page(help),
                    trail(help),
                    SearchTarget.Page(SettingsRoute.Reliability),
                    R.string.st_help_reliability_summary,
                    highlight = null,
                ),
            )
            // the guides' own place is the start page: here a way to them
            link(help, R.string.st_guides_title, SearchTarget.Page(SettingsRoute.Guides), R.string.st_guides_summary, group = null)
            rows(help, null, R.string.st_help_not_medical to null)

            pageRow(SettingsRoute.Guide, null, R.string.st_guide_summary, keywords = R.string.st_guide_keywords)

            val about = SettingsRoute.About
            rows(about, null, R.string.st_about_version to null)
            // the GitHub version's updater (#188): its answer's way out and its two switches
            // *Check again* is the update row's summary: up to date, that row flashes
            add(
                SearchEntry(
                    R.string.st_update_check_again,
                    SearchTarget.Page(about),
                    trail(about),
                    highlight = R.string.st_update_none,
                    updaterOnly = true,
                ),
            )
            rows(
                about,
                R.string.st_update_group,
                R.string.st_update_auto_checks to R.string.st_update_auto_checks_summary,
                R.string.st_update_auto_install to R.string.st_update_auto_install_summary,
                updaterOnly = true,
            )
            rows(about, null, R.string.st_about_versions to R.string.st_about_versions_summary)
            for (device in OTHER_DEVICES) {
                rows(about, R.string.st_other_devices, device.name to device.summary)
            }
            rows(
                about,
                null,
                DsR.string.ds_report_problem to R.string.st_help_report_summary,
                R.string.st_source_code to R.string.st_license,
                R.string.st_privacy to R.string.st_privacy_summary,
                R.string.st_not_medical to null,
            )

            val advanced = SettingsRoute.Advanced
            rows(advanced, R.string.st_adv_relays, R.string.st_adv_relays to null, R.string.st_adv_check_now to null)
            add(
                SearchEntry(
                    R.string.st_rep_activity,
                    SearchTarget.Page(advanced),
                    trail(advanced),
                    SearchTarget.Page(SettingsRoute.Log),
                    R.string.st_adv_log_summary,
                    R.string.st_adv_diagnostics,
                    highlight = null,
                ),
            )
            rows(advanced, R.string.st_adv_diagnostics, R.string.st_adv_identity to null, seen = Seen.Wearer)
            rows(advanced, R.string.st_adv_diagnostics, R.string.st_adv_this_phone to null, seen = Seen.Follower)
            rows(advanced, R.string.st_adv_stats, R.string.st_adv_sent to null, seen = Seen.Wearer)
            rows(advanced, R.string.st_adv_stats, R.string.st_adv_received to null, seen = Seen.Follower)
            rows(advanced, R.string.st_adv_stats, R.string.st_adv_notification to null)
            pageRow(SettingsRoute.Root, R.string.st_see_also, R.string.st_root_summary, keywords = R.string.st_root_keywords)
            link(advanced, R.string.st_help_title, SearchTarget.Page(SettingsRoute.Help), R.string.st_help_summary)

            // Root: its switch, what the phone has, and the ways to what needs it
            val root = SettingsRoute.Root
            rows(root, null, R.string.st_root_use to R.string.st_root_what, keywords = R.string.st_root_keywords)
            rows(root, R.string.st_root_phone, R.string.st_root to null, R.string.st_root_module to R.string.st_root_module_what)
            link(
                root,
                R.string.st_lock_widget,
                SearchTarget.Page(SettingsRoute.LockScreen),
                R.string.st_root_lock,
                group = R.string.st_root_needs,
            )
            link(
                root,
                DsR.string.ds_notif_style_root,
                SearchTarget.Page(SettingsRoute.StatusBar),
                DsR.string.ds_notif_style_root_summary,
                group = R.string.st_root_needs,
            )
            link(
                root,
                R.string.st_root_placement,
                SearchTarget.Page(SettingsRoute.Placement),
                R.string.st_root_placement_what,
                group = R.string.st_root_needs,
            )

            // Import and export: Export data and Import history (`:integrations`' rows: the app's `AppsSearch`), the
            // settings file (out of Advanced: it isn't an advanced feature, docs/35 §7) and the other data pages
            val files = SettingsRoute.ImportExport
            rows(
                files,
                R.string.st_adv_file,
                R.string.st_adv_export to R.string.st_adv_export_summary,
                R.string.st_adv_import to R.string.st_adv_import_summary,
                R.string.st_adv_reset to R.string.st_adv_reset_summary,
            )
            link(files, R.string.st_sharing, SearchTarget.Other(OtherPage.Sharing), R.string.st_sharing_summary)
            link(files, R.string.st_apps, SearchTarget.Other(OtherPage.Apps), R.string.st_apps_summary)
            link(files, R.string.st_backup_title, SearchTarget.Other(OtherPage.Backup), R.string.st_see_backup, seen = Seen.Wearer)

            val from = SettingsRoute.SettingsFrom
            rows(
                from,
                R.string.st_from_header,
                R.string.st_from_wearer to R.string.st_from_wearer_summary,
                R.string.st_from_custom to R.string.st_from_custom_summary,
                seen = Seen.Linked,
            )
            rows(
                from,
                R.string.st_from_start_from,
                R.string.st_from_copy to R.string.st_from_copy_summary,
                R.string.st_from_reset to R.string.st_from_reset_summary,
                seen = Seen.Linked,
            )
        }
}

/** A section's icon as the start page draws it (the coloured category icon, AOSP Settings' homepage icons). */
@Composable
fun SectionIcon(section: Section) = CategoryIcon(section.icon, section.color)
