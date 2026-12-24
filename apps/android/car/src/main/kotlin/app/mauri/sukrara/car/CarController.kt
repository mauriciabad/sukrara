// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.cover
import app.mauri.sukrara.graph.nextCardChangeAt
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.valueOldAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/** Everything the card depends on besides the music. */
data class CarScene(
    val choices: CarChoices,
    val connected: Boolean,
    val facts: CarFacts,
    val glucose: GlucoseState,
    val treatments: List<Treatment> = emptyList(),
    val pump: PumpState = PumpState.None,
    val config: GraphConfig = GraphConfig(),
    val stored: List<Reading> = emptyList(),
    val older: List<GlucosePoint> = emptyList(),
    /** The parked check's letter; null = none. */
    val letter: Char? = null,
)

/** *Sukrara's card*'s own words, in the phone's language now, and what a tap on it opens. */
class OwnCard(
    val song: () -> Song,
    val tap: () -> PendingIntent?,
)

/** What the car shows of Sukrara now: neither = nothing. */
data class OnCard(
    /** The package of the music app whose card has the glucose. */
    val music: String? = null,
    val own: Boolean = false,
    /** *Sukrara's card* is wanted, and can't stand: nobody knows whom the media keys would be taken from ([MusicWatch.wakes]). */
    val ownWaits: Boolean = false,
)

/**
 * Turns what is known ([scene], the music) into Sukrara's card in the car: [CarCard.of] says which, [PlayPosts] what it says, and
 * here is when. Everything runs on the one car thread, [scope]'s; nothing here waits for a drawing before it passes on what the
 * music says.
 *
 * An old value never looks current: a picture is drawn again at its own next step, and a picture that is due and hasn't come after
 * [PictureAge.GRACE_S] closes the card, whatever the reason ([tooLate]). Whose glucose it is changes: the picture goes before the
 * next one is drawn. A card that isn't in front keeps the last picture that the car opened of it: once the number on that one is struck
 * everywhere else, the card is replaced ([stepBack], docs/58 "A card that was swiped away").
 */
