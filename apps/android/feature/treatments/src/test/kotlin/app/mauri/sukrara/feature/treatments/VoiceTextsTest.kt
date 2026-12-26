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
            .replace("{carbs}", text("examples", "carbs", heard.id))
            .replace("{amount}", "18u")
            .replace("{kind}", text("kinds", "rapid", language))
            .replace("{other}", text("kinds", "long", language))
    }

    @Test fun everyTextIsTheSharedOne() {
        val dose = SaidTreatment(TreatmentKind.RapidInsulin, 18.0)
        for (language in listOf("en", "es")) {
            val res = res(language)
            for (heard in VoiceLanguage.entries) {
                for (why in Why.entries) assertEquals(shared("why", why.id, language, heard), whyText(res, Unclear(why, "18"), heard))
            }
            assertEquals(shared("odd", "other_insulin", language), oddText(res, dose, OddAmount.OtherInsulin))
            assertTrue(oddText(res, dose, OddAmount.Far).endsWith(shared("odd", "far", language)))
        }
        assertEquals(Why.entries.map { it.id }.toSet(), texts.getValue("why").jsonObject.keys)
        assertEquals(OddAmount.entries.map { it.id }.toSet(), texts.getValue("odd").jsonObject.keys)
    }
}
