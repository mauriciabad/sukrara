// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationManager
import android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS
import android.app.NotificationManager.INTERRUPTION_FILTER_ALL
import android.app.NotificationManager.INTERRUPTION_FILTER_NONE
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import android.app.NotificationManager.Policy
import android.content.Context
import android.media.AudioManager
import android.media.AudioManager.RINGER_MODE_NORMAL
import android.media.AudioManager.RINGER_MODE_SILENT
import android.media.AudioManager.RINGER_MODE_VIBRATE
import android.os.Build
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibratorManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Do Not Disturb and Sukrara's own ring (#372): it does what Android would have done with that alert. The bench, connected to Android Auto:
 * while Do Not Disturb was on, each alert at notification volume was silent, also one that it lets through, since Android says then that
 * the phone is on silent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class DndRingTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val phone = AndroidRingPhone(ctx, background = { it.run() }, thread = { it(Looper.getMainLooper()) })

    @Before fun setUp() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        AlertChannels.ensure(ctx)
    }

    /**
     * Do Not Disturb on, all that Android 16 makes of it (`ZenModeHelper`, `AudioService.updateZenModeAffectedStreams`) on a phone whose
     * switch is on [ringer]. [lets]: the categories that *Priority* lets through. [overrides]: whether the mode takes overrides.
     */
    private fun dnd(
        filter: Int,
        lets: Int = 0,
        ringer: Int = RINGER_MODE_NORMAL,
        override: Boolean = false,
        overrides: Boolean = true,
    ) {
        val priority = filter == INTERRUPTION_FILTER_PRIORITY
        for (alarm in listOf(true, false)) nm.getNotificationChannel(channel(alarm)).setBypassDnd(override)
        nm.setInterruptionFilter(filter)
        shadowOf(nm).setConsolidatedNotificationPolicy(policy(lets, overrides))
        audio.ringerMode = RINGER_MODE_SILENT
        Settings.Global.putInt(ctx.contentResolver, Settings.Global.MODE_RINGER, if (priority) ringer else RINGER_MODE_SILENT)
        val alarms = filter == INTERRUPTION_FILTER_ALARMS || (priority && lets and ALARMS != 0)
        val others = priority && ringer == RINGER_MODE_NORMAL && (lets and REMINDERS != 0 || (override && overrides))
        audio.setStreamVolume(AudioManager.STREAM_ALARM, if (alarms) 5 else 0, 0)
        audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, if (others) 5 else 0, 0)
    }

    /** The constructor that takes a mode's answer to the overrides is hidden from apps. */
    private fun policy(
        lets: Int,
        overrides: Boolean,
    ): Policy {
        val int = Int::class.javaPrimitiveType
        val state = if (overrides) 1 else 1 or 2
        val made = Policy::class.java.getConstructor(int, int, int, int, int, int)
        return made.newInstance(lets, 0, 0, 0, state, Policy.CONVERSATION_SENDERS_NONE)
    }

    private fun channel(alarm: Boolean) = AlertChannels.id(ctx, AlertKind.LOW, alarm)

    private fun facts(alarm: Boolean) = phone.facts(channel(alarm), AlertKind.LOW, alarm)

    private fun does(alarm: Boolean): List<String> {
        val facts = facts(alarm)
        return listOfNotNull("rings".takeIf { facts.sounds }, "vibrates".takeIf { facts.vibrates })
    }

    private val both = listOf("rings", "vibrates")
    private val rings = listOf("rings")
    private val vibrates = listOf("vibrates")
    private val nothing = emptyList<String>()

    /** Said as [expected] of an alert at notification volume, and as [alarm] of one like an alarm. */
    private fun check(
        case: String,
        expected: List<String>,
        alarm: List<String>,
    ) {
        assertEquals("$case, at notification volume", expected, does(alarm = false))
        assertEquals("$case, like an alarm", alarm, does(alarm = true))
    }

    @Test fun `what Do Not Disturb lets through rings and vibrates, and what it holds back does neither`() {
        val priority = INTERRUPTION_FILTER_PRIORITY
        dnd(priority, lets = ALARMS)
        check("Android's own choice, alarms", nothing, both)
        dnd(priority, lets = ALARMS or REMINDERS)
        check("alarms and reminders", both, both)
        dnd(priority, lets = REMINDERS)
        check("reminders, no alarms: the bench", both, nothing)
        dnd(priority)
        check("nothing", nothing, nothing)
        dnd(INTERRUPTION_FILTER_NONE, lets = ALARMS or REMINDERS, override = true)
        check("total silence", nothing, nothing)
        // Android puts the phone on silent itself then, and vibrates for no alarm of a notification's either
        dnd(INTERRUPTION_FILTER_ALARMS, override = true)
        check("alarms only", nothing, rings)
    }

    @Test fun `an override gets through, unless the mode takes none`() {
        val priority = INTERRUPTION_FILTER_PRIORITY
        dnd(priority, lets = ALARMS, override = true)
        check("alarms", both, both)
        // the alarm volume is off while alarms are
        dnd(priority, override = true)
        check("nothing else", both, vibrates)
        // a mode can say no to overrides from Android 15 on
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        dnd(priority, lets = ALARMS, override = true, overrides = false)
        check("alarms, no app", nothing, both)
        dnd(priority, override = true, overrides = false)
        check("nothing, no app", nothing, nothing)
    }

    @Test fun `the phone's own switch holds in Do Not Disturb too`() {
        val lets = ALARMS or REMINDERS
        dnd(INTERRUPTION_FILTER_PRIORITY, lets, RINGER_MODE_VIBRATE)
        check("on vibrate", vibrates, both)
        assertTrue(facts(alarm = false).phone, facts(alarm = false).phone.endsWith("phone on vibrate, Do Not Disturb on"))
        dnd(INTERRUPTION_FILTER_PRIORITY, lets, RINGER_MODE_SILENT)
        check("on silent", nothing, rings)
        assertTrue(facts(alarm = false).phone, facts(alarm = false).phone.endsWith("phone on silent, Do Not Disturb on"))
        dnd(INTERRUPTION_FILTER_PRIORITY, lets)
        assertTrue(facts(alarm = false).phone, facts(alarm = false).phone.endsWith("phone not on silent, Do Not Disturb on"))
        // and without it what Android says is the switch, half a second before it is saved
        nm.setInterruptionFilter(INTERRUPTION_FILTER_ALL)
        check("Do Not Disturb off", nothing, rings)
    }

    @Test fun `where the phone doesn't say its switch, the notification volume does`() {
        dnd(INTERRUPTION_FILTER_PRIORITY, lets = ALARMS or REMINDERS)
        Settings.Global.putString(ctx.contentResolver, Settings.Global.MODE_RINGER, null)
        check("it isn't 0", both, both)
        audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
        check("0", nothing, rings)
    }

    @Test fun `connected to Android Auto, only what the person silenced is said to be quiet`() =
        runTest {
            val player = FakeRingPhone().apply { silencer = Silencer.CAR }
            val car =
                object : RingPhone by player {
                    override fun facts(
                        channelId: String,
                        kind: AlertKind,
                        alarm: Boolean,
                    ) = phone.facts(channelId, kind, alarm)
                }
            val proof = RingProof(car, clock = { currentTime })

            suspend fun ring(): Rang {
                proof.expect("level", channel(alarm = false), AlertKind.LOW, alarm = false)
                return proof.prove(listOf(DueRing("level", AlertKind.LOW, alarm = false))).single()
            }
            dnd(INTERRUPTION_FILTER_PRIORITY, lets = ALARMS)
            assertEquals(Rang.By.QUIET, ring().by)
            assertEquals(emptyList<FakeRingPhone.Own>(), player.played)
            dnd(INTERRUPTION_FILTER_PRIORITY, lets = ALARMS or REMINDERS)
            assertEquals(Rang.By.SUKRARA, ring().by)
            assertTrue(player.played.single().run { sound && vibrate })
            // Android lets no sound of Sukrara's own out: nobody has heard it, which isn't the person's choice
            player.comesOut = { false }
            player.starting = { player.says(OwnRing.VIBRATES) }
            dnd(INTERRUPTION_FILTER_PRIORITY, lets = REMINDERS)
            val only = ring()
            assertEquals(Rang.By.NOBODY, only.by)
            assertTrue(only.words, only.vibrated && only.words.startsWith("only vibrated"))
            player.starting = { player.says(OwnRing.NONE) }
            assertFalse("its player failed", ring().vibrated)
            // it only vibrates, as the phone is set: that is all of it, and it didn't ring
            player.starting = {}
            player.comesOut = { true }
            dnd(INTERRUPTION_FILTER_PRIORITY, lets = ALARMS or REMINDERS, ringer = RINGER_MODE_VIBRATE)
            val buzz = ring()
            assertEquals(Rang.By.SUKRARA, buzz.by)
            assertTrue(buzz.words, buzz.words.startsWith("vibrated by Sukrara, without sound"))
        }

    /** Android drops an app's vibration of an alarm while no alarm gets through, whoever lets the alert itself through. */
    @Test fun `its vibration is an alarm's, and a call's while alarms are off`() {
        val vibrator = shadowOf(ctx.getSystemService(VibratorManager::class.java).defaultVibrator)
        val said = mutableListOf<OwnRing>()

        fun usage(sound: Boolean = false): Int {
            phone.play(facts(alarm = false), sound = sound, vibrate = true, inCall = false) { said += it }
            return (vibrator.vibrationAttributesFromLastVibration as VibrationAttributes).usage
        }
        nm.setInterruptionFilter(INTERRUPTION_FILTER_ALL)
        assertEquals(VibrationAttributes.USAGE_ALARM, usage())
        dnd(INTERRUPTION_FILTER_PRIORITY, lets = ALARMS or REMINDERS)
        assertEquals(VibrationAttributes.USAGE_ALARM, usage())
        said.clear()
        dnd(INTERRUPTION_FILTER_PRIORITY, lets = REMINDERS)
        assertEquals(VibrationAttributes.USAGE_COMMUNICATION_REQUEST, usage(sound = true))
        assertEquals("its sound can't come out, and it says so", listOf(OwnRing.VIBRATES), said)
        said.clear()
        phone.play(facts(alarm = false), sound = true, vibrate = false, inCall = false) { said += it }
        assertEquals("nor does it vibrate", listOf(OwnRing.NONE), said)
        // turned on since the alert was posted: that one is to stay silent
        dnd(INTERRUPTION_FILTER_NONE)
        assertEquals(VibrationAttributes.USAGE_ALARM, usage())
    }

    private companion object {
        const val ALARMS = Policy.PRIORITY_CATEGORY_ALARMS
        const val REMINDERS = Policy.PRIORITY_CATEGORY_REMINDERS
    }
}