@Suppress("TooManyFunctions")
internal class CarController(
    private val scope: CoroutineScope,
    private val session: CardSession,
    private val watch: MusicWatch,
    private val remote: MusicRemote,
    private val painter: CoverPainter,
    private val shelf: CoverShelf,
    private val access: () -> Boolean,
    private val own: OwnCard,
    private val nowS: () -> Long,
    /** The diagnostic log: never a song, never a value. */
    private val log: (String) -> Unit,
) : MusicWatch.Listener {
    private var scene: CarScene? = null
    private var music: Music? = null

    /** The music is listened to: the access is there. */
    private var watching = false

    /** The card is up. */
    private var up = false

    /** No picture came in time: closed until one does. */
    private var late = false

    /** The last state posted, and the music session it was of ([OWN] = Sukrara's card). */
    private var posted: Play? = null
    private var postedOf: Any? = null

    /** The song whose words are on the card. */
    private var words: Song? = null

    /** The picture asked for last, and the one with glucose (or a letter) that is up. */
    private var wanted: CoverRequest? = null
    private var shown: CoverRequest? = null

    private var painting: Job? = null

    /** A new song waits for its picture. */
    private var songDue: Job? = null

    /** The picture's own next step. */
    private var stepDue: Job? = null

    /** A picture was asked for and isn't up yet. */
    private var deadline: Job? = null

    /** A cover that was posted, until the car opens it or a later one. */
    private class Posted(
        /** When its number is struck ([CoverRequest.oldAt]), s; null = it shows none that will be. */
        val oldAt: Long?,
        /** Says in the log that it isn't opened. */
        val timer: Job,
    )

    /** The covers posted since the last one the car opened, oldest first. */
    private val unopened = LinkedHashMap<Uri, Posted>()
    private var saidUnopened = false

    /** The number on the picture that the car opened last is old then ([holds]). */
    private var oldDue: Job? = null

    /** On the way from a card with an old number to a new one. */
    private enum class Fresh {
        /** The old one, with the song's own cover: should the car open that, ours can be seen, and stays. */
        Leaving,

        /** No card: Android Auto forgets the old one, with its picture. */
        Gone,

        /**
         * The new one says "paused" at first, whatever the music does: then Android Auto goes on counting the music's own card as the
         * one that plays, and brings nothing to the front, also not when ours says the truth.
         */
        Paused,
    }

    private var fresh: Fresh? = null
    private var freshDue: Job? = null

    /** Without music: what our session must give back ([MusicWatch.wakes]), asked once for as long as *Sukrara's card* stands. */
    private var way: KeyWay? = null

    private val card = MutableStateFlow(OnCard())

    val onCard: StateFlow<OnCard> = card.asStateFlow()

    init {
        scope.launch { shelf.opened.collect(::opened) }
    }

    fun scene(now: CarScene) {
        scene = now
        look()
    }

    /** Looks at everything that says nothing when it changes: the access, the picture's age. */
    fun look() =
        guarded {
            val s = scene ?: return@guarded
            listen(s.choices.on && s.connected && s.monitoring && s.mayStand && access())
            update(s)
        }

    override fun music(now: Music?) =
        guarded {
            music = now
            scene?.let(::update)
        }

    override fun play(now: Play) =
        guarded {
            val m = music?.copy(play = now) ?: return@guarded
            music = m
            // nothing else is looked at before: the wheel's keys follow the order in which the two sessions start
            if (up && postedOf == m.session) post(m.session, now)
        }

    override fun song(now: Song) =
        guarded {
            val m = music ?: return@guarded
            music = m.copy(song = now)
            scene?.let(::update)
        }

    /** The car is gone, or the feature is off. */
    fun end() =
        guarded {
            listen(false)
            close()
        }

    private fun listen(on: Boolean) {
        if (on == watching) return
        // before start(), which says the music at once
        watching = on
        if (on && started()) return
        watching = false
        watch.stop()
        music = null
    }

    @Suppress("TooGenericExceptionCaught")
    private fun started(): Boolean =
        try {
            watch.start(this)
        } catch (e: Throwable) {
            // the next look tries again
            Survived.report("car music", e)
            false
        }

    private fun update(s: CarScene) {
        way = if (watching && music == null && s.choices.ownCard) way ?: watch.wakes() else null
        val inputs =
            CarInputs(
                on = s.choices.on,
                connected = s.connected,
                monitoring = s.monitoring,
                access = watching,
                ownCard = way != null,
                music = music,
                faces = s.facts.faces,
                checking = s.letter != null,
            )
        when (val c = CarCard.of(inputs)) {
            CarCard.None -> {
                close()
                card.value = OnCard(ownWaits = watching && music == null && s.choices.ownCard && way == null)
            }

            CarCard.Own -> {
                show(s, null)
            }

            is CarCard.OnMusic -> {
                show(s, c.music)
            }
        }
    }

    private fun show(
        s: CarScene,
        m: Music?,
    ) {
        if (PictureAge.overdue(shown?.step, nowS())) tooLate()
        if (fresh == Fresh.Leaving || fresh == Fresh.Gone) return
        if (!late) stand(m)
        val next = request(s, m)
        if (next == shown) {
            // also after a step's timer that came a moment early
            settle(next)
            return
        }
        if (next == wanted) return
        if (shown?.let { it.hasGlucose && next.isOfAnother(it) } == true) {
            plain()
            // a number that the car still holds behind another card is no longer this person's
            if (oldDue?.isActive == true) holds(nowS())
        }
        wanted = next
        painting?.cancel()
        painting = scope.launch { painted(next, painter.paint(next)) }
        if (deadline == null) {
            deadline =
                scope.launch {
                    delay(PictureAge.GRACE_S * 1000)
                    deadline = null
                    guarded(::tooLate)
                }
        }
        // the title doesn't wait for long; running already, it takes the newest song
        if (!late && words != wordsOf(m) && songDue == null) {
            songDue =
                scope.launch {
                    delay(SONG_WAIT_MS)
                    songDue = null
                    guarded { if (up) plain() }
                }
        }
    }

    /** The card is up and says what the music says. */
    private fun stand(m: Music?) {
        val of = m?.session ?: OWN
        if (!up || of != postedOf) session.open(m?.tap ?: own.tap(), if (m == null) way?.keys else m.keys, remote)
        up = true
        val play = m?.play ?: Play.OWN
        if (of != postedOf || play != posted) post(of, play)
    }

    private fun post(
        of: Any,
        play: Play,
    ) {
        val said = if (fresh == Fresh.Paused) play.paused(SystemClock.elapsedRealtime()) else play
        PlayPosts.after(posted, postedOf, of, said).forEach(session::post)
        posted = said
        postedOf = of
    }

    private fun painted(
        r: CoverRequest,
        covers: Covers?,
    ) = guarded {
        if (r != wanted) return@guarded
        if (covers == null) {
            // the next look asks again; the deadline goes on
            wanted = null
            if (up) plain()
            return@guarded
        }
        val m = music.takeIf { r.song != null }
        late = false
        stand(m)
        val pictures = CarPictures(shelf.put(covers.address), covers.bitmap, covers.accent)
        val song = wordsOf(m)
        session.post(song, pictures)
        words = song
        shown = r
        card.value = if (r.hasGlucose) OnCard(m?.app, own = m == null) else OnCard()
        settle(r)
        watchOpened(pictures.address, r.oldAt)
    }

    /** [r] is up: nothing is due until its own next step. */
    private fun settle(r: CoverRequest) {
        wanted = r
        listOf(painting, songDue, deadline, stepDue).forEach { it?.cancel() }
        songDue = null
        deadline = null
        stepDue =
            r.step?.let { at ->
                scope.launch {
                    delay((at - nowS()).coerceAtLeast(0) * 1000 + STEP_SLACK_MS)
                    look()
                }
            }
    }

    /** The glucose off, the song's own cover on, now. */
    private fun plain() {
        val song = wordsOf(music.takeIf { postedOf != OWN })
        val pictures = plainPictures(song, shelf)
        session.post(song, pictures)
        words = song
        shown = null
        stepDue?.cancel()
        card.value = OnCard()
        watchOpened(pictures.address, oldAt = null)
    }

    /** A picture that is due didn't come: the music's own card is better than an old value. */
    private fun tooLate() {
        if (!late) log("card closed: no picture in time")
        late = true
        shut()
        // painted again later, it comes back
        if (painting?.isActive != true) wanted = null
    }

    /**
     * The car holds a number of ours that every other surface strikes through by now, and hasn't opened a newer cover: another card is in
     * front, and nobody can change the picture there. Ours goes, and the picture with it ([replace]). First it gets the song's own cover,
     * and goes on as it was: if the car opens that, nothing is replaced.
     */
    private fun stepBack() {
        Log.d(CAR_TAG, "card holds an old number")
        if (scene?.facts?.replaces != true) return
        listOf(painting, songDue, deadline).forEach { it?.cancel() }
        songDue = null
        deadline = null
        wanted = null
        fresh = Fresh.Leaving
        plain()
        freshDue = scope.launch { replace() }
    }

    /** The old session ends and a new one begins. */
    private suspend fun replace() {
        delay(CardSession.GOODBYE_MS)
        guarded {
            log("Sukrara's card in the car begins again, out of sight: it held an old picture")
            fresh = Fresh.Gone
            shut(session::drop)
        }
        delay(FORGET_MS)
        fresh = Fresh.Paused
        look()
        delay(PAUSED_MS)
        fresh = null
        look()
    }

    private fun close() {
        late = false
        wanted = null
        painting?.cancel()
        freshDue?.cancel()
        fresh = null
        shut()
    }

    private fun shut(goodbye: () -> Unit = session::close) {
        listOf(songDue, stepDue, deadline, oldDue).forEach { it?.cancel() }
        unopened.values.forEach { it.timer.cancel() }
        unopened.clear()
        songDue = null
        deadline = null
        val was = up
        up = false
        posted = null
        postedOf = null
        words = null
        shown = null
        card.value = OnCard()
        // last: it may fail, and the card is gone for us all the same
        if (was) goodbye()
    }

    private fun wordsOf(m: Music?): Song = m?.song ?: own.song()

    private fun request(
        s: CarScene,
        m: Music?,
    ): CoverRequest {
        val now = nowS()
        val cover = s.choices.cover(s.config).let { c -> s.facts.shape?.let { c.copy(shape = it) } ?: c }
        val pump = PumpCard.nextChangeAt(PumpCard.forCard(s.pump, now, s.treatments, s.config.pumpParams()), now)
        return CoverRequest(
            glucose = s.glucose.drawn(),
            treatments = s.treatments,
            pump = s.pump,
            config = s.config,
            stored = s.stored,
            older = s.older,
            cover = cover,
            song = m?.song,
            faces = s.facts.faces,
            step = listOfNotNull(s.glucose.nextCardChangeAt(now), pump).minOrNull().takeIf { s.letter == null },
            oldAt = s.glucose.valueOldAt(now).takeIf { s.letter == null },
            written = ClockText.signature() + Locale.getDefault(),
            letter = s.letter,
        )
    }

    /** Waits for the car to open [address]: everything else here only knows what was posted. */
    private fun watchOpened(
        address: Uri,
        oldAt: Long?,
    ) {
        Log.d(CAR_TAG, "cover ${address.short} posted, reading ${readingAge()} s old")
        val timer =
            scope.launch {
                delay(OPENED_WITHIN_MS)
                val newest = address == unopened.keys.last()
                Log.d(CAR_TAG, "cover ${address.short} not opened after 10 s${if (newest) "" else ", replaced"}")
                if (newest && !saidUnopened) {
                    saidUnopened = true
                    log("the car hasn't opened the cover's address")
                }
                delay(PictureAge.GRACE_S * 1000 - OPENED_WITHIN_MS)
                Log.d(CAR_TAG, "cover ${address.short} not opened after 30 s, nor any later one")
            }
        unopened[address] = Posted(oldAt, timer)
        // the shelf has only the newest two: an older one can't be opened any more
        while (unopened.size > MemoryShelf.KEPT) {
            val (oldest, cover) = unopened.entries.first()
            if (cover.timer.isActive) break
            unopened.remove(oldest)
        }
    }

    /**
     * The car has [address]'s picture: what was posted before it doesn't matter any more. It doesn't say that our card is in front: Android
     * Auto opens ours beside the music's own card too. Only that what it holds is new.
     */
    private fun opened(address: Uri) =
        guarded {
            val cover = unopened[address] ?: return@guarded
            val before = unopened.keys.takeWhile { it != address } + address
            before.forEach { unopened.remove(it)?.timer?.cancel() }
            holds(cover.oldAt)
            if (fresh != Fresh.Leaving) return@guarded
            // the old number is gone from it: nothing needs to be replaced
            freshDue?.cancel()
            fresh = null
            look()
        }

    /** The car holds a number that is old from [oldAt] on, s; null = none. A cover posted in that second has some more to be opened. */
    private fun holds(oldAt: Long?) {
        oldDue?.cancel()
        oldDue =
            oldAt?.let { at ->
                scope.launch {
                    delay((at - nowS()).coerceAtLeast(0) * 1000 + OPENED_WITHIN_MS)
                    guarded(::stepBack)
                }
            }
    }

    private fun readingAge(): Long? {
        val latest = scene?.glucose?.latest ?: return null
        return nowS() - latest.t.epochSecond
    }

    /** Whatever fails here closes the card and ends there: the alerts ring in this process. */
    @Suppress("TooGenericExceptionCaught")
    private inline fun guarded(work: () -> Unit) {
        try {
            work()
        } catch (e: Throwable) {
            Survived.report("car card", e)
            runCatching(::close).onFailure { Survived.report("car card", it) }
        }
    }

    companion object {
        /** How long a new song's title waits for its picture, ms. */
        const val SONG_WAIT_MS = 300L

        /** A cover that the car would open is open by then, also on a very busy phone (2.7 s at most on the bench), ms. */
        const val OPENED_WITHIN_MS = 10_000L

        /**
         * How long there is no card of ours after one with an old number ended, ms. Android Auto keeps an ended session's card for 3 s, and
         * a new session of the same app takes that card over.
         */
        const val FORGET_MS = 4_000L

        /** How long the new card says "paused": Android Auto has listed it by then, ms. */
        const val PAUSED_MS = 3_000L

        /** A timer never comes before the second it waits for, ms. */
        private const val STEP_SLACK_MS = 500L

        /** Stands for a music session where there is none. */
        private val OWN = Any()
    }
}

