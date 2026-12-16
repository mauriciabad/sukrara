// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The resources a widget or a custom notification names keep their numbers from one version to the next (#315): the
 * launcher and System UI get them as numbers, and right after an update may read them in the other version's resources.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ResourceIdsTest {
    private val pinned =
        File("resource-ids.txt").readLines().filter { it.isNotBlank() }.associate { line ->
            val (name, id) = line.split(" = ")
            name to Integer.decode(id)
        }

    @Test fun `the pinned numbers are the app's`() {
        val res = ApplicationProvider.getApplicationContext<Application>().resources
        // a resource that is gone leaves its line: the number is never used for another one
        val moved = pinned.filter { (name, id) -> res.getIdentifier(name, null, null).let { it != 0 && it != id } }
        assertEquals("pinned resources with another number", emptyMap<String, Int>(), moved)
    }

    @Test fun `everything a widget can name is pinned`() {
        val glance = listOf("layout", "id", "drawable").flatMap { type -> fields("androidx.glance.appwidget.R$$type", type) }
        val own =
            (listOf("widgets" to "layout", "widgets" to "id", "widgets" to "xml", "monitor" to "layout", "monitor" to "id"))
                .flatMap { (module, type) -> fields("app.mauri.sukrara.$module.R$$type", type) }
                .filter { (name, _) -> OWN.matches(name.substringAfter('/')) }
        assertTrue("Glance's resources weren't found", glance.size > 1_000)
        val missing = (glance + own).distinct().filter { (name, _) -> name !in pinned }
        assertTrue(
            "add to apps/android/app/resource-ids.txt:\n" + missing.joinToString("\n") { (n, id) -> "$n = 0x%08x".format(id) },
            missing.isEmpty(),
        )
    }

    private fun fields(
        owner: String,
        type: String,
    ): List<Pair<String, Int>> =
        Class.forName(owner).fields.filter { it.type == Int::class.javaPrimitiveType }.map {
            "app.mauri.sukrara:$type/${it.name}" to
                it.getInt(null)
        }

    private companion object {
        /** The widgets' own layouts and the glucose notification's card. */
        val OWN = Regex("(widget_|monitor_notif_).*|probe")
    }
}
