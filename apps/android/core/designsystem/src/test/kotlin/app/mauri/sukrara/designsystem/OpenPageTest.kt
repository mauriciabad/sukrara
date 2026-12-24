// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

/** A tap on a page the phone doesn't have or refuses opens the next best one or says so; it never ends the app (#315). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OpenPageTest {
    /** A phone that has no page `missing` and, as Android 17 with Health Connect's permissions page, refuses `refused`. */
    private class Phone(
        base: Context,
    ) : ContextWrapper(base) {
        val opened = mutableListOf<String?>()

        override fun startActivity(intent: Intent) {
            when (intent.action) {
                "missing" -> throw ActivityNotFoundException()
                "refused" -> throw SecurityException("requires android.permission.GRANT_RUNTIME_PERMISSIONS")
                else -> opened += intent.action
            }
        }
    }

    private val phone = Phone(ApplicationProvider.getApplicationContext())
    private val said get() = ShadowToast.getTextOfLatestToast()

    @Test
    fun `a refused page opens the next one`() {
        assertTrue(phone.openPage(Intent("refused"), Intent("missing"), Intent("there"), Intent("not needed")))
        assertEquals(listOf("there"), phone.opened)
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun `when none opens it says so`() {
        assertFalse(phone.openPage(Intent("refused"), Intent("missing")))
        assertEquals(phone.getString(R.string.ds_no_page), said)
    }

    @Test
    fun `a caller with words of its own says them`() {
        assertFalse(phone.opensOneOf(Intent("refused")))
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun `a picker the phone refuses says so`() {
        val picker =
            object : ActivityResultLauncher<String>() {
                override val contract: ActivityResultContract<String, *> = ActivityResultContracts.GetContent()

                override fun launch(
                    input: String,
                    options: ActivityOptionsCompat?,
                ) = throw SecurityException(input)

                override fun unregister() = Unit
            }
        assertFalse(picker.open(phone, "*/*"))
        assertEquals(phone.getString(R.string.ds_no_page), said)
    }

    /** Every other page goes through [openPage]: a bare `startActivity` is a crash on some phone. */
    @Test
    fun `nothing opens another app's page by itself`() {
        val apps = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        // Sukrara's own screens, always there; and what `:core:data` opens, guarded there (it has no design system)
        val own =
            setOf(
                "OpenPage.kt",
                "TagIntents.kt",
                "SensorSetupActivity.kt",
                "SensorTapActivity.kt",
                "Components.kt",
                "QuickTreatmentActivity.kt",
                "WidgetPresence.kt",
                "AlarmActivity.kt",
            )
        val bare =
            apps
                .walkTopDown()
                .onEnter { it.name !in setOf("build", "test", "debug", ".gradle") }
                .filter { it.extension == "kt" && "/src/main/" in it.path && it.name !in own }
                .filter { f -> f.readLines().any { "startActivity(" in it && !it.trimStart().startsWith("*") } }
                .map { it.name }
                .toList()
        assertEquals("use Context.openPage", emptyList<String>(), bare)
    }
}
