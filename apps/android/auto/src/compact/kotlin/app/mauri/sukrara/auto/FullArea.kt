// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import androidx.car.app.CarContext

/** No access to a drawing surface in a Compact-only build. */
@Suppress("UNUSED_PARAMETER")
internal fun fullArea(context: CarContext, fallback: () -> Unit): Area? = null
