// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

/** MiniMed's channels → the source's state over contracts/sources/minimed/health.json (docs/51 "States and exits"). */
class MiniMedHealthTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/minimed/health.json").readText()).jsonObject

    private fun JsonElement?.str() = this?.takeIf { it != JsonNull }?.jsonPrimitive?.content

    private val posts = MiniMedState.entries.associateBy { it.name.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase() }

    private fun online(id: String?): OnlineHealth? = id?.let { s -> OnlineHealth.entries.single { MiniMedHealth.careLinkSt(it) == s } }

    @Test
    fun `the channel's states and their st are the contract's`() {
        assertEquals(doc.getValue("channelStates").jsonArray.map { it.str() }, MiniMedChannelState.entries.map { it.id })
        val st = doc.getValue("st").jsonObject
        for (s in MiniMedChannelState.entries) assertEquals(s.id, st.getValue(s.id).str(), s.st)
        for (h in OnlineHealth.entries) st[MiniMedHealth.careLinkSt(h)]?.let { assertEquals(h.name, it.str(), MiniMedHealth.careLinkSt(h)) }
        assertEquals(Duration.ofSeconds(doc.getValue("notPosting_s").jsonPrimitive.long), MiniMedHealth.NOT_POSTING)
        assertEquals(Duration.ofSeconds(doc.getValue("warmUpNotPosting_s").jsonPrimitive.long), MiniMedHealth.WARM_UP_NOT_POSTING)
    }

    @Test
    fun `the notification channel's state from what the phone knows`() {
        for (c in doc.getValue("notification").jsonArray.map { it.jsonObject }) {
            val f = c.getValue("facts").jsonObject
            val facts =
                MiniMedFacts(
                    access = f.getValue("access").jsonPrimitive.boolean,
                    installed = f.getValue("installed").jsonPrimitive.boolean,
                    check = AppCheck.entries.single { it.id == f["check"].str() },
                    removed = f.getValue("removed").jsonPrimitive.boolean,
                    lastPostAge = f["lastPostAge_s"].str()?.let { Duration.ofSeconds(it.toLong()) },
                    lastPost = f["lastPost"].str()?.let(posts::getValue),
                    refusedInARow = f.getValue("refusedInARow").jsonPrimitive.int,
                    messageKind = MiniMedMessageKind.of(f["messageKind"].str()),
                )
            assertEquals(c["name"].str(), c["state"].str(), MiniMedHealth.channel(facts).id)
        }
    }

    @Test
    fun `both channels combined`() {
        for (c in doc.getValue("combine").jsonArray.map { it.jsonObject }) {
            val name = c["name"].str()
            val n = MiniMedChannelState.of(c["notification"].str())
            val h = MiniMedHealth.combine(n, online(c["careLink"].str()))
            assertEquals(name, c["path"].str(), h.path.name.replaceFirstChar(Char::lowercase))
            val state = h.notification?.id ?: h.careLink?.let(MiniMedHealth::careLinkSt)
            assertEquals(name, c["state"].str(), state)
            val quiet = h.quietNotification?.id ?: h.quietCareLink?.let(MiniMedHealth::careLinkSt)
            assertEquals(name, c["quiet"].str(), quiet)
            assertEquals(name, c["st"].str(), h.st)
        }
    }
}
