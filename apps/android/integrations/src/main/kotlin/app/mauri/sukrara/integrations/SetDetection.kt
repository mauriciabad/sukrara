// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.medtrum.EasyViewState
import app.mauri.sukrara.integrations.minimed.CareLinkRefill
import app.mauri.sukrara.integrations.minimed.CareLinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Only direct observations from the wearer's active source. PumpState.parts also has imports, kin
 * and Nightscout's own Site Change documents, which must never create another treatment.
 */
internal class SetDetection(
    private val clock: Clock,
    settings: SettingsRepository,
    wearer: Flow<Boolean>,
    pump: Flow<PumpState>,
    private val own: Flow<String?>,
    private val careLink: StateStore<CareLinkState>,
    private val easyView: StateStore<EasyViewState>,
    private val cameAt: suspend () -> Long,
    private val check: suspend (CareLinkState) -> Long?,
    private val log: suspend (signal: Long, filled: Long, set: MySet) -> Unit,
) {
    private val writing = Mutex()

    /** Wait for an in-flight write before the previous person's history is cleared. */
    suspend fun settle() = writing.withLock { }

    private val single =
        combine(settings.flow(MySetsSetting.AutoSet), MySetsSetting.flow(settings)) { enabled, config ->
            config.sets.singleOrNull()?.takeIf { enabled }
        }.distinctUntilChanged()

    private val source =
        combine(wearer, pump.map { it.source?.id }.distinctUntilChanged()) { mine, id ->
            id.takeIf { mine }
        }.distinctUntilChanged()

    fun start(scope: CoroutineScope) {
        scope.keep("CareLink set change") {
            // Stop the pending request on a change of person, switch, source or possible set.
            combine(single, own, source, ::Triple).distinctUntilChanged().collectLatest { (set, account, id) ->
                careLink.data.collect { state ->
                    val allowed = account != null && !state.confirm && state.held == CareLinkState.whose(account, null)
                    // The hub and the account load independently at startup. An absent source cannot
                    // confirm an event. Wait for it before discarding a check reserved yesterday.
                    if (set == null || (account != null && id != null)) {
                        inspect(state, set?.takeIf { allowed && id == CareLinkPumpMap.INFO.id && MySetsSetting.miniMed(it) })
                    }
                }
            }
        }
        scope.keep("EasyView patch activation") {
            easyView.data.map { it.pump to it.activated }.distinctUntilChanged().collect { (pump, at) ->
                if (at == null || pump == null || clock.now().epochSecond - at !in 0..CareLinkRefill.FRESH_S) return@collect
                // Consume before writing, even when off. Changing the switch must never replay an old patch.
                easyView.update { if (it.pump == pump && it.activated == at) it.copy(activated = null) else it }
                writing.withLock {
                    val set = single.first() ?: return@withLock
                    if (set.id == EasyViewPumpMap.PATCH_TYPE && source.first() == pump &&
                        easyView.data.first().pump == pump && at * 1000 > cameAt()
                    ) {
                        log(at, at, set)
                    }
                }
            }
        }
    }

    private suspend fun inspect(state: CareLinkState, set: MySet?) {
        val event = state.refill
        val type = event.type ?: return
        val now = clock.now().epochSecond
        val age = now - event.at
        if (set == null || age !in 0..CareLinkRefill.MAX_AGE_S || event.at * 1000 <= cameAt() ||
            (type.isNotEmpty() && type != set.id)
        ) {
            save(state, event.copy(type = null))
            return
        }
        if (type.isEmpty()) {
            save(state, event.copy(type = set.id.takeIf { age <= CareLinkRefill.FRESH_S }))
            return
        }
        val slot = event.slot(now) ?: return
        if (state.blank || now - event.last !in 0..CareLinkRefill.FRESH_S) return
        // Reserve this slot before asking. Polling, restarts and failures must not make a request loop.
        val reserved = event.copy(attempts = slot + 1)
        save(state, reserved)
        if (!current(state.held, reserved)) return
        val filled = check(state) ?: return
        writing.withLock {
            val clocks = careLink.data.first().clocks
            if (filled * 1000 <= cameAt() || clocks.doubtUntilS >= minOf(filled, event.at) || clocks.late != null ||
                clocks.anchors.lastOrNull()?.offsetS !=
                state.clocks.anchors
                    .lastOrNull()
                    ?.offsetS ||
                !current(state.held, reserved) || single.first() != set
            ) {
                return@withLock
            }
            log(event.at, filled, set)
            save(state, reserved.copy(type = null))
        }
    }

    private suspend fun current(held: String, event: CareLinkRefill): Boolean {
        val account = own.first() ?: return false
        val current = careLink.data.first()
        return !current.confirm && current.held == held && held == CareLinkState.whose(account, null) &&
            current.refill.at == event.at && current.refill.type == event.type &&
            source.first() == CareLinkPumpMap.INFO.id && single.first()?.id == event.type &&
            event.at * 1000 > cameAt() && clock.now().epochSecond - event.at in 0..CareLinkRefill.MAX_AGE_S
    }

    private suspend fun save(state: CareLinkState, event: CareLinkRefill) {
        careLink.update { latest ->
            if (latest.held == state.held && latest.refill.at == event.at) {
                latest.copy(refill = latest.refill.copy(type = event.type, attempts = event.attempts))
            } else {
                latest
            }
        }
    }
}
