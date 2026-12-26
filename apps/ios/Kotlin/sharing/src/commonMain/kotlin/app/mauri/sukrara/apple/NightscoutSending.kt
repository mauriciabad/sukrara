// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.CurrentSensor
import app.mauri.sukrara.integrations.nightscout.NightscoutUploader
import app.mauri.sukrara.integrations.nightscout.NsApi
import app.mauri.sukrara.integrations.nightscout.NsCredentialKind
import app.mauri.sukrara.integrations.nightscout.NsPageState
import app.mauri.sukrara.integrations.nightscout.NsSaved
import app.mauri.sukrara.integrations.nightscout.NsState
import app.mauri.sukrara.integrations.nightscout.NsTestResult
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSite
import app.mauri.sukrara.integrations.upload.UploadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/** The upload to one's own Nightscout site now, whole. Times are epoch seconds, 0 = none. */
data class NightscoutNow internal constructor(
    val state: UploadState,
    val isOn: Boolean,
    /** "" = none was set. */
    val site: String,
    /** An access token is saved, not the API secret: only with one the site takes API v3. */
    val hasToken: Boolean,
    val usesV3: Boolean,
    val glucose: Boolean,
    val treatments: Boolean,
    val sensor: Boolean,
    val battery: Boolean,
    val at: Long,
    val count: Int,
    val trouble: UploadTrouble?,
    /** [UploadState.OtherDevice]: what sends readings there, as the site names it. */
    val other: String,
    val behind: Long,
)

