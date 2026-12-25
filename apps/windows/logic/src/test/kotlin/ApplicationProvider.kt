// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package androidx.test.core.app

import android.content.Context
import org.robolectric.RuntimeEnvironment

object ApplicationProvider {
    @Suppress("UNCHECKED_CAST")
    fun <T : Context> getApplicationContext(): T = RuntimeEnvironment.getApplication() as T
}