/** There is something to show in this car: a glucose value, or the check's letter. */
internal val CarScene.mayStand: Boolean get() = facts.shows || letter != null

/** The monitoring service runs. */
internal val CarScene.monitoring: Boolean get() = glucose.service == ServiceState.Running

/** What a card draws of it, and nothing that changes without the picture: not the alerts, the link's or the source's heartbeat. */
internal fun GlucoseState.drawn() =
    GlucoseState(
        spec = spec,
        latest = latest,
        recent = recent,
        sensor = sensor,
        // LibreView's maintenance stands in the value's place
        source = source.takeIf { it.maintenance != null } ?: SourceStatus.NotStarted,
        alerts = AlertUiState(),
        link = null,
        name = name,
    )

/** Another person's or source's glucose than [before], or none any more: [before] may not stand a moment longer. */
private fun CoverRequest.isOfAnother(before: CoverRequest): Boolean =
    glucose.spec != before.glucose.spec ||
        glucose.name != before.glucose.name ||
        (glucose.latest == null && before.glucose.latest != null)

/** A song without glucose: its own cover on both pictures, or a dark one. */
internal fun plainPictures(
    song: Song,
    shelf: CoverShelf,
): CarPictures = (song.cover ?: DARK).let { CarPictures(shelf.put(it), it, accent = null) }

/** Where a song has no cover: the card's own dark ground, nothing on it. */
internal val DARK: Bitmap by lazy {
    Bitmap.createBitmap(DARK_PX, DARK_PX, Bitmap.Config.ARGB_8888).apply { eraseColor(GraphPalette.DARK.bg) }
}

private const val DARK_PX = 64
