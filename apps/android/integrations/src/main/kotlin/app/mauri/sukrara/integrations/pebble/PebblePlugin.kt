// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Activity
import android.content.Intent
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
import kotlinx.coroutines.delay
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
import java.util.concurrent.ConcurrentHashMap

/** *Other watch faces* on the Pebble page. */
data class PebblePluginState(
    /** The person allowed the plugin on this phone, and hasn't ended it. */
    val connected: Boolean = false,
    /** The plugin's settings page asks to be allowed: the key it made, until the person answers or [PebblePlugin.ASK_MS] pass. */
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

    /** The keys the person said no to, since Sukrara started. */
    private val refused = ConcurrentHashMap.newKeySet<String>()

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

    /**
     * [link] was opened by the app [from] ([openedBy]); true = it is the plugin's, so the Pebble page opens. The person is asked
     * there ([PebblePluginState.asks]) only when a Pebble app opened it: a web page or another app gets no question. Another
     * maker's page inside the Pebble app could still open one with a key of its own, so the question shows the key's [number],
     * which the plugin's own page shows too. A link is asked about once: not again after a no, nor once it is allowed.
     */
    fun ask(
        link: String,
        from: String?,
    ): Boolean {
        val asked = key(link) ?: return false
        if (asked == key || asked in refused || PebblePhoneApp.entries.none { it.pkg == from }) return true
        _state.update { it.copy(asks = asked) }
        scope?.launch {
            delay(ASK_MS)
            answer(asked, allow = false)
        }
        return true
    }

    /**
     * The person's answer about the key [asked], the one the question showed: a newer one that came meanwhile isn't answered by
     * it. Allowed, it takes the place of an earlier key, and the Pebble link is on.
     */
    suspend fun answer(
        asked: String,
        allow: Boolean,
    ) {
        if (_state.value.asks != asked) return
        if (allow) {
            withContext(io) { secrets.write(SECRET, asked.encodeToByteArray()) }
            key = asked
            settings.set(PebbleSettings.On, true)
        } else {
            refused += asked
        }
        _state.update {
            it.copy(asks = it.asks.takeIf { a -> a != asked }, connected = key != null, read = if (allow) null else it.read)
        }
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

        /** A question that nobody answers goes away as a no. */
        const val ASK_MS = 5 * 60_000L

        /** The key in the link that the plugin's settings page opens; null = not such a link. */
        fun key(link: String): String? = LINK.matchEntire(link)?.groupValues?.get(1)

        /** Four digits of [key], the same on the plugin's page (config.html `number`): this question is about that page. */
        fun number(key: String): String = (key.take(8).toLong(16) % 10_000).toString().padStart(4, '0')

        /**
         * The app that opened [activity] with its present intent, as Android wrote it down; null = it doesn't say. What the opener
         * says of itself is an extra, which `Activity.getReferrer` would believe first: taken out before.
         */
        fun openedBy(activity: Activity): String? {
            activity.intent?.run {
                removeExtra(Intent.EXTRA_REFERRER)
                removeExtra(Intent.EXTRA_REFERRER_NAME)
            }
            return activity.referrer?.takeIf { it.scheme == "android-app" }?.host
        }
    }
}
