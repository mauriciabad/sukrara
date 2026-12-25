// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.share.follower.FollowerStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What this PC keeps sealed is damaged: the process goes on, says so, and signing in or following again always works. */
class SecretsTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    /** Its own file, or the key that opens it: spoilt, cut short or empty. */
    private enum class Harm(val key: Boolean, val left: Int) {
        Secret(false, 60),
        SecretCut(false, 5),
        SecretEmpty(false, 0),
        Key(true, 32),
        KeyCut(true, 7),
        KeyEmpty(true, 0),
    }

    private fun harm(
        name: String,
        how: Harm,
    ) {
        val file = if (how.key) File(dir, "keys/sukrara.$name.key") else File(dir, "files/secure/$name.bin")
        assertTrue("$file", file.exists())
        // the format's own byte stays: only what is sealed is wrong
        file.writeBytes(ByteArray(how.left) { if (it == 0) 1 else 0x5a })
    }

    private fun LogicProcess.sources() = got.mapNotNull { it.m as? Sources }.last()

    private fun LogicProcess.account() = sources().list.first { it.kind == "libreLinkUp" }

    private fun LogicProcess.signIn() = ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") }

    private fun LogicProcess.quits() {
        assertNull(ask { Quit(it) })
        ended(5)
    }

    @Test fun libreLinkUpsPassword() =
        FakeLibreLinkUp().use { server ->
            LogicProcess(dir, "--llu", server.url).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertNull(p.signIn())
                p.shows(120)
                p.quits()
            }
            for (how in Harm.entries) {
                harm(LluAccount.NAME, how)
                LogicProcess(dir, "--llu", server.url).use { p ->
                    p.ready()
                    assertEquals("$how", "lost", p.account().trouble)
                    assertNull("$how: another account's kept as somebody else's", p.sources().kept.firstOrNull())
                    // one that is called off changes nothing, and the next one works
                    server.slow = 1_500
                    p.send(SignIn(700, "libreLinkUp", "made-up@example.com", "right"))
                    Thread.sleep(300)
                    assertNull("$how", p.ask { CancelSignIn(it, "libreLinkUp") })
                    server.slow = 0
                    assertEquals("$how", "lost", p.account().trouble)
                    assertNull("$how", p.signIn())
                    assertNull("$how", p.account().trouble)
                    assertEquals("made-up@example.com", p.account().account)
                    p.shows(120)
                    p.quits()
                }
                // and it is kept
                LogicProcess(dir, "--llu", server.url).use { p ->
                    p.ready()
                    assertEquals("$how", "made-up@example.com", p.account().account)
                    assertNull("$how", p.account().trouble)
                    p.quits()
                }
            }
        }

    @Test fun theKeysOfAFollow() =
        LocalRelay().use { relay ->
            Wearer("Ana", relay).use { ana ->
                ana.reads(143)

                fun LogicProcess.follows() {
                    assertNull(ask(60) { Invite(it, ana.invite()) })
                    assertNull(ask { Join(it, "A PC", same = true, history = history) })
                    ana.allow()
                    await("following", 60) { it is Link && it.state == "following" }
                    shows(143)
                    quits()
                }
                LogicProcess(dir, "--relay", relay.url).use { p ->
                    p.ready()
                    p.follows()
                }
                for (how in listOf(Harm.Secret, Harm.KeyCut)) {
                    harm(FollowerStore.NAME, how)
                    LogicProcess(dir, "--relay", relay.url).use { p ->
                        p.ready()
                        val link = p.got.mapNotNull { it.m as? Link }.last()
                        assertEquals("$how", "broken" to true, link.state to link.keysUnreadable)
                        assertNull("$how", p.ask { LeaveThem(it, keep = true) })
                        ana.reads(143)
                        p.follows()
                    }
                }
            }
        }
}
