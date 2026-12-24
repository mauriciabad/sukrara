// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.icu.text.ListFormatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Notification access* on the page of an app whose notifications Sukrara reads ([app], its installed [pkg]): on, with every
 * app read now (the access is one for all of them: turned off here, each of them stops), or off and what that costs. Where
 * Android may block it, [onClick] leads to the steps past that (`NotificationAccessSteps`).
 */
@Composable
fun NotificationAccessRow(
    app: ReadApp,
    pkg: String?,
    access: Boolean,
    restriction: AccessRestriction,
    onClick: () -> Unit,
) = NavigationRow(
    stringResource(DsR.string.ds_access),
    onClick,
    summary =
        when {
            access -> stringResource(R.string.in_access_on, ListFormatter.getInstance().format(AppFeeds.names(app, pkg)))
            restriction == AccessRestriction.Restricted -> stringResource(R.string.in_access_restricted)
            else -> stringResource(R.string.in_access_off, app.name(pkg))
        },
    icon = if (access) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
    warning = !access,
)
