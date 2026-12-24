// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package android.content

/** What the words and the fonts are read through. */
open class Context(val resources: android.content.res.Resources) {
    val applicationContext get() = this
    val assets get() = resources.assets
    val packageName = ""

    fun createConfigurationContext(c: android.content.res.Configuration) = Context(resources.of(c.locales[0]))

    fun getString(id: Int) = resources.getString(id)
    fun getString(id: Int, vararg a: Any?) = resources.getString(id, *a)
}
