// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.assistants.OddAmount
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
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

    private fun shared(
        group: String,
        id: String,
        language: String,
    ): String {
        val words =
            texts
                .getValue(group)
                .jsonObject
                .getValue(id)
                .jsonObject
        return words
            .getValue(language)
            .jsonPrimitive.content
            .replace("{words}", "18")
    }

    @Test fun everyTextIsTheSharedOne() {
        for (language in listOf("en", "es")) {
            val res = res(language)
            for (why in Why.entries) assertEquals(shared("why", why.id, language), res.getString(whyText(why), "18"))
            for (odd in OddAmount.entries) assertEquals(shared("odd", odd.id, language), res.getString(oddText(odd)))
        }
        assertEquals(Why.entries.map { it.id }.toSet(), texts.getValue("why").jsonObject.keys)
        assertEquals(OddAmount.entries.map { it.id }.toSet(), texts.getValue("odd").jsonObject.keys)
    }
}
