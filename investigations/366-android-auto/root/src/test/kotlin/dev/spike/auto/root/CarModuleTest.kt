// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.os.Looper
import android.provider.Settings
import android.view.Display
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowDisplayManager
import java.io.File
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

    /** Android Auto calls [method], and ours is around it: [own] is what Android Auto itself would answer. */
    private fun call(
        method: String,
        self: Any?,
        args: List<Any?> = emptyList(),
        own: Any? = null,
    ): Any? =
        hooked.entries.single { it.key.name == method }.value.intercept(
            stub<XposedInterface.Chain> { m, _ ->
                when (m.name) {
                    "getThisObject" -> self
                    "getArgs" -> args
                    "proceed" -> own
                    else -> null
                }
            },
        )

    /** Android Auto's Application comes up: the module's hook after it runs. */
    private fun appStarts() {
        call("onCreate", app)
        pass(1_000)
    }

    /** Android's list of how Android Auto's processes ended. */
    private fun crashed(
        times: Int,
        reason: Int = ApplicationExitInfo.REASON_CRASH,
        status: Int = 0,
        note: String? = null,
    ) {
        val list = shadowOf(app.getSystemService(ActivityManager::class.java))
        repeat(times) {
            list.addApplicationExitInfo(
                ShadowActivityManager.ApplicationExitInfoBuilder
                    .newBuilder()
                    .setProcessName("$GEARHEAD:shared")
                    .setReason(reason)
                    .setStatus(status)
                    .setDescription(note)
                    .setTimestamp(System.currentTimeMillis())
                    .build(),
            )
        }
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

    @Test fun `the list of players is hooked only when one card was chosen, and the app hears what was found`() {
        on(Setup.BAR)
        module("$GEARHEAD:projection")
        assertTrue(hooked.keys.none { it.name == "getActiveSessions" })
        hooked.clear()
        prefs.edit().putString(Setup.ONE, "player").commit()
        module(GEARHEAD)
        assertTrue(hooked.isEmpty())
        module("$GEARHEAD:projection")
        assertTrue(
            hooked.keys.map { it.name }.containsAll(
                listOf("getActiveSessions", "addOnActiveSessionsChangedListener", "removeOnActiveSessionsChangedListener", "openInputStream", "openTypedAssetFileDescriptor"),
            ),
        )
        appStarts()
        assertTrue(told(Wire.REPORT).last().getStringExtra("text")!!.contains("one card: the list of players hooked"))
    }

    @Test fun `the app hears of a car, and what was found in it`() {
        on(Setup.CARD, Setup.REAL)
        module("$GEARHEAD:projection")
        appStarts()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
        car()
        assertEquals(1, told(Wire.HELLO).size)
        assertEquals("$LAB.CarReceiver", told(Wire.HELLO)[0].component!!.className)
        assertTrue(told(Wire.REPORT).last().getStringExtra("text")!!.contains("display: Dashboard · 410x700"))
        assertEquals(0, told(Wire.BRAKED).size)
    }

    @Test fun `the setting that adb can write turns it off`() {
        on(Setup.CARD, Setup.REAL)
        Settings.Global.putInt(app.contentResolver, "sukrara_car_off", 1)
        module("$GEARHEAD:projection")
        appStarts()
        car()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
    }

    @Test fun `after three crashes ours stays out, and the app is told`() {
        on(Setup.CARD, Setup.REAL)
        crashed(3)
        module("$GEARHEAD:projection")
        appStarts()
        car()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
        assertTrue(told(Wire.BRAKED).single().getStringExtra("why")!!.startsWith("Android Auto crashed or hung 3 times"))
    }

    @Test fun `Android's list says which of Android Auto's own exits were crashes`() {
        on(Setup.CARD, Setup.REAL)
        crashed(5, ApplicationExitInfo.REASON_EXIT_SELF)
        crashed(2, ApplicationExitInfo.REASON_EXIT_SELF, status = 10)
        crashed(1, ApplicationExitInfo.REASON_EXIT_SELF, note = "crash")
        module("$GEARHEAD:projection")
        appStarts()
        car()
        assertEquals(emptyList<Any>(), told(Wire.HELLO))
        assertTrue(told(Wire.BRAKED).single().getStringExtra("why")!!.startsWith("Android Auto crashed or hung 3 times"))
    }

    /** The widgets' switches, with stand-ins for the classes that the search finds. */
    private fun widgets() {
        on(Setup.WIDGETS)
        val classes = listOf(StandInFlag::class.java, StandInYesNo::class.java).joinToString(";") { it.name }
        prefs.edit().putString(Setup.FLAG_CLASSES, classes).putString(Setup.FLAG_BUILD, buildOf("/no/such.apk")).commit()
    }

    private val earth = StandInYesNo("CieloFeature__earth_enabled", false)

    @Test fun `a crash loop of the widgets is braked before Android Auto starts, in a process that draws nothing`() {
        widgets()
        crashed(3)
        module("$GEARHEAD:shared")
        call("attachBaseContext", app, listOf(app.baseContext))
        assertEquals(false, call("ev", earth, own = false))
        assertEquals(1, told(Wire.BRAKED).size)
        // asked once per process
        appStarts()
        assertEquals(1, told(Wire.BRAKED).size)
    }

    @Test fun `without crashes the widgets' switches answer in every process`() {
        widgets()
        crashed(2)
        module("$GEARHEAD:shared")
        assertEquals(true, call("ev", earth, own = false))
        call("attachBaseContext", app, listOf(app.baseContext))
        appStarts()
        assertEquals(true, call("ev", earth, own = false))
        assertEquals(emptyList<Any>(), told(Wire.HELLO) + told(Wire.BRAKED))
    }

    @Test fun `the widgets' switches without a class found change nothing`() {
        on(Setup.WIDGETS)
        module("$GEARHEAD:shared")
        assertTrue(hooked.isEmpty())
    }

    @Test fun `an exception of ours never leaves a hook`() {
        on(Setup.COVER)
        module("$GEARHEAD:projection")
        // not a MediaController: our part fails, Android Auto gets its own answer
        assertEquals("its own", call("getMetadata", "nonsense", own = "its own"))
    }
}

