// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.integrations.garmin.GarminLink
import app.mauri.sukrara.integrations.garmin.Payloads
import app.mauri.sukrara.integrations.garmin.WatchProfile
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import app.mauri.sukrara.integrations.localserver.LocalHttpServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant

/** *Other watch faces* on the Pebble page. */
data class PebblePluginState(
    /** The person allowed the plugin on this phone, and hasn't ended it. */
    val connected: Boolean = false,
    /** The plugin's settings page asks to be allowed: the key it made, until the person answers. */
    val asks: String? = null,
    /** When it last read, since Sukrara started. */
    val read: Instant? = null,
    /** Another app has its port. */
    val portBusy: Boolean = false,
)

/**
 * What Sukrara's plugin in the Pebble app reads (docs/68 "The plugin's source"): the glucose for other makers' faces, on this
 * phone's loopback. The port is open only while the person has allowed it and the Pebble link is on, and answers only the key
 * the person allowed, which the plugin's settings page made and handed over in a link ([key]). It gets the few parts of the
 * face's payload it needs ([KEYS]), never the treatments, the sensor or the pump.
 *
 * The key is a credential, not a setting: it stays in [secrets] on this phone, in no settings file, in no log.
 */
class PebblePlugin(
    private val settings: SettingsRepository,
    private val payloads: () -> Flow<Payloads>,
    private val secrets: SecureStore,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    port: Int = PORT,
) {
    private val _state = MutableStateFlow(PebblePluginState())
    val state: StateFlow<PebblePluginState> = _state.asStateFlow()

    @Volatile private var key: String? = null

    @Volatile private var current: Payloads? = null

    @Volatile private var scope: CoroutineScope? = null
    private val server = LocalHttpServer(port, ::answer, posts = setOf(END))

    /** The port it listens on now (tests bind port 0). */
    internal val boundPort get() = server.boundPort

    fun start(scope: CoroutineScope) {
        this.scope = scope
        scope.keep("pebble plugin") {
            // one that can't be read any more can't be compared either: the person connects again, which writes a new one
            key = key ?: withContext(io) {
                try {
                    secrets.read(SECRET)?.decodeToString()
                } catch (_: SecretUnreadableException) {
                    null
                }
            }
            _state.update { it.copy(connected = key != null) }
            combine(settings.flow(PebbleSettings.On), _state.map { it.connected }) { on, c -> on && c }
                .distinctUntilChanged()
                .collectLatest { open ->
                    withContext(io) {
                        if (!open) server.stop()
                        _state.update { it.copy(portBusy = open && !server.bind()) }
                    }
                    current = null
                    if (open) payloads().collect { current = it }
                }
        }
    }

    /** The plugin's settings page opened [link]; true = the person is asked on the Pebble page ([PebblePluginState.asks]). */
    fun ask(link: String): Boolean {
        val asked = key(link) ?: return false
        // the same link again, once it is allowed
        if (asked != key) _state.update { it.copy(asks = asked) }
        return true
    }

    /** The person's answer to [ask]. Allowed, it takes the place of an earlier key, and the Pebble link is on. */
    suspend fun answer(allow: Boolean) {
        val asked = _state.value.asks ?: return
        if (allow) {
            withContext(io) { secrets.write(SECRET, asked.encodeToByteArray()) }
            key = asked
            settings.set(PebbleSettings.On, true)
        }
        _state.update { it.copy(asks = null, connected = key != null, read = if (allow) null else it.read) }
    }

    suspend fun disconnect() {
        key = null
        withContext(io) { secrets.delete(SECRET) }
        _state.update { it.copy(connected = false, read = null) }
    }

    internal fun answer(req: HttpRequest): HttpAnswer {
        val allowed = key?.let { "Bearer $it".encodeToByteArray() } ?: return REFUSED
        if (!MessageDigest.isEqual(allowed, req.headers["authorization"].orEmpty().encodeToByteArray())) return REFUSED
        return when {
            req.method == "POST" && req.path == END -> {
                key = null
                scope?.launch { disconnect() }
                HttpAnswer("200 OK", "{}")
            }

            req.method != "POST" && req.path == PATH -> {
                val p = current?.get(WatchProfile.Face) ?: return HttpAnswer("503 Service Unavailable", "{}")
                _state.update { it.copy(read = clock.now()) }
                val out = p.filterKeys { it in KEYS } + ("sent" to clock.now().epochSecond.toInt())
                HttpAnswer("200 OK", GarminLink.json(out).toString())
            }

            else -> {
                HttpAnswer.NOT_FOUND
            }
        }
    }

    companion object {
        // contracts/watchface/payload/pebble.json `source` (PebblePluginTest holds them to it)
        const val PORT = 17583
        const val PATH = "sukrara/plugin"
        const val END = "sukrara/plugin/end"
        val KEYS = setOf("v", "p", "sent", "unit", "bands", "g", "hist")

        /** The key's name in the phone's secure store. */
        const val SECRET = "pebble.plugin"
        private val REFUSED = HttpAnswer("401 Unauthorized", "{}")
        private val LINK = Regex("https://sukrara\\.mauri\\.app(?:/es)?/pebble/connect/?#([0-9a-f]{32})")

        /** The key in the link that the plugin's settings page opens; null = not such a link. */
        fun key(link: String): String? = LINK.matchEntire(link)?.groupValues?.get(1)
    }
}
