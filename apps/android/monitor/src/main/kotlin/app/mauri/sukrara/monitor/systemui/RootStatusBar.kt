// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import android.annotation.SuppressLint
import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.Writer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The lock-screen widget's settings ([SurfaceSettings.LockWidget], [SurfaceSettings.lockLook]). */
data class LockPrefs(
    val on: Boolean,
    val look: LockLook,
)

/** The root status bar's settings ([SurfaceSettings]). */
data class RootPrefs(
    val on: Boolean,
    val position: String,
    val color: Boolean,
    val hideIcon: Boolean,
)

/**
 * The settings the module's colour for our system icons depends on beside the value ([HookText.iconColor]): when
 * they change and the icons don't, System UI wouldn't draw them again, so the app sets them again (#237).
 */
internal data class IconTint(
    val color: Boolean,
    val bands: Bands,
) {
    constructor(prefs: RootPrefs, bands: Bands) : this(prefs.color, bands)
}

/**
 * The value in the status bar with root, two ways (Settings › Status bar, "With root"):
 *  - **system icons** (a `slot:` placement): number + trend beside Wi-Fi and the battery, set by [SlotDaemon] running
 *    as root; System UI draws them itself (tinted). Runs only while the setting is on and root is granted.
 *  - **the System UI module** ([SystemUiHook]): the value as text beside the clock / the icons, range colour, our
 *    icons' order and colour, hiding Sukrara's notification icon. Fed by [HookState] broadcasts only this app can send.
 * The same state carries the lock-screen widget's settings (Settings › Lock screen) to the module, which hosts it
 * ([LockWidgetHost]); [StateGate] decides which states go out.
 * Follows the hub (wearer or follower), the settings, the ranges and the freshness steps. Every change is conflated:
 * only the newest state is ever sent, on one background thread with timeouts, so nothing queues behind a stuck `su`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RootStatusBar(
    private val context: Context,
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val access: SystemAccess,
    private val hub: Flow<GlucoseState>,
    private val settings: SettingsRepository,
    private val graphConfig: Flow<GraphConfig>,
    private val freshnessTicks: Flow<Unit>,
    /** Posts the glucose notification again (the module filters its icon when System UI rebuilds the icon list). */
    private val repostNotification: () -> Unit,
    /** The pump hub's state: active insulin beside the value (`pump.iobBeside`). */
    private val pump: Flow<PumpState> = flowOf(PumpState.None),
) {
    private val pkg = context.packageName
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Which states go to System UI ([StateGate]). */
    private val gate = StateGate()

    @Volatile private var moduleOrders = false

    private var daemon: Daemon? = null

    /** What the daemon reported last, for Settings' footer (debug info, not translated). */
    @Volatile var daemonState: String = "off"
        private set

    val prefs: Flow<RootPrefs> =
        combine(
            NotificationStyleSettings.flow(settings),
            settings.flow(SurfaceSettings.RootPosition),
            settings.flow(SurfaceSettings.RootColor),
            NotificationStyleSettings.iconFlow(settings),
        ) { style, position, color, icon ->
            // the notification's icon hidden only where the person chose so (with the text; only while it shows)
            RootPrefs(style == NotificationStyle.Text, position, color, icon == NotificationIcon.None)
        }

    /** The lock-screen widget's settings (Settings › Lock screen): on, and how it looks. */
    private val lockPrefs: Flow<LockPrefs> =
        combine(RootSettings.lockWidget(settings), SurfaceSettings.lockLook(settings), ::LockPrefs)

    fun start() {
        val ticks = merge(freshnessTicks, pokes, everyMinute()).onStart { emit(Unit) }
        scope.keep("root status bar", io) {
            combine(
                hub,
                combine(prefs, lockPrefs, ::Pair),
                graphConfig.map { Triple(it.bands, it.unit, it.arrows) },
                access.state,
                combine(ticks, pumpInputs()) { _, beside -> beside },
            ) { s, (p, lock), (bands, unit, arrows), a, beside ->
                Input(s, p, bands, a.granted, unit, lock, a.module, arrows, beside)
            }.conflate()
                .collect {
                    // a failure here must never take the app down or stop the next update
                    try {
                        apply(it)
                    } catch (e: Exception) {
                        Log.w(TAG, "apply failed: ${e.javaClass.simpleName}")
                    }
                }
        }
        scope.keep("use root") {
            access.state.first { it.granted }
            RootSettings.given(settings)
        }
        // only someone who turned the value on is asked for root (Magisk shows its prompt; KernelSU / APatch answer at once)
        scope.keep("root status bar") { if (prefs.first().on) runCatching { access.checkRoot() } }
    }

    /** Settings changed outside the flows (the hello): send again now. */
    fun poke() {
        pokes.tryEmit(Unit)
    }

    /** System UI (re)started with the module and asks for the state; [iconOrder] = it orders our icons itself. */
    fun onHello(
        code: String?,
        iconOrder: Boolean,
    ) {
        access.onHello(code)
        gate.reset()
        moduleOrders = iconOrder
        retryAtMs = 0 // a new System UI: try the daemon again at once
        scope.launch(io) { daemon?.command(if (iconOrder) DaemonProtocol.ORDER_MODULE else DaemonProtocol.ORDER_DAEMON) }
        poke()
        scope.launch {
            delay(1_500) // after the state has landed: System UI rebuilds the icon list on a notification change
            repostNotification()
        }
    }

    private data class Input(
        val state: GlucoseState,
        val prefs: RootPrefs,
        val bands: Bands,
        val root: Boolean,
        val unit: GlucoseUnit,
        val lock: LockPrefs,
        val module: ModuleState,
        val arrows: ArrowStyle,
        val pump: PumpBeside? = null,
    )

    /** Active insulin beside the value: the pump's state and the card's pump settings, while the person chose it. */
    private data class PumpBeside(
        val shows: BarText,
        val state: PumpState,
        val params: PumpParams,
    )

    /** [PumpBeside] while the text shows active insulin (null: it doesn't, so no pump update wakes the status bar). */
    private fun pumpInputs(): Flow<PumpBeside?> =
        settings.flow(GraphSettings.Pump.IobBeside).map(BarText::of).distinctUntilChanged().flatMapLatest { shows ->
            if (shows.insulin) {
                combine(
                    pump,
                    graphConfig.map { it.pumpParams() },
                ) { p, params -> PumpBeside(shows, p, params) }
            } else {
                flowOf(null)
            }
        }

    private suspend fun apply(input: Input) {
        val now = clock.now().epochSecond
        if (input.prefs != lastPrefs) retryAtMs = 0 // a settings change: try the daemon again at once
        lastPrefs = input.prefs
        // the icons are drawables of the mg/dL numbers (sb_n40 … sb_n400): in mmol/L the module writes the value as text
        val wantIcons =
            input.prefs.on && input.root && HookPosition.isSystemIcons(input.prefs.position) && input.unit == GlucoseUnit.MGDL
        // the module draws its text instead while the icons aren't on screen (no root, daemon failed, mmol/L), so the
        // value never vanishes from the bar and the notification icon is hidden only while one of them shows
        // TalkBack's words in the person's language (#159): System UI can't load the app's translations
        val res = context.resources

        // active insulin beside the value, as the card's pump has it now (its age is the module's to judge)
        val beside =
            input.pump?.takeIf {
                it.state.source
                    ?.caps
                    ?.sendsIob == true
            }
        val card = beside?.let { PumpCard.forCard(it.state, now, emptyList(), it.params) }?.takeIf { it.iob != null }

        fun hook(iconsShown: Boolean) =
            hookState(input.state, input.prefs, input.bands, input.unit, input.lock, input.arrows)
                .copy(iconsShown = iconsShown, shows = beside?.shows ?: BarText.GLUCOSE)
                .let { h -> card?.let { h.copy(iob = it.iob, pumpAtS = it.numberT, pumpStaleS = it.stale, pumpLostS = it.lost) } ?: h }
                .let {
                    if (it.text) {
                        it.copy(
                            spoken =
                                pumpSpoken(card, beside != null, res, input.unit) +
                                    SystemUiWords.text(input.state, it, input.bands, now, res),
                        )
                    } else {
                        it
                    }
                }

        fun sendHook(iconsShown: Boolean) =
            gate
                .next(
                    hook(iconsShown),
                    StateGate.mayRun(input.module),
                )?.let { (state, ask) -> send(state, ask) }
        // the module colours our icons when System UI draws them, from the state it has then: the state goes first
        // (#237), and icons whose colour changed while they stayed the same are drawn again
        val expected = wantIcons && iconsWereShown
        sendHook(expected)
        val tint = IconTint(input.prefs, input.bands)
        val iconsShown =
            if (wantIcons) {
                val plan = SlotIcons.plan(look(input.state, now), SystemUiWords.icons(input.state, input.bands, now, res), input.arrows)
                show(plan, redraw = expected && tint != lastTint)
            } else {
                stopDaemon()
                false
            }
        iconsWereShown = iconsShown
        lastTint = tint
        if (iconsShown != expected) sendHook(iconsShown)
    }

    /** Active insulin's sentences for the module's text, fresh, old and with no data ([HookText.pumpSpoken]); none unless it [shows]. */
    private fun pumpSpoken(
        card: PumpCard?,
        shows: Boolean,
        res: android.content.res.Resources,
        unit: GlucoseUnit,
    ): Map<String, String> {
        if (!shows) return emptyMap()
        val none = HookText.SPOKEN_PUMP_NONE to res.getString(app.mauri.sukrara.core.graph.R.string.a11y_pump_no_data)
        card ?: return mapOf(none)
        val w = CardWords.of(res)
        val fresh = GlucoseCard.pumpGlance(card, card.numberT, w, unit)?.spoken
        val old = GlucoseCard.pumpGlance(card, card.numberT + card.stale, w, unit)?.spoken
        return listOfNotNull(fresh?.let { HookText.SPOKEN_PUMP to it }, old?.let { HookText.SPOKEN_PUMP_OLD to it }, none).toMap()
    }

    /** The icons were on screen after the last update. */
    private var iconsWereShown = false

    /** What the module's icon colour depended on at the last update. */
    private var lastTint: IconTint? = null

    private var lastPrefs: RootPrefs? = null

    /** After a failed daemon start, no new `su` before this (uptime ms): a refused root isn't asked every minute. */
    @Volatile private var retryAtMs = 0L
    private var backoffMs = RETRY_MIN_MS

    private fun send(
        s: HookState,
        ask: Boolean,
    ) {
        val i =
            Intent(SystemUi.actionState(pkg))
                .setPackage(SystemUi.PACKAGE)
                .putExtras(s.toBundle())
                .putExtra(SystemUi.EXTRA_ASK, ask)
        // the module checks who sent it (getSentFromPackage, Android 14): no other app can feed System UI a value. Before,
        // Android can't say who sent it, so nothing is sent
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
        // without the module loaded nobody listens: a no-op
        runCatching { context.sendBroadcast(i, null, options) }.onFailure { Log.w(TAG, "state: ${it.javaClass.simpleName}") }
    }

    /**
     * Sets [plan]'s icons; true when they are on screen (an empty plan counts as shown: nothing to show). [redraw]
     * removes them first, a moment apart: System UI draws (and the module colours) an icon only when it changes.
     */
    private suspend fun show(
        plan: SlotIcons.Plan,
        redraw: Boolean = false,
    ): Boolean {
        val d = daemon?.takeIf { it.alive } ?: startDaemon() ?: return false
        if (redraw) {
            SlotIcons.ORDER.forEach { d.command("remove $it") }
            delay(REDRAW_GAP_MS)
        }
        for (cmd in SlotIcons.commands(plan, ::resId)) {
            val reply = d.command(cmd)
            daemonState = "on ($reply)"
            if (reply != "ok") {
                // never a new arrow beside an old number: clear both, or drop the daemon (its EOF clears them)
                if (reply == null) {
                    stopDaemon()
                } else {
                    SlotIcons.ORDER.forEach { d.command("remove $it") }
                }
                return false
            }
        }
        return true
    }

    @SuppressLint("DiscouragedApi") // one drawable per value, chosen by name
    private fun resId(name: String) = context.resources.getIdentifier(name, "drawable", pkg)

    private fun startDaemon(): Daemon? {
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs < retryAtMs) return null
        val d = launchDaemon()
        if (d == null) {
            retryAtMs = nowMs + backoffMs
            backoffMs = (backoffMs * 2).coerceAtMost(RETRY_MAX_MS)
        } else {
            backoffMs = RETRY_MIN_MS
        }
        return d
    }

    private fun launchDaemon(): Daemon? {
        val cmd = "CLASSPATH=${context.applicationInfo.sourceDir} exec app_process /system/bin ${SlotDaemon::class.java.name} $pkg"
        val d =
            runCatching { Daemon(ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()) }.getOrElse {
                daemonState = "no root: ${it.javaClass.simpleName}"
                return null
            }
        // the first start may wait on the root prompt
        val hello = d.read(SU_WAIT_S)
        if (hello != "ready") {
            d.stop()
            daemonState = "daemon failed: $hello"
            return null
        }
        daemon = d
        daemonState = "on"
        if (moduleOrders) d.command(DaemonProtocol.ORDER_MODULE)
        return d
    }

    private fun stopDaemon() {
        daemon?.stop() // the daemon removes its icons on EOF
        daemon = null
        daemonState = "off"
    }

    private fun everyMinute(): Flow<Unit> =
        flow {
            while (true) {
                delay(60_000)
                emit(Unit) // also the daemon's keep-alive (its watchdog removes the icons after 10 min of silence)
            }
        }

    /** One running daemon: request → reply with a timeout; a reader thread fills [lines]. */
    private class Daemon(
        private val p: Process,
    ) {
        private val stdin: Writer = p.outputStream.writer()
        private val stdout: BufferedReader = p.inputStream.bufferedReader()
        private val lines = LinkedBlockingQueue<String>()

        init {
            Thread {
                runCatching {
                    while (true) lines.put(stdout.readLine() ?: break)
                }
            }.apply { isDaemon = true }.start()
        }

        val alive: Boolean get() = p.isAlive

        fun read(waitS: Long): String? = lines.poll(waitS, TimeUnit.SECONDS)

        /** The reply, or null when the daemon is gone or didn't answer in time (then it's stopped). */
        fun command(cmd: String): String? =
            runCatching {
                stdin.write(cmd + "\n")
                stdin.flush()
                read(REPLY_WAIT_S)
            }.getOrNull().also { if (it == null) stop() }

        fun stop() {
            runCatching { stdin.close() }
            if (!runCatching { p.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)) p.destroyForcibly()
        }
    }

    companion object {
        private const val TAG = "Sukrara.statusbar"
        private const val SU_WAIT_S = 30L
        private const val REPLY_WAIT_S = 5L
        private const val RETRY_MIN_MS = 5 * 60_000L
        private const val RETRY_MAX_MS = 30 * 60_000L

        /** Between removing the icons and setting them again: long enough for System UI to draw the bar without them. */
        private const val REDRAW_GAP_MS = 300L

        /** The card's decision for the system icons (mg/dL: the icons are drawables of the mg/dL numbers). */
        fun look(
            state: GlucoseState,
            nowS: Long,
        ): GlucoseLook {
            val h = hookState(state, RootPrefs(true, HookPosition.DEFAULT, true, true), Bands(), GlucoseUnit.MGDL)
            return GlucoseCard.face(h.latest(), nowS, HookText.sensorLook(h, nowS), CardSurface.STATUS_ICONS, GlucoseUnit.MGDL)
        }

        /**
         * The state the module gets for the hub state [s] with the settings [p], ranges [bands] and [unit], and the
         * lock-screen widget's [lock] settings.
         */
        fun hookState(
            s: GlucoseState,
            p: RootPrefs,
            bands: Bands,
            unit: GlucoseUnit,
            lock: LockPrefs = LockPrefs(on = false, look = LockLook()),
            arrows: ArrowStyle = ArrowStyle.TURNING,
        ): HookState {
            val latest = s.latest
            val sensor = s.sensor
            return HookState(
                enabled = p.on,
                position = p.position,
                color = p.color,
                hideIcon = p.hideIcon,
                bands = bands,
                mgdl = latest?.mgdl ?: 0,
                atS = latest?.t?.epochSecond ?: 0,
                rate = latest?.rate,
                band = latest?.trend?.band,
                staleS = latest?.toPoint()?.staleS,
                sensorEnded = sensor == SensorState.Ended,
                readyAtS = (sensor as? SensorState.WarmingUp)?.readyAt?.epochSecond ?: 0,
                warming = sensor is SensorState.WarmingUp,
                unit = unit,
                lockWidget = lock.on,
                lockLook = lock.look,
                arrows = arrows,
            )
        }
    }
}