/** When Android Auto crashes again and again, ours stays out of it. */
class BrakeTest {
    private val now = 1_790_000_000_000L

    private fun exits(
        n: Int,
        reason: Int = ApplicationExitInfo.REASON_CRASH,
        ago: Long = 60_000,
        status: Int = 0,
        note: String = "",
    ) = List(n) { Exit(now - ago - it, reason, status, note) }

    private fun stops(
        exits: List<Exit>,
        since: Long = 0,
    ) = Brake.why(exits, since, now) != null

    @Test fun `three crashes or hangs, however long after the start`() {
        assertFalse(stops(exits(2)))
        assertTrue(stops(exits(3)))
        assertTrue(stops(exits(1) + exits(1, ApplicationExitInfo.REASON_ANR, 40 * 60_000L) + exits(1, ApplicationExitInfo.REASON_CRASH_NATIVE, 90 * 60_000L)))
        assertTrue(stops(exits(3, ApplicationExitInfo.REASON_SIGNALED)))
    }

    @Test fun `Android Auto ending itself counts when it or Android says that it crashed`() {
        val itself = ApplicationExitInfo.REASON_EXIT_SELF
        assertTrue(stops(exits(3, itself, status = 1)))
        // Android knew of the crash, and the exit after it wrote over the reason
        assertTrue(stops(exits(3, itself, note = "crash")))
        assertFalse(stops(exits(9, itself) + exits(2, itself, status = 10)))
        assertTrue(stops(exits(9, itself) + exits(2, itself, status = 10) + exits(1)))
        // a number alone says nothing about the other ends
        assertFalse(stops(exits(9, ApplicationExitInfo.REASON_USER_REQUESTED, status = 9)))
    }

    @Test fun `closing Android Auto on purpose, an update or a lack of memory never count`() {
        assertFalse(
            stops(
                exits(9, ApplicationExitInfo.REASON_USER_REQUESTED) + exits(9, ApplicationExitInfo.REASON_PACKAGE_UPDATED) +
                    exits(9, ApplicationExitInfo.REASON_LOW_MEMORY) + exits(9, ApplicationExitInfo.REASON_EXIT_SELF) + exits(2),
            ),
        )
    }

