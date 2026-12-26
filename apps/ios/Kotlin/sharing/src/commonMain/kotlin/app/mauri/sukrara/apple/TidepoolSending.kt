// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.tidepool.TidepoolClient
import app.mauri.sukrara.integrations.tidepool.TidepoolUploader
import app.mauri.sukrara.integrations.tidepool.TpPageState
import app.mauri.sukrara.integrations.tidepool.TpSignIn
import app.mauri.sukrara.integrations.tidepool.TpState
import app.mauri.sukrara.integrations.upload.UploadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The upload to a Tidepool account now, whole. Times are epoch seconds, 0 = none. */
data class TidepoolNow internal constructor(
    val state: UploadState,
    val isOn: Boolean,
    val isSignedIn: Boolean,
    /** "" also when it couldn't be read: [isSignedIn] says whether there is one. */
    val email: String,
    val glucose: Boolean,
    val treatments: Boolean,
    /** The followed person's data goes to this account: the follower's own choice, never on by itself. */
    val followed: Boolean,
    /** Of a Nightscout site or a pump's service, which may send it there itself. */
    val fromSource: Boolean,
    val fromLibreLinkUp: Boolean,
    val fromDexcom: Boolean,
    val at: Long,
    val count: Int,
    val trouble: UploadTrouble?,
    val behind: Long,
)

/** What a person chooses to send to Tidepool. */
class TidepoolChoice(
    val glucose: Boolean,
    val treatments: Boolean,
    val followed: Boolean,
    val fromSource: Boolean,
    val fromLibreLinkUp: Boolean,
    val fromDexcom: Boolean,
)

/** Glucose and entries on their way to Tidepool: Android's [TidepoolUploader] with iOS under it, as [LibreViewSending]. */
class TidepoolSending internal constructor(
    web: Web,
    files: Files,
    secrets: Secrets,
    histories: Histories,
    /** A made-up Tidepool on this computer; null = the real one. */
    server: String?,
    version: String,
    failed: (String) -> Unit,
    private val tell: (TidepoolNow) -> Unit,
    clock: Clock,
) {
    constructor(
        web: Web,
        files: Files,
        secrets: Secrets,
        histories: Histories,
        server: String?,
        version: String,
        failed: (String) -> Unit,
        tell: (TidepoolNow) -> Unit,
    ) : this(web, files, secrets, histories, server, version, failed, tell, SystemClock)

    private val turns = Turns("tidepool")
    private val whose = Whose(histories)
    private val state = KeptState(files, "tidepool-upload", TpState.serializer(), TpState())
    private val newest = MutableStateFlow(0L)

    private val uploader =
        TidepoolUploader(
            KeptSettings(files, "sendingTidepool"),
            SwiftSecrets(secrets),
            state,
            whose.readings,
            whose.treatments,
            whose.role,
            okHttp(web),
            version,
            clock,
            Dispatchers.IO,
            failed,
            server ?: TidepoolClient.API,
            whose.hold,
            whose.history,
        )

    init {
        turns.next { uploader.load() }
        turns.scope.launch { combine(uploader.page, state.data, newest, ::now).distinctUntilChanged().collect(tell) }
    }

    /** Whose glucose is open from here on ([Whose.opens]); null = nobody's. */
    fun history(id: String?, isYours: Boolean, kind: String, reader: String, before: List<Earlier> = emptyList()) =
        turns.next {
            whose.opens(id, isYours, kind, reader, before)
            newest.value = 0
        }

    /** What waits goes up: a reading of [reading] (epoch s) was kept, an entry changed, or iOS gave a moment. */
    fun look(reading: Long, done: () -> Unit) =
        turns.next {
            try {
                newest.value = maxOf(newest.value, reading)
                uploader.upload()
            } finally {
                done()
            }
        }

    // MARK: what a person does

    /** The password goes out once and isn't kept. */
    fun signIn(email: String, password: String, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            when (val r = uploader.signIn(email, password)) {
                TpSignIn.Done -> UploadAnswer.Done
                TpSignIn.BadCredentials -> UploadAnswer.WrongPassword
                is TpSignIn.Failed -> answer(r.why)
            }
        }

    fun signOut(answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.signOut() }

    fun turn(on: Boolean, answer: (UploadAnswer) -> Unit) = changes(answer) { uploader.change { it.copy(on = on) } }

    fun choose(what: TidepoolChoice, answer: (UploadAnswer) -> Unit) =
        changes(answer) {
            uploader.change {
                it.copy(
                    glucose = what.glucose,
                    treatments = what.treatments,
                    uploadFollowed = what.followed,
                    fromSource = what.fromSource,
                    fromLibreLinkUp = what.fromLibreLinkUp,
                    fromDexcom = what.fromDexcom,
                )
            }
        }

    /** Android's import of a history asks with this account; null = nobody is signed in. What waits to go up waits for it. */
    internal suspend fun withAccount(block: suspend (TidepoolClient) -> Unit): Unit? = uploader.withAccount(block)

    private fun changes(answer: (UploadAnswer) -> Unit, what: suspend () -> Unit) =
        asks(answer) {
            what()
            UploadAnswer.Done
        }

    private fun asks(answer: (UploadAnswer) -> Unit, what: suspend () -> UploadAnswer) = turns.asks(answer, { uploader.upload() }, what)

    private fun answer(why: Trouble) =
        when (trouble(why)) {
            UploadTrouble.Offline -> UploadAnswer.Offline
            UploadTrouble.Password -> UploadAnswer.WrongPassword
            else -> UploadAnswer.NoAnswer
        }

    private fun now(p: TpPageState, st: TpState, newest: Long): TidepoolNow {
        val s = p.settings
        val status = p.status
        val stuck = s.on && s.glucose && (status is UploadStatus.Failing || status == UploadStatus.AuthFailed)
        return TidepoolNow(
            when (status) {
                UploadStatus.Setup -> UploadState.SignIn
                UploadStatus.AuthFailed -> UploadState.SignInAgain
                UploadStatus.Waiting -> UploadState.Waiting
                is UploadStatus.Ok -> UploadState.Sent
                is UploadStatus.Failing -> UploadState.Failing
                else -> UploadState.Off
            },
            s.on,
            p.signedIn,
            p.email,
            s.glucose,
            s.treatments,
            s.uploadFollowed,
            s.fromSource,
            s.fromLibreLinkUp,
            s.fromDexcom,
            st.lastOkMs / 1000,
            st.lastCount,
            (status as? UploadStatus.Failing)?.why?.let(::trouble),
            if (stuck) behind(newest, st.lastOkMs, 0, st.lastError) else 0,
        )
    }
}
