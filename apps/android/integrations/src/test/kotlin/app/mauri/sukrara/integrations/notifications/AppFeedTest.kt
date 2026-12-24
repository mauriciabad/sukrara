// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.core.model.dexcomapp.DexcomWords
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.integrations.dexcomapp.DexcomApp
import app.mauri.sukrara.integrations.dexcomapp.DexcomFeed
import app.mauri.sukrara.integrations.dexcomapp.DexcomSelfCheck
import app.mauri.sukrara.integrations.dexcomapp.LoadedDexcom
import app.mauri.sukrara.integrations.minimed.LoadedVocabulary
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import app.mauri.sukrara.integrations.minimed.MiniMedListener
import app.mauri.sukrara.integrations.omnipod.Omnipod5App
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Every post goes to its app's reader and to no other, through the real listener. */
@RunWith(RobolectricTestRunner::class)
class AppFeedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val said = ArrayList<String>()

    private val listener = Robolectric.buildService(MiniMedListener::class.java).create().get()

    @Before
    fun setUp() {
        for (feed in AppFeeds.all) feed.wanted.value = null
        MiniMedFeed.receiver =
            object : MiniMedFeed.Receiver {
                override fun posted(
                    pkg: String,
                    versionCode: Long,
                    snapshot: MiniMedSnapshot,
                    vocabulary: LoadedVocabulary,
                ) {
                    said += "minimed posted"
                }

                override fun alert(
                    pkg: String,
                    versionCode: Long,
                    key: String,
                    snapshot: MiniMedSnapshot,
                    vocabulary: LoadedVocabulary,
                ) {
                    said += "minimed alert"
                }

                override fun alertRemoved(key: String) {
                    said += "minimed alert removed"
                }

                override fun alertsShowing(keys: Set<String>) {
                    said += "minimed showing ${keys.size}"
                }

                override fun refused(pkg: String) {
                    said += "minimed refused"
                }

                override fun removed() {
                    said += "minimed removed"
                }

                override fun updated(pkg: String) {
                    said += "minimed updated"
                }
            }
        DexcomFeed.receiver =
            object : DexcomFeed.Receiver {
                override fun connected() {
                    said += "dexcom connected"
                }

                override fun posted(
                    pkg: String,
                    versionCode: Long,
                    key: String,
                    post: DexcomPost,
                    app: LoadedDexcom,
                ) {
                    said += "dexcom posted"
                }

                override fun refused(
                    pkg: String,
                    key: String,
                ) {
                    said += "dexcom refused"
                }

                override fun removed(key: String) {
                    said += "dexcom removed"
                }

                override fun showing(keys: Set<String>) {
                    said += "dexcom showing ${keys.size}"
                }

                override fun updated(pkg: String) {
                    said += "dexcom updated"
                }
            }
        Omnipod5Feed.receiver =
            object : Omnipod5Feed.Receiver {
                override fun posted(
                    pkg: String,
                    key: String,
                    post: Omnipod5Post,
                ) {
                    said += "omnipod posted ${post.title}"
                }

                override fun removed(key: String) {
                    said += "omnipod removed"
                }

                override fun showing(keys: Set<String>) {
                    said += "omnipod showing ${keys.size}"
                }
            }
    }

    @After
    fun tearDown() {
        MiniMedFeed.receiver = null
        DexcomFeed.receiver = null
        Omnipod5Feed.receiver = null
        Omnipod5App.standIn = null
        DexcomApp.standIn = null
        DexcomFeed.wanted.value = null
        listener.onListenerDisconnected()
    }

    private fun post(
        title: String,
        channel: String = "ch",
        ongoing: Boolean = false,
        summary: Boolean = false,
    ): Notification =
        Notification
            .Builder(context, channel)
            .setContentTitle(title)
            .setOngoing(ongoing)
            .setGroupSummary(summary)
            .build()

    @Suppress("DEPRECATION")
    private fun sbn(
        pkg: String,
        n: Notification,
    ) = StatusBarNotification(pkg, pkg, 1, null, 10_001, 1, 0, n, Process.myUserHandle(), 1_797_120_000_000)

    private fun posted(
        pkg: String,
        n: Notification,
    ) = heard { listener.onNotificationPosted(sbn(pkg, n)) }

    /** What the sources heard of [act]. */
    private fun heard(act: () -> Unit): List<String> {
        said.clear()
        act()
        shadowOf(AppNotifications.handler.looper).idle()
        return said.toList()
    }

    private val eu = MiniMedApp.known.first().id

    @Test
    fun `another app's post is nobody's`() {
        assertNull(AppFeeds.of(sbn("com.example.chat", post("137 mg/dL"))))
        assertEquals(emptyList<String>(), posted("com.example.chat", post("137 mg/dL", ongoing = true)))
    }

    @Test
    fun `an Omnipod 5 post reaches its reader, a group's summary doesn't`() {
        assertEquals(listOf("omnipod posted Occlusion"), posted(Omnipod5App.PACKAGE, post("Occlusion")))
        assertEquals(emptyList<String>(), posted(Omnipod5App.PACKAGE, post("", summary = true)))
    }

    /** The certificate is looked at before the reader is: a phone app with MiniMed's name and another signature. */
    @Test
    fun `a MiniMed not signed by Medtronic is refused, and its alerts are nothing`() {
        assertEquals(listOf("minimed refused"), posted(eu, post("137 mg/dL", ongoing = true)))
        assertEquals(emptyList<String>(), posted(eu, post("Low")))
    }

    /** Stelo and Dexcom Follow are never read; a Dexcom app with another signature is refused. */
    @Test
    fun `a Dexcom app's posts reach the Dexcom reader only when Dexcom signed it`() {
        assertEquals(listOf("dexcom refused"), posted(G7, post("120", ongoing = true)))
        assertEquals("Android's own group", emptyList<String>(), posted(G7, post("", summary = true)))
        assertEquals(emptyList<String>(), posted("com.dexcom.stelo", post("120", ongoing = true)))
        assertEquals(listOf("dexcom removed"), heard { listener.onNotificationRemoved(sbn(G7, post("120"))) })
    }

    /** Omnipod 5 beside a Dexcom: its app's words and pictures aren't loaded on the looper Omnipod 5's alarms use. */
    @Test
    fun `a Dexcom app's posts are left alone while nobody reads them`() {
        DexcomApp.standIn = context.packageName
        assertEquals(emptyList<String>(), posted(context.packageName, post("120", ongoing = true)))
        DexcomFeed.wanted.value = true
        assertEquals(listOf("dexcom posted"), posted(context.packageName, post("120", ongoing = true)))
    }

    /** The listener refuses such a package's every post, so the check must not end in *Checked with*. */
    @Test
    fun `the check of a Dexcom app fails on its signature`() {
        val words = DexcomWords(emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptyMap())

        fun failed(pkg: String) =
            DexcomSelfCheck(context).run(LoadedDexcom(pkg, 1, DexcomApps.QuickGlance, emptyMap(), words, emptyMap())).failed
        assertTrue("signature" in failed(context.packageName))
        DexcomApp.standIn = context.packageName
        assertFalse("signature" in failed(context.packageName))
    }

    @Test
    fun `Sukrara's own posts are Omnipod 5's only on the stand-in's channel, only in a debug build`() {
        val own = context.packageName
        assertEquals(emptyList<String>(), posted(own, post("x", Omnipod5App.FAKE_CHANNEL)))
        Omnipod5App.standIn = own
        assertEquals(listOf("omnipod posted x"), posted(own, post("x", Omnipod5App.FAKE_CHANNEL)))
        assertEquals(emptyList<String>(), posted(own, post("x", "alerts")))
    }

    @Test
    fun `what goes away`() {
        fun gone(
            pkg: String,
            n: Notification,
        ) = heard { listener.onNotificationRemoved(sbn(pkg, n)) }
        assertEquals(listOf("omnipod removed"), gone(Omnipod5App.PACKAGE, post("a")))
        assertEquals(listOf("minimed alert removed"), gone(eu, post("a")))
        assertEquals(listOf("minimed removed"), gone(eu, post("a", MiniMedVocabulary.STATUS_CHANNEL, ongoing = true)))
        assertEquals("another ongoing post of MiniMed's", emptyList<String>(), gone(eu, post("a", "other", ongoing = true)))
    }

    /** An alarm that went while the listener was unbound is over: each reader hears its own keys, after the posts. */
    @Test
    fun `at the connect, the posts showing now and then what shows`() {
        val shadow = shadowOf(listener)
        shadow.addActiveNotification(Omnipod5App.PACKAGE, 1, post("Occlusion"))
        shadow.addActiveNotification(eu, 2, post("Low"))
        shadow.addActiveNotification(eu, 3, post("137 mg/dL", MiniMedVocabulary.STATUS_CHANNEL, ongoing = true))
        shadow.addActiveNotification("com.example.chat", 4, post("hi"))
        val all = heard { listener.onListenerConnected() }
        // before any of them is handed: a number shown now may be old
        assertEquals("dexcom connected", all.first())
        assertEquals(setOf("omnipod posted Occlusion", "minimed refused"), all.drop(1).dropLast(3).toSet())
        assertEquals(setOf("minimed showing 1", "omnipod showing 1", "dexcom showing 0"), all.takeLast(3).toSet())
        assertTrue(AppNotifications.connected.value)
        // the Dexcom reader asks for its own again: the others don't hear theirs twice
        assertEquals(listOf("dexcom showing 0"), heard { AppNotifications.reread?.invoke(DexcomFeed) })
    }

    /** A new version of MiniMed Mobile is checked before it is trusted; Omnipod 5 loads its words by version. */
    @Test
    fun `an app updated while the listener is bound`() {
        fun updated(pkg: String) =
            heard {
                context.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REPLACED, Uri.parse("package:$pkg")))
                shadowOf(Looper.getMainLooper()).idle()
            }
        assertEquals("not bound yet", emptyList<String>(), updated(eu))
        heard { listener.onListenerConnected() }
        assertEquals(listOf("minimed updated"), updated(eu))
        assertEquals(emptyList<String>(), updated(Omnipod5App.PACKAGE))
        assertEquals(emptyList<String>(), updated("com.example.chat"))
        assertEquals(listOf("dexcom updated"), updated(G7))
    }

    private companion object {
        const val G7 = "com.dexcom.g7"
    }
}