    @Test fun `old ones, and those from before it was turned on again, don't count`() {
        assertFalse(stops(exits(9, ago = Brake.WITHIN_MS)))
        assertFalse(stops(exits(9), since = now - 30_000))
        assertTrue(stops(exits(9), since = now - 90_000))
    }
}

/** What the module says: everything once, and a failure always. */
class SaidTest {
    @Test fun `many lines can't silence a failure`() {
        val said = Said()
        repeat(500) { said.add("line $it") }
        assertFalse(said.add("one more line"))
        assertTrue(said.add("card failed: java.lang.IllegalStateException: no"))
        assertTrue(said.toString().startsWith("card failed"))
    }

    @Test fun `each line once, the same failure of another object too`() {
        val said = Said()
        assertTrue(said.add("car: connected"))
        assertFalse(said.add("car: connected"))
        assertTrue(said.add("look failed: View@1a2b3c4 is gone"))
        assertFalse(said.add("look failed: View@99ffee0 is gone"))
    }
}

/** The app's side: the main switch, where the values come from, and who may send readings. */
@RunWith(RobolectricTestRunner::class)
class LabTest {
    private val app = RuntimeEnvironment.getApplication()

    @Before fun fresh() {
        Lab.init(app)
        Lab.real(false)
        Lab.turn(true)
    }

    private val setup get() = Setup(Lab.settings)

    @Test fun `the brake turns the main switch off, and turning it on starts the count again`() {
        Lab.braked("Android Auto crashed or hung 3 times in two hours")
        assertFalse(setup.on)
        assertTrue(Lab.why!!.startsWith("Turned itself off"))
        val before = System.currentTimeMillis()
        Lab.turn(true)
        assertTrue(setup.on)
        assertNull(Lab.why)
        assertTrue(setup.since >= before)
    }

    @Test fun `made-up values are chosen, last an hour, and never mix with real ones`() {
        val now = System.currentTimeMillis()
        assertNull(setup.snap(now) { error("not asked") })
        Lab.demo(DemoKind.LOW)
        assertTrue(setup.snap(System.currentTimeMillis()) { error("not asked") }!!.demo)
        assertNull(setup.demoAt(setup.demoUntil))
        // the clock put back doesn't give them more time
        assertNull(setup.demoAt(setup.demoUntil - Setup.DEMO_MS - 1))
        Lab.real(true)
        assertNull(setup.demoAt(System.currentTimeMillis()))
        Lab.add(Point(now, 99), 0f)
        assertEquals(listOf(Point(now, 99)), Lab.readings().points)
        Lab.demo(DemoKind.MOVING)
        assertFalse(setup.real)
        assertEquals(emptyList<Point>(), Lab.readings().points)
    }

    @Test fun `a reading from before the clock was put back doesn't hold off new ones`() {
        Lab.real(true)
        val now = System.currentTimeMillis()
        app.getSharedPreferences("kept", Context.MODE_PRIVATE).edit().putString("points", "[[${now + 600_000},150]]").commit()
        Lab.add(Point(now, 99), 0f)
        assertEquals(listOf(Point(now, 99)), Lab.readings().points)
    }

    @Test fun `only Sukrara may send readings`() {
        val receiver = app.packageManager.getReceiverInfo(ComponentName(app, SukraraReceiver::class.java), PackageManager.ComponentInfoFlags.of(0))
        assertEquals("app.mauri.sukrara.permission.SYSTEMUI_STATE", receiver.permission)
        // and that is still a permission only Sukrara's signature gets
        val sukrara = File("../../../apps/android/monitor/src/main/AndroidManifest.xml").readText()
        val name = "android:name=\"\${applicationId}.permission.SYSTEMUI_STATE\""
        assertTrue(Regex("<permission\\s+${Regex.escape(name)}\\s+android:protectionLevel=\"signature\"").containsMatchIn(sukrara))
        assertTrue("<uses-permission $name" in sukrara)
    }
}
