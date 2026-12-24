// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.session.MediaController
import android.os.Looper
import android.provider.Settings
import android.view.Display
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDisplayManager
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.time.Duration

/** The module as LSPosed runs it, with a stand-in LSPosed: which processes, which switches, what is hooked, what is told. */
@RunWith(RobolectricTestRunner::class)
class CarModuleTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val prefs = app.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val hooked = LinkedHashMap<Executable, Hooker>()

    @Before fun clean() {
        prefs.edit().clear().commit()
    }

    private inline fun <reified T : Any> stub(crossinline answer: (Method, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, m, args -> answer(m, args ?: emptyArray()) } as T

    private fun module(process: String): CarModule {
        val lsposed =
            stub<XposedInterface> { m, args ->
                when (m.name) {
                    "getRemotePreferences" -> prefs
                    "hook" -> builder(args[0] as Executable)
                    else -> null
                }
            }
        return CarModule().apply {
            attachFramework(lsposed) {}
            onModuleLoaded(
                stub<ModuleLoadedParam> { m, _ -> if (m.name == "getProcessName") process else false },
            )
            onPackageReady(
                stub<PackageReadyParam> { m, _ ->
                    when (m.name) {
                        "getPackageName" -> GEARHEAD
                        "isFirstPackage" -> true
                        "getClassLoader" -> javaClass.classLoader
                        "getApplicationInfo" -> ApplicationInfo(app.applicationInfo).apply { sourceDir = "/no/such.apk" }
                        else -> null
                    }
                },
            )
        }
    }

    private fun builder(target: Executable): XposedInterface.HookBuilder {
        lateinit var self: XposedInterface.HookBuilder
        self =
            stub<XposedInterface.HookBuilder> { m, args ->
                if (m.name == "intercept") {
                    hooked[target] = args[0] as Hooker
                    null
                } else {
                    self
                }
            }
        return self
    }

    /** Android Auto's Application comes up: the module's hook after it runs. */
    private fun appStarts() {
        val (method, hook) = hooked.entries.single { it.key.name == "onCreate" }
        hook.intercept(
            stub<XposedInterface.Chain> { m, _ ->
                when (m.name) {
                    "getThisObject" -> app
                    "getArgs" -> emptyList<Any?>()
                    "getExecutable" -> method
                    else -> null
                }
            },
        )
        pass(1_000)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun told(action: String) = shadowOf(app).broadcastIntents.filter { it.action == action }

    private fun car() {
        val id = ShadowDisplayManager.addDisplay("w410dp-h700dp-mdpi", "Dashboard")
        val d = app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(id)
        shadowOf(d).setFlags(Display.FLAG_PRIVATE)
        pass(3_000)
    }

    private fun on(vararg keys: String) = prefs.edit().apply { (keys.toList() + Setup.ON).forEach { putBoolean(it, true) } }.commit()

    @Test fun `with the main switch off nothing is hooked`() {
        prefs.edit().putBoolean(Setup.COVER, true).commit()
        module("$GEARHEAD:projection")
        assertTrue(hooked.isEmpty())
    }

    @Test fun `only the process that draws the car's screen is touched`() {
        on(Setup.COVER, Setup.BAR)
        for (other in listOf(GEARHEAD, "$GEARHEAD:car", "$GEARHEAD:shared", "$GEARHEAD:watchdog")) module(other)
        assertTrue(hooked.keys.toString(), hooked.isEmpty())
        module("$GEARHEAD:projection")
        assertEquals(
            setOf("getMetadata", "registerCallback", "unregisterCallback", "onCreate", "callApplicationOnCreate"),
            hooked.keys.map { it.name }.toSet(),
        )
        assertTrue(hooked.keys.all { it.declaringClass == MediaController::class.java || it.declaringClass.name.startsWith("android.app.") })
    }

    @Test fun `the app hears of a car, once as a start, and that Android Auto still runs a minute later`() {
        on(Setup.CARD)
        module("$GEARHEAD:projection")
        appStarts()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
        car()
        assertEquals(listOf(true), told(Wire.HELLO).map { it.getBooleanExtra("first", false) })
        assertEquals("$LAB.CarReceiver", told(Wire.HELLO)[0].component!!.className)
        assertTrue(told(Wire.REPORT).last().getStringExtra("text")!!.contains("display: Dashboard · 410x700"))
        assertEquals(0, told(Wire.ALIVE).size)
        pass(61_000)
        assertEquals(1, told(Wire.ALIVE).size)
    }

    @Test fun `the setting that adb can write turns it off`() {
        on(Setup.CARD)
        Settings.Global.putInt(app.contentResolver, "sukrara_car_off", 1)
        module("$GEARHEAD:projection")
        appStarts()
        car()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
    }

    @Test fun `the widgets' switches without a class found change nothing`() {
        on(Setup.WIDGETS)
        module("$GEARHEAD:shared")
        assertTrue(hooked.isEmpty())
    }

    @Test fun `an exception of ours never leaves a hook`() {
        on(Setup.COVER)
        module("$GEARHEAD:projection")
        val get = hooked.entries.single { it.key.name == "getMetadata" }.value
        // not a MediaController: our part fails, Android Auto gets its own answer
        val result =
            get.intercept(
                stub<XposedInterface.Chain> { m, _ ->
                    when (m.name) {
                        "getThisObject" -> "nonsense"
                        "getArgs" -> emptyList<Any?>()
                        "proceed" -> "its own"
                        else -> null
                    }
                },
            )
        assertEquals("its own", result)
    }
}

/** The app's own brake: a start of Android Auto that repeats turns everything off. */
@RunWith(RobolectricTestRunner::class)
class BrakeTest {
    private val now = 1_790_000_000_000L

    @Before fun app() {
        Lab.init(RuntimeEnvironment.getApplication())
        Lab.turnedOn()
        Lab.set { putBoolean(Setup.ON, true) }
    }

    private val on get() = Setup(Lab.settings).on

    @Test fun `the third start in five minutes`() {
        Lab.started(now)
        Lab.started(now + 20_000)
        assertTrue(on)
        Lab.started(now + 40_000)
        assertEquals(false, on)
        assertTrue(Lab.why!!.startsWith("Turned itself off"))
    }

    @Test fun `a minute of life, or time between them, starts the count again`() {
        Lab.started(now)
        Lab.started(now + 20_000)
        Lab.alive()
        pass()
        Lab.started(now + 90_000)
        Lab.started(now + 90_000 + 6 * 60_000)
        Lab.started(now + 90_000 + 12 * 60_000)
        assertTrue(on)
    }

    private fun pass() = shadowOf(Looper.getMainLooper()).idle()
}
