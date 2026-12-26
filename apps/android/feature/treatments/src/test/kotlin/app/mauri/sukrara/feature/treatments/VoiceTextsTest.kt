// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.OddAmount
import app.mauri.sukrara.core.model.assistants.SaidTreatment
import app.mauri.sukrara.core.model.assistants.Unclear
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** What the microphone says about a sentence is what every app says: contracts/assistants/sentences/texts.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestTreatmentsApp::class)
class VoiceTextsTest {
    private val texts = Json.parseToJsonElement(Contracts.file("assistants/sentences/texts.json").readText()).jsonObject

    private fun res(language: String): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        return context.createConfigurationContext(config).resources
    }

    /** A shared text, its places filled: the words, and the examples in the [heard] language. */
    private fun shared(
        group: String,
        id: String,
        language: String,
        heard: VoiceLanguage = VoiceLanguage.Catalan,
    ): String {
        fun text(
            group: String,
            id: String,
            language: String,
        ) = texts
            .getValue(group)
            .jsonObject
            .getValue(id)
            .jsonObject
            .getValue(language)
            .jsonPrimitive.content
        return text(group, id, language)
            .replace("{words}", "18")
            .replace("{sentence}", text("examples", "sentence", heard.id))
            .replace("{amount}", "18u")
            .replace("{kind}", text("kinds", "rapid", language))
            .replace("{other}", text("kinds", "long", language))
    }

    @Test fun everyTextIsTheSharedOne() {
        val dose = SaidTreatment(TreatmentKind.RapidInsulin, 18.0)
        val kinds = mapOf(TreatmentKind.RapidInsulin to "rapid", TreatmentKind.LongInsulin to "long", TreatmentKind.Carbs to "carbs")
        for (language in listOf("en", "es")) {
            val res = res(language)
            for (heard in VoiceLanguage.entries) {
                for (why in Why.entries) assertEquals(shared("why", why.id, language, heard), whyText(res, Unclear(why, "18"), heard))
            }
            for (odd in OddAmount.entries) assertEquals(shared("odd", odd.id, language), oddText(res, dose, odd))
            // every kind by its own name
            for ((kind, id) in kinds) {
                val text = oddText(res, SaidTreatment(kind, 18.0), OddAmount.Far)
                assertTrue(text, shared("kinds", id, language) in text)
            }
        }
        assertEquals(Why.entries.map { it.id }.toSet(), texts.getValue("why").jsonObject.keys)
        assertEquals(OddAmount.entries.map { it.id }.toSet(), texts.getValue("odd").jsonObject.keys)
        assertEquals(kinds.values.toSet(), texts.getValue("kinds").jsonObject.keys)
    }

    /**
     * What may end a sentence in contracts/assistants/sentences is an order to save ([SaveOrder]) or a *gracias*: a new wording has to be
     * one of them here, or the form would say nothing to somebody who thinks it was saved.
     */
    @Test fun everyOrderToSaveThatIsUnderstoodIsAnswered() {
        val others =
            setOf(
                "por favor",
                "porfa",
                "gracias",
                "vale",
                "ya está",
                "y ya está",
                "si us plau",
                "sisplau",
                "gràcies",
                "val",
                "ja està",
                "i ja està",
                "please",
                "thanks",
                "thank you",
                "that's it",
            )
        for (language in VoiceLanguage.entries) {
            val words = Json.parseToJsonElement(Contracts.file("assistants/sentences/${language.id}.json").readText()).jsonObject
            val closing =
                words
                    .getValue("places")
                    .jsonObject
                    .getValue("closing")
                    .jsonPrimitive.content
                    .split("|")
                    .map { it.trim() }
            val orders = closing.filter { SaveOrder.ends("4 $it") }
            assertTrue(language.id, orders.size >= 4)
            assertEquals(language.id, closing.toSet() - orders.toSet(), closing.toSet().intersect(others))
            for (order in orders) assertTrue(order, SaveOrder.isAll(order))
        }
    }
}
