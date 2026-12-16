// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.Guide
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** Settings › What the symbols mean says THE guide's words (contracts/guide/guide.json `en` / `es`): its title and every sentence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuideStringsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val guide by lazy { Json.parseToJsonElement(Contracts.file("guide/guide.json").readText()).jsonObject }

    private fun context(tag: String): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })

    @Test
    fun everySentenceIsTheContracts() {
        for (lang in listOf("en", "es")) {
            val res = context(lang).resources
            assertEquals("title $lang", guide["title"]!!.jsonObject[lang]!!.jsonPrimitive.content, res.getString(R.string.st_guide_title))
            for (s in guide["sections"]!!.jsonArray.map { it.jsonObject }) {
                val id = s["id"]!!.jsonPrimitive.content
                assertEquals("section $id $lang", s[lang]!!.jsonPrimitive.content, res.getString(sectionTitle(id)))
                for (o in s["items"]!!.jsonArray.map { it.jsonObject }) {
                    val item = o["id"]!!.jsonPrimitive.content
                    assertEquals("$item $lang", o[lang]!!.jsonPrimitive.content, res.getString(itemText(item)))
                }
            }
        }
    }

    /** Every item the screen can show has its sentence (the renderer's list is guide.json's: GuideContractTest). */
    @Test
    fun everyItemHasASentence() {
        Guide.ITEMS.forEach { itemText(it.id) }
    }
}
