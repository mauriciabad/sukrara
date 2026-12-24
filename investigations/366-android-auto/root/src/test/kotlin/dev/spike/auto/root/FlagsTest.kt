// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Method

/** Records what would be hooked, and runs it as LSPosed would. */
class FakeHooks : Hooks {
    val after = LinkedHashMap<Method, (Any?, List<Any?>, Any?) -> Any?>()
    val before = LinkedHashMap<Method, (Any?, List<Any?>) -> List<Any?>>()

    override fun after(
        method: Method,
        block: (Any?, List<Any?>, Any?) -> Any?,
    ) {
        after[method] = block
    }

    override fun before(
        method: Method,
        block: (Any?, List<Any?>) -> List<Any?>,
    ) {
        before[method] = block
    }

    fun call(
        self: Any,
        name: String,
        vararg args: Any?,
    ): Any? {
        val m = after.keys.single { it.name == name && it.declaringClass.isInstance(self) && it.parameterCount == args.size }
        m.isAccessible = true
        return after.getValue(m)(self, args.toList(), m.invoke(self, *args))
    }
}

/** The shape that others describe for 18.2 and 18.3: a parent that knows the name and reads the value, typed children. */
@Suppress("unused")
abstract class StandInFlag(
    private val pkg: String,
    private val flag: String,
    private val value: Any?,
) {
    open fun ev(): Any? = value

    fun ew(c: Context?): Any? = value

    fun ex(
        source: Any?,
        c: Context?,
        fresh: Boolean,
    ): Any? = value

    fun describe(): String = "$pkg#$flag"

    fun convert(raw: Any?): Any? = raw
}

class StandInYesNo(
    flag: String,
    value: Boolean,
) : StandInFlag("com.google.android.projection.gearhead", flag, value) {
    fun l(c: Context?): Boolean = ew(c) as Boolean
}

class StandInText(
    flag: String,
    value: String,
) : StandInFlag("com.google.android.projection.gearhead", flag, value)

@RunWith(RobolectricTestRunner::class)
class FlagsTest {
    private val said = ArrayList<String>()
    private val hooks = FakeHooks()
    private val family = listOf(StandInFlag::class.java, StandInYesNo::class.java, StandInText::class.java).joinToString(";") { it.name }

    private fun flags(
        more: Boolean = false,
        classes: String = family,
    ): Flags {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("t", 0)
        p
            .edit()
            .putBoolean(Setup.ON, true)
            .putBoolean(Setup.WIDGETS, true)
            .putBoolean(Setup.WIDGETS_MORE, more)
            .putString(Setup.FLAG_CLASSES, classes)
            .putString(Setup.FLAG_BUILD, "1-2")
            .commit()
        return Flags(hooks, Setup(p)) { said += it }
    }

    private fun Flags.install(build: String = "1-2") = install(javaClass.classLoader!!, build)

    @Test fun `the four switches of the widgets answer with ours, the rest with Google's`() {
        val f = flags()
        f.install()
        assertTrue(f.installed)
        val earth = StandInYesNo("CieloFeature__earth_enabled", false)
        assertEquals(true, hooks.call(earth, "ev"))
        assertEquals(true, hooks.call(earth, "ew", null))
        assertEquals(true, hooks.call(earth, "ex", null, null, false))
        assertEquals(true, hooks.call(earth, "l", null))
        assertEquals("CAR.SYS", hooks.call(StandInText("CieloFeature__earth_status", ""), "ev"))
        assertEquals("system_theme", hooks.call(StandInText("CieloFeature__cielo_status", ""), "ev"))
        assertEquals(false, hooks.call(StandInYesNo("CieloFeature__earth_mini_dashboard_card_enabled", false), "ev"))
        assertEquals("x", hooks.call(StandInText("Media__something", "x"), "ev"))
        assertTrue("CieloFeature__earth_enabled = true (was false)" in said.joinToString())
    }

    @Test fun `with the extra switch the mixed cards too`() {
        flags(more = true).install()
        assertEquals(true, hooks.call(StandInYesNo("CieloFeature__earth_mini_dashboard_card_enabled", false), "ev"))
    }

    @Test fun `the name itself and the converter are never touched`() {
        flags().install()
        assertFalse(hooks.after.keys.any { it.name in listOf("describe", "convert", "toString", "equals", "hashCode") })
    }

    @Test fun `a value of another type stays`() {
        flags().install()
        assertEquals("no", hooks.call(StandInText("CieloFeature__earth_enabled", "no"), "ev"))
    }

    @Test fun `nothing after an update of Android Auto, before the search, or on classes of another shape`() {
        flags().run {
            install("3-4")
            assertFalse(installed)
        }
        flags(classes = "").run {
            install()
            assertFalse(installed)
        }
        flags(classes = "java.lang.Integer;no.such.Class").run {
            install()
            assertFalse(installed)
        }
        assertTrue(hooks.after.isEmpty())
    }

    @Test fun `off means Google's own again`() {
        val f = flags()
        f.install()
        f.off()
        assertEquals(false, hooks.call(StandInYesNo("CieloFeature__earth_enabled", false), "ev"))
    }
}