/** The person's own data on its way to their Nightscout site: Android's [NightscoutUploader] with iOS under it, as [LibreViewSending]. */
class NightscoutSending internal constructor(
    web: Web,
    files: Files,
    secrets: Secrets,
    histories: Histories,
    failed: (String) -> Unit,
    private val tell: (NightscoutNow) -> Unit,
    clock: Clock,
) {
    constructor(web: Web, files: Files, secrets: Secrets, histories: Histories, failed: (String) -> Unit, tell: (NightscoutNow) -> Unit) :
        this(web, files, secrets, histories, failed, tell, SystemClock)

    private val turns = Turns("nightscout")

    // what came from the site that is sent to doesn't go back there, also once something else is read
    private val whose: Whose =
        Whose(histories) {
            it.kind == SourceKind.Nightscout.id && (it.site.isEmpty() || NightscoutSite.same(it.site, uploader.settingsFlow.first().url))
        }
    private val state = KeptState(files, "nightscout-upload", NsState.serializer(), NsState())
    private val sensor = MutableStateFlow<CurrentSensor?>(null)

    /** The site that is the source now: it gets nothing back. */
    private val source = MutableStateFlow<String?>(null)
    private val newest = MutableStateFlow(0L)
    private var battery: Pair<Int, Boolean>? = null

    private val uploader: NightscoutUploader =
        NightscoutUploader(
            KeptSettings(files, "sendingNightscout"),
            SwiftSecrets(secrets),
            state,
            whose.readings,
            whose.treatments,
            sensor,
            whose.role,
            { battery },
            okHttp(web),
            clock,
            Dispatchers.IO,
            failed,
            whose.hold,
            source,
        )

    init {
        turns.next { uploader.load() }
        turns.scope.launch { combine(uploader.page, state.data, newest, ::now).distinctUntilChanged().collect(tell) }
    }

    /** Whose glucose is open from here on ([Whose.opens]); null = nobody's. [site]: the Nightscout site it comes from, if it does. */
    fun history(id: String?, isYours: Boolean, kind: String, reader: String, site: String?, before: List<Earlier> = emptyList()) =
        turns.next {
            // before the history: the site must never get back what it gave
            source.value = site
            whose.opens(id, isYours, kind, reader, before)
            newest.value = 0
        }

    /** The sensor this iPhone reads for its own person, for the site's sensor age; "" = none. */
    fun sensor(serial: String, start: Long, end: Long) =
        turns.next { sensor.value = if (serial.isEmpty()) null else CurrentSensor(serial, Instant.ofEpochSecond(start), Instant.ofEpochSecond(end)) }

    /** What waits goes up: a reading of [reading] (epoch s) was kept, an entry changed, or iOS gave a moment. [percent] of the battery, -1 = not known. */
    fun look(reading: Long, percent: Int, isCharging: Boolean, done: () -> Unit) =
        turns.next {
            try {
                newest.value = maxOf(newest.value, reading)
                battery = if (percent < 0) null else percent to isCharging
                uploader.upload()
            } finally {
                done()
            }
        }

    // MARK: what a person does

    /** The site is asked first; only what it takes is kept, and then it is on. [secret] "": the one that is kept, for the same site alone. */
    fun connect(site: String, secret: String, isToken: Boolean, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            val kind = if (isToken) NsCredentialKind.Token else NsCredentialKind.Secret
            val new = secret.trim().ifEmpty { null }
            val api = uploader.settingsFlow.first().api
            outcome(uploader.test(site, kind, new, api)).also {
                if (it == UploadAnswer.Done) {
                    uploader.configure(site, kind, new, api)
                    uploader.change { s -> s.copy(on = true) }
                }
            }
        }

    /** *Test Connection*: the site is asked with what is kept of it, and nothing changes, here or there. */
    fun test(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            val s = uploader.settingsFlow.first()
            outcome(uploader.test(s.url, NsCredentialKind.Token, null, s.api))
        }

    fun turn(on: Boolean, answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.change { it.copy(on = on) } }

    fun choose(glucose: Boolean, treatments: Boolean, sensor: Boolean, battery: Boolean, answer: (UploadAnswer) -> Unit) =
        changes(answer) { uploader.change { it.copy(readings = glucose, treatments = treatments, sensor = sensor, battery = battery) } }

    fun use(v3: Boolean, answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.change { it.copy(api = if (v3) NsApi.V3 else NsApi.V1) } }

    /** *Upload anyway*: beside whatever else sends there. */
    fun goOnBeside(answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.acceptConflict() }

    /** Forgets the site and its token; what is on the site stays. */
    fun remove(answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.remove() }

    private fun changes(answer: (UploadAnswer) -> Unit, what: suspend () -> Unit) =
        asks(answer) {
            what()
            UploadAnswer.Done
        }

    private fun asks(answer: (UploadAnswer) -> Unit, what: suspend () -> UploadAnswer) = turns.asks(answer, { uploader.upload() }, what)

    private fun outcome(r: NsTestResult) =
        when (r) {
            is NsTestResult.Ok -> UploadAnswer.Done
            NsTestResult.AuthFailed -> UploadAnswer.WrongPassword
            is NsTestResult.Failed -> answer(r.why)
        }

    private fun answer(why: Trouble) =
        when (why) {
            Trouble.NoInternet -> UploadAnswer.Offline
            Trouble.SignIn -> UploadAnswer.WrongPassword
            Trouble.BadAddress, Trouble.ServerNotFound, Trouble.Refused -> UploadAnswer.NotThere
            else -> UploadAnswer.NoAnswer
        }

    private fun now(p: NsPageState, st: NsState, newest: Long): NightscoutNow {
        val s = p.settings
        val status = p.status
        val stuck = s.on && whose.now?.owner == true && s.readings && (status is UploadStatus.Failing || status == UploadStatus.AuthFailed)
        return NightscoutNow(
            when (status) {
                UploadStatus.Setup -> UploadState.SignIn
                UploadStatus.AuthFailed, UploadStatus.CredentialUnreadable -> UploadState.SignInAgain
                is UploadStatus.Paused -> UploadState.OtherDevice
                UploadStatus.SameAsSource -> UploadState.SameAsSource
                UploadStatus.Waiting -> UploadState.Waiting
                is UploadStatus.Ok -> UploadState.Sent
                is UploadStatus.Failing -> UploadState.Failing
                else -> UploadState.Off
            },
            s.on,
            if (p.saved == NsSaved.None) "" else s.url,
            p.credential == NsCredentialKind.Token,
            s.api == NsApi.V3,
            s.readings,
            s.treatments,
            s.sensor,
            s.battery,
            st.lastOkMs / 1000,
            st.lastCount,
            (status as? UploadStatus.Failing)?.why?.let(::trouble),
            (status as? UploadStatus.Paused)?.other.orEmpty(),
            if (stuck) behind(newest, st.lastOkMs, st.failingSinceMs, st.lastError) else 0,
        )
    }
}
