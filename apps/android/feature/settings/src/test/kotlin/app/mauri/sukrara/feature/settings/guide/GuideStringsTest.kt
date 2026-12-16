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
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings › What the symbols mean says THE guide's words (contracts/guide/guide.json `en` / `es`): its title, summary, first line and tip (home's too), every sentence and name. */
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
            for ((key, text) in mapOf(
                "title" to DsR.string.ds_guide_title,
                "summary" to R.string.st_guide_summary,
                "intro" to R.string.st_guide_intro,
                "tip" to DsR.string.ds_guide_tip,
            )) {
                assertEquals("$key $lang", guide[key]!!.jsonObject[lang]!!.jsonPrimitive.content, res.getString(text))
            }
            for (s in guide["sections"]!!.jsonArray.map { it.jsonObject }) {
                val id = s["id"]!!.jsonPrimitive.content
                assertEquals("section $id $lang", s[lang]!!.jsonPrimitive.content, res.getString(sectionTitle(id)))
                for (o in s["items"]!!.jsonArray.map { it.jsonObject }) {
                    val item = o["id"]!!.jsonPrimitive.content
                    assertEquals("$item $lang", o[lang]?.jsonPrimitive?.content, itemText(res, item))
                    val name = o["name"]?.jsonObject ?: continue
                    assertEquals("$item's name $lang", name[lang]!!.jsonPrimitive.content, itemName(res, item))
                }
            }
        }
    }

    /** Every symbol has its name and every other item its sentence (the renderer's list is guide.json's: GuideContractTest). */
    @Test
    fun everyItemHasItsWords() {
        for (item in Guide.ITEMS) {
            if (item.part.symbol) itemName(app.resources, item.id) else assertNotNull(item.id, itemText(app.resources, item.id))
        }
    }
}
