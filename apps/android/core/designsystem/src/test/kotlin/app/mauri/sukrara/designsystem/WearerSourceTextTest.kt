// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.designsystem.sharing.WearerSourceText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

/** The followed person's source status in words (#265): contracts/sources/status.json in English and Spanish, as the Mac. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WearerSourceTextTest {
    private val contract = Json.parseToJsonElement(Contracts.file("sources/status.json").readText()).jsonObject
    private val at = Instant.parse("2026-12-02T03:00:00Z")

    private fun res(lang: String): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val conf = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
        return context.createConfigurationContext(conf).resources
    }

    private fun text(
        o: JsonObject,
        key: String,
    ) = (o[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    @Test fun everyProblemStateHasItsSentence() {
        val states = contract.getValue("states").jsonObject.filterValues { (it as JsonObject)["fine"] == null }
        assertEquals(states.keys, WearerSourceText.STATES.keys)
        listOf("en", "es").forEach { lang ->
            val r = res(lang)
            states.forEach { (st, words) ->
                val got = WearerSourceText.state(r, WearerSource("libreLinkUp", st, at = at), null)
                assertEquals("$lang $st", text(words.jsonObject, lang), got)
            }
            val fine =
                text(
                    contract
                        .getValue("words")
                        .jsonObject
                        .getValue(lang)
                        .jsonObject,
                    "row_fine",
                )
            assertEquals(lang, fine, WearerSourceText.state(r, WearerSource("sensor", "live", at = at), null))
        }
    }

    @Test fun theSourcesNamesAndFrom() {
        listOf("en", "es").forEach { lang ->
            val r = res(lang)
            contract.getValue("sources").jsonObject.forEach { (src, words) ->
                val w = words.jsonObject.getValue(lang).jsonObject
                val kind = SourceKind.of(src)
                assertEquals("$lang $src", text(w, "name"), r.getString(WearerSourceText.name(kind)!!))
                assertEquals("$lang $src", text(w, "from"), r.getString(WearerSourceText.from(kind)))
            }
            val phone =
                text(
                    contract
                        .getValue("phone")
                        .jsonObject
                        .getValue(lang)
                        .jsonObject,
                    "from",
                )
            assertEquals(lang, phone, r.getString(WearerSourceText.from(null)))
            val words =
                contract
                    .getValue("words")
                    .jsonObject
                    .getValue(lang)
                    .jsonObject
            assertEquals(text(words, "row_source"), r.getString(R.string.ds_wearer_row_source))
            assertEquals(text(words, "row_sensor"), r.getString(R.string.ds_wearer_row_sensor))
        }
    }

    /** status.json `reasons` while the phone is connected: the title and the sentence, `{time}` as the app writes it. */
    @Test fun theReasonsWhileThePhoneIsHeard() {
        val heard =
            contract
                .getValue("reasons")
                .jsonArray
                .map { it.jsonObject }
                .filter { it.getValue("connected").jsonPrimitive.boolean }
        heard.forEach { c ->
            val source = WearerSource(text(c, "src")!!, text(c, "st")!!, until = text(c, "until")?.let { at }, at = at)
            listOf("en", "es").forEach { lang ->
                val want = c.getValue(lang).jsonObject
                val got = WearerSourceText.reason(res(lang), source, "{time}", text(c, "until"))
                assertEquals("${text(c, "name")} $lang", text(want, "title"), got.title)
                assertEquals("${text(c, "name")} $lang", text(want, "body"), got.body)
            }
        }
    }
}
