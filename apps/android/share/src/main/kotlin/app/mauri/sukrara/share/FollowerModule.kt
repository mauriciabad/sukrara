// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.LeaveOutbox
import app.mauri.sukrara.share.ble.NearbyTransportFactory
import app.mauri.sukrara.share.crypto.SdkNostrCrypto
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerNotice
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.LeaveSender
import app.mauri.sukrara.share.follower.PumpAttach
import app.mauri.sukrara.share.follower.RelayTransportFactory
import app.mauri.sukrara.share.follower.WearerSettingsCache
import app.mauri.sukrara.share.transport.NetworkWatch
import app.mauri.sukrara.share.transport.OkHttpWebSockets
import app.mauri.sukrara.share.transport.RelayAccess
import app.mauri.sukrara.share.transport.RelayPool
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

/**
 * The follower role's sharing graph (composed by `AppGraph`). Nothing is built until first use; the engine connects
 * only while the monitoring service hosts it as the follower's reading source. [notices] = the notification for what
 * the wearer said (invite used, declined, access removed). It takes only the storage it uses: the follower record's
 * [secure] store, every stored reading and treatment (the wearer's, written and wiped by the engine), and a plain
 * copy of the wearer's settings ([wearerSettings]; a damaged copy reads as none: the record has the same settings).
 */
class FollowerModule(
    /** The network came back: the relays and a waiting `leave` go on at once. */
    private val network: NetworkWatch,
    /** Bluetooth to a wearer nearby (a desktop without it: [NearbyTransportFactory] is null). */
    private val nearby: NearbyTransportFactory?,
    private val secure: SecureStore,
    private val http: OkHttpClient,
    private val readings: ReadingsRepository,
    private val treatments: TreatmentsRepository,
    private val wearerSettings: StateStore<WearerSettingsCache>,
    private val hub: GlucoseHub,
    private val clock: Clock,
    private val dispatchers: DispatcherProvider,
    private val notices: (FollowerNotice, Profile?) -> Unit,
    /** Where the relay connections go (the app's `LaunchPlan`; release: the relays the wearer names). */
    private val relayAccess: RelayAccess = RelayAccess.Public,
    /** The `leave` messages still on their way (a plain store: nothing in them is secret). */
    private val leaveOutbox: StateStore<LeaveOutbox>? = null,
    /** The process scope: a `leave` keeps going after the follow (and the page) are gone. */
    private val scope: CoroutineScope? = null,
    /** Asks the system to run [LeaveSender.flush] once a network is up, also with the app closed (WorkManager). */
    private val scheduleLeaves: () -> Unit = {},
    /** This phone's pump hub: the wearer's pump attaches while followed ([PumpAttach]), [forgetPump] empties its stores. */
    private val pumpHub: PumpAttach = PumpAttach.None,
    private val forgetPump: suspend () -> Unit = {},
    /** THE wake-ups: a link that went quiet in the phone's sleep is looked at. */
    private val wakes: Wakes,
    /** The wearer has no pump: the followed one leaves the hub. */
    private val pumpGone: suspend () -> Unit = {},
) {
    private val crypto by lazy { SdkNostrCrypto() }

    private val relays by lazy {
        RelayTransportFactory { urls, auth ->
            RelayPool(
                urls,
                auth,
                crypto,
                OkHttpWebSockets(http),
                dispatchers.io,
                { clock.now().epochSecond },
                access = relayAccess,
            )
        }
    }

    /** Carries *Stop following*'s `leave` to the wearer until two relays keep it (PROTOCOL-v2 "Leave"). */
    val leaves: LeaveSender? by lazy {
        val store = leaveOutbox ?: return@lazy null
        val scope = scope ?: return@lazy null
        LeaveSender(store, relays, crypto, clock, scope, network, relayAccess::connectTo, scheduleLeaves)
    }

    val engine: FollowerEngine by lazy {
        FollowerEngine(
            crypto = crypto,
            store = FollowerStore(secure, crypto),
            transports = relays,
            readingsRepo = readings,
            treatments = treatments,
            clock = clock,
            dispatcher = dispatchers.default,
            setLink = hub::setLink,
            onNotice = notices,
            nearbyTransports = nearby,
            settingsCache = wearerSettings,
            network = network,
            leaves = leaves,
            pumpHub = pumpHub,
            forgetPump = forgetPump,
            wakes = wakes,
            pumpGone = pumpGone,
        )
    }
}