/**
 * Which states go to System UI. The status-bar value's on every change and tick (the module draws it and ages it). The
 * lock-screen widget alone needs only its settings: sent when they change, and only while the module may run in
 * System UI ([mayRun]), so a phone without LSPosed gets no broadcasts for a widget that is on by default. Turning a
 * feature off sends one last state, so the module lets go. Pure: tested.
 */
internal class StateGate {
    /** Whether the last state said a feature is on. */
    private var sentOn = false
    private var lastSent: HookState? = null
    private var lockWasOn = false

    /** A state went out while a feature was on: the module said hello to it (the first one asks). */
    private var asked = false

    /** The state to send now for [hook] and whether it asks for a hello, or null. */
    fun next(
        hook: HookState,
        moduleMayRun: Boolean,
    ): Pair<HookState, Boolean>? {
        // without the status-bar value the module needs only the widget's settings (and no reading every minute)
        val payload = if (hook.enabled) hook else HookState(lockWidget = hook.lockWidget, lockLook = hook.lockLook)
        val on = hook.enabled || (hook.lockWidget && moduleMayRun)
        val lockOff = lockWasOn && !hook.lockWidget
        lockWasOn = hook.lockWidget
        val send =
            when {
                hook.enabled -> true
                on -> payload != lastSent || !asked
                else -> (sentOn || lockOff) && payload != lastSent
            }
        val ask = !asked
        if (on) asked = true
        sentOn = on
        if (!send) return null
        lastSent = payload
        return payload to ask
    }

    /** System UI (re)started: its module has none of the state. */
    fun reset() {
        sentOn = false
        lastSent = null
    }

    companion object {
        /** LSPosed has the module in System UI's scope, or the module said hello: it may be running there now. */
        fun mayRun(m: ModuleState) = m == ModuleState.Restart || m.active
    }
}
