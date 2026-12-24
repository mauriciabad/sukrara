// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.integrations.notifications.AppNotificationListener

/**
 * The component Android knows as Sukrara's notification listener, for every app it reads ([AppNotificationListener]). It
 * keeps MiniMed's name and package for good: people granted the access to this component, and under another name they would
 * lose it.
 */
class MiniMedListener : AppNotificationListener()
