// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.lockedboot

import app.mauri.sukrara.core.data.LockedStorageException
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.monitor.NotificationInputs
import app.mauri.sukrara.monitor.notificationInputsOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #280: after a phone restart the glucose notification became the Live Update chip with *Status bar text* chosen, until
 * the app was force-stopped. The lock-screen settings (`lock.*`) are credential-encrypted: read before the first
 * unlock they throw, and the inputs fell back to the defaults (the chip) for the rest of the process.
 */
class NotificationInputsTest {
    /** Settings whose `lock` store can't be read until [unlocked] (as on the phone before the first unlock). */
    private class LockedUntilUnlock(
        val unlocked: MutableStateFlow<Boolean>,
    ) : SettingsRepository {
        private val own = InMemorySettingsRepository()

        override fun <T> flow(spec: SettingSpec<T>): Flow<T> =
            if ((spec as? Setting<*>)?.store == "lock") {
                unlocked.flatMapLatest { open -> if (open) own.flow(spec) else flow { throw LockedStorageException("lock") } }
            } else {
                own.flow(spec)
            }

        override suspend fun <T> set(
            spec: SettingSpec<T>,
            value: T,
        ) = own.set(spec, value)

        override suspend fun <T> update(
            spec: SettingSpec<T>,
            transform: (T) -> T,
        ) = own.update(spec, transform)
    }

    @Test fun `a locked store before the first unlock never turns the chip on, and the inputs follow the unlock`() =
        runTest {
            val unlocked = MutableStateFlow(false)
            val settings = LockedUntilUnlock(unlocked)
            NotificationStyleSettings.set(settings, NotificationStyle.Text)
            settings.set(SurfaceSettings.LockWidget, true)
            settings.set(SurfaceSettings.LockHideNotification, true)
            val seen = mutableListOf<NotificationInputs>()
            val job =
                notificationInputsOf(settings, flowOf(emptyList()), flowOf(GraphConfig()), flowOf(null), flowOf(emptyList())) {}
                    .onEach { seen += it }
                    .launchIn(backgroundScope)
            runCurrent()
            assertTrue("inputs while locked", seen.isNotEmpty())
            assertTrue("never the chip: the person chose the status bar text", seen.none { it.chip })
            assertTrue(seen.last().rootValue)
            assertFalse(seen.last().lockHide)
            // the unlock: the lock-screen settings are read (and the choice stays)
            unlocked.value = true
            advanceTimeBy(60_000)
            runCurrent()
            assertTrue("lockHide read after the unlock", seen.last().lockHide)
            assertTrue(seen.last().rootValue)
            assertEquals(0, seen.count { it.chip })
            job.cancel()
        }

    /** #345: the chip stays until it is known what shows, and also when that can't be read. */
    @Test fun `what the chip does beside other apps comes with the inputs`() =
        runTest {
            val beside = MutableStateFlow<ChipBeside?>(null)
            val seen = mutableListOf<ChipBeside>()
            notificationInputsOf(
                InMemorySettingsRepository(),
                flowOf(emptyList()),
                flowOf(GraphConfig()),
                flowOf(null),
                flowOf(emptyList()),
                beside = beside.filterNotNull(),
            ) {}
                .onEach { seen += it.beside }
                .launchIn(backgroundScope)
            runCurrent()
            assertEquals(listOf(ChipBeside.ALONE), seen.distinct())
            beside.value = ChipBeside.HIDES
            runCurrent()
            assertEquals(ChipBeside.HIDES, seen.last())
            beside.value = ChipBeside.ALONE
            runCurrent()
            assertEquals(ChipBeside.ALONE, seen.last())
        }
}
