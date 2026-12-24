// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.OpenedByPersonActivity.Companion.byItself
import app.mauri.sukrara.core.model.NavTargets

/**
 * What a tap on *Sukrara's card* in the car opens on the phone: the glucose, *by itself*: nobody has touched the phone, so it answers
 * no alert (contracts/alerts/SPEC.md §4 "The car's screen is not the phone").
 *
 * Android tells `PendingIntent`s apart by their intent without its extras. With an intent another one uses, that mark could end up in
 * a notification's or a widget's, and a tap on an alert would no longer answer it: [CAR] makes this one its own (`CarCardTapTest`).
 */
internal fun carCardTap(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(NavTargets.ACTION_GLUCOSE)
            .setIdentifier(CAR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .byItself(),
        PendingIntent.FLAG_IMMUTABLE,
    )

private const val CAR = "car"
