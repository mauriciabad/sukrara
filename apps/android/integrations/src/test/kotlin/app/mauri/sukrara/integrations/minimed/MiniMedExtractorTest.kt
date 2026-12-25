// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.app.Notification
import android.content.Context
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** MiniMed's notification is read from its own drawn layout: that works the same on the oldest Android as on 16 (#371). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class MiniMedExtractorTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun `the glucose is read from the custom layout, beside the title and the active insulin`() {
        val layout =
            RemoteViews(ctx.packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, "137")
            }
        val post =
            Notification
                .Builder(ctx, "STATUS_CHANNEL_ID_TEST")
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle("↑ 137 mg/dL")
                .setContentText("Insulin on board 1.250 U")
                .setOngoing(true)
                .setCustomBigContentView(layout)
                .build()
        val words =
            LoadedVocabulary(
                pkg = "test",
                versionCode = 1,
                ids = mapOf("sg_value" to android.R.id.text1),
                words = MiniMedVocabulary(emptySet(), emptySet(), emptyMap(), emptyMap(), emptyMap(), emptyMap()),
                masks = emptyMap(),
                translated = emptyList(),
                layout = true,
            )
        val read = MiniMedExtractor.snapshot(ctx, post, ongoing = true, postTime = Instant.EPOCH, v = words)
        assertEquals("137", read.views?.get("sg_value")?.text)
        assertEquals("↑ 137 mg/dL", read.title)
        assertEquals("Insulin on board 1.250 U", read.text)
        assertEquals("STATUS_CHANNEL_ID_TEST", read.channel)
    }
}
