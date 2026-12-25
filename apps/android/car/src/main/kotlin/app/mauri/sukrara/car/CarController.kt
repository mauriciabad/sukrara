// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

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
    /** The bench's letter; null = none. */
    val letter: Char? = null,
)

/** What the car shows of Sukrara now: neither = nothing. */
data class OnCard(
    /** The package of the music app whose card has the glucose. */
    val music: String? = null,
    val own: Boolean = false,
    /** *Sukrara's card* is wanted, and can't stand: nobody knows whom the media keys would be taken from ([MusicWatch.wakes]). */
    val ownWaits: Boolean = false,
    /** A card of ours has just ended, and the next one comes within seconds ([CardLife.restsMs]). */
    val soon: Boolean = false,
)

/**
 * Turns what is known ([scene], the music) into Sukrara's card in the car: [CarCard.of] says which, [PlayPosts] what it says, and
 * here is when. Everything runs on the one car thread, [scope]'s; nothing here waits for a drawing before it passes on what the
 * music says.
 *
 * An old value never looks current: a picture is drawn again at its own next step, and a picture that is due and hasn't come after
 * [PictureAge.GRACE_S] closes the card, whatever the reason ([tooLate]). Whose glucose it is changes: the picture goes before the
 * next one is drawn. A card that isn't in front keeps the last picture that the car opened of it: once the number on that one is struck
 * everywhere else, or is another person's, the card is replaced ([stepBack], docs/58 "A card that was swiped away"). On a screen that the
 * car draws itself the song's own title takes a number away, and that goes out with every picture that has none ([WheelNumber]).
 */
@Suppress("TooManyFunctions")
internal class CarController(
    private val scope: CoroutineScope,
    private val life: CardLife,
    private val watch: MusicWatch,
    private val remote: MusicRemote,
    private val painter: CoverPainter,
    private val shelf: CoverShelf,
    private val wheel: WheelMemory,
    private val access: () -> Boolean,
    /** *Sukrara's card*'s own words, in the phone's language now. */
    private val own: () -> Song,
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

    /** What the music said as that was posted: the same, but for a card that begins [behind]. */
    private var passed: Play? = null

    /** The song whose words are on the card. */
    private var words: Song? = null

    /** The picture asked for last, and the one with glucose (or a letter) that is up. */
    private var wanted: CoverRequest? = null
    private var shown: CoverRequest? = null

    private var painting: Job? = null

    /** A new song waits for its picture. */
    private var songDue: Job? = null

    /** The song whose cover is on its way: nothing is drawn or said of it until that is here, or late ([waits]). */
    private var awaited: Song? = null
    private var coverDue: Job? = null

    /** The music session that gave a cover's address and no cover in time: its songs aren't waited for. */
    private var addressOnly: Any? = null

    /** The picture's own next step. */
    private var stepDue: Job? = null

    /** A picture was asked for and isn't up yet. */
    private var deadline: Job? = null

    /** The covers posted since the last one the car opened, oldest first, each with the timer that says in the log that it isn't opened. */
    private val unopened = LinkedHashMap<Uri, Job>()
    private var saidUnopened = false

    /** The glucose that the car holds may stand there until then, s, wherever the card is ([timeHeld]); null = there is none to time. */
    private var heldUntil: Long? = null
    private var oldDue: Job? = null

    /** The card is about to go, with the song's own cover on: should the car open that, or any other, it stays. */
    private var leaving: Job? = null

    /** Waits until a new card may begin. */
    private var restDue: Job? = null

    /**
     * The next card begins out of sight: it says "paused" at first, whatever the music does. Then Android Auto goes on counting the
     * music's own card as the one that plays, and brings nothing to the front, also not when ours says the truth.
     */
    private var behind = false
    private var behindDue: Job? = null

    /** The music has just started: the list of players is due ([toFront]). */
    private var frontDue: Job? = null

    /** Without music: what our session must give back ([MusicWatch.wakes]), asked once for as long as *Sukrara's card* stands. */
    private var way: KeyWay? = null

    private val card = MutableStateFlow(OnCard())

    val onCard: StateFlow<OnCard> = card.asStateFlow()

    init {
        scope.launch { shelf.held.collect(::opened) }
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
            if (now.cover != null && addressOnly == m.session) addressOnly = null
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
                shows = s.facts.shows,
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
        if (leaving != null || rests()) return
        if (!late) stand(m)
        val waits = waits(m)
        val next = request(s, m)
        if (next == shown) {
            // also after a step's timer that came a moment early
            settle(next)
            return
        }
        if (next == wanted) return
        if (shown?.let { it.hasGlucose && next.glucose.isOfAnother(it.glucose) } == true) plain()
        wanted = next.takeIf { !waits }
        painting?.cancel()
        if (!waits) painting = scope.launch { painted(next, painter.paint(next)?.let { written(it, m?.song) }) }
        if (deadline == null) {
            deadline =
                scope.launch {
                    delay(PictureAge.GRACE_S * 1000)
                    deadline = null
                    guarded(::tooLate)
                }
        }
        // the title doesn't wait for long; running already, it takes the newest song
        if (!waits && !late && words != wordsOf(m) && songDue == null) {
            songDue =
                scope.launch {
                    delay(SONG_WAIT_MS)
                    songDue = null
                    guarded { if (up) plain() }
                }
        }
    }

    /**
     * [m]'s song has only its cover's address, and the cover itself may come at any moment. A car may keep the first picture that it gets
     * with a title, behind the wheel, so no dark one goes out meanwhile: the card keeps the song before. The wait counts from the song,
     * whatever else changes.
     */
    private fun waits(m: Music?): Boolean {
        val song = m?.song?.takeIf { it.coverComes && m.session != addressOnly }
        if (song != awaited) {
            coverDue?.cancel()
            coverDue = null
            awaited = song
        }
        if (song != null && coverDue == null) {
            songDue?.cancel()
            songDue = null
            coverDue =
                scope.launch {
                    delay(COVER_WAIT_MS)
                    coverDue = null
                    awaited = null
                    addressOnly = m.session
                    look()
                }
        }
        return song != null
    }

    /** The last card ended a moment ago, and Android Auto may have it still: the next one waits, and nothing is drawn for it yet. */
    private fun rests(): Boolean {
        val ms = if (up) 0 else life.restsMs()
        if (ms == 0L) return false
        card.value = OnCard(soon = true)
        if (restDue == null) {
            restDue =
                scope.launch {
                    delay(ms)
                    restDue = null
                    look()
                }
        }
        return true
    }

    /** The card is up and says what the music says. */
    private fun stand(m: Music?) {
        val of = m?.session ?: OWN
        val goesOn = if (!up || of != postedOf) life.open(if (m == null) way?.keys else m.keys, remote) else true
        up = true
        val play = m?.play ?: Play.OWN
        if (of != postedOf || play != passed) post(of, play, goesOn)
        timeHeld()
    }

    /** The card has a song, and only from its first on the car lists it: so long a card that begins [behind] says "paused". */
    private fun listed() {
        if (!behind || behindDue != null) return
        behindDue =
            scope.launch {
                delay(PAUSED_MS)
                behindDue = null
                behind = false
                // said again, as it is now
                passed = null
                look()
            }
    }

    /** [goesOn] = the car had this card before, also one that was saying goodbye. */
    private fun post(
        of: Any,
        play: Play,
        goesOn: Boolean = true,
    ) {
        val said = if (behind) play.paused(SystemClock.elapsedRealtime()) else play
        // a card that begins as the music plays needs nothing: it is new on the list, and first
        val starts = said.active && goesOn && (of != postedOf || passed?.active == false)
        PlayPosts.after(posted, postedOf, of, said).forEach(life::post)
        posted = said
        postedOf = of
        passed = play
        if (starts) toFront()
    }

    /**
     * The music started, and our card was there before. Android Auto puts the player that started last in front, but takes the order from
     * Android's list, and nobody is told that as a player starts. In a car that connects first and plays then, our card was listed
     * "paused", and stayed behind the music's own for the whole drive (#403). So the list is told again, once ours has started. Android Auto
     * takes the new order, but looks at it only as a player says something: ours says once more that it plays, and again for a busy phone.
     */
    private fun toFront() {
        frontDue?.cancel()
        frontDue =
            scope.launch {
                delay(FRONT_MS)
                guarded { if (up && posted?.active == true) life.listAgain() }
                for (ms in SAID_AGAIN_MS) {
                    delay(ms)
                    guarded(::sayAgain)
                }
            }
    }

    private fun sayAgain() {
        val said = posted?.takeIf { up && it.active }?.saidAt(SystemClock.elapsedRealtime()) ?: return
        life.post(said)
        posted = said
    }

    /** Behind the wheel a number goes out only once its title is written down: also a Sukrara that ends right after it knows then. */
    private suspend fun written(
        covers: Covers,
        song: Song?,
    ): Covers = if (covers.wheel == null || wheel.keep(covers.wheel.mark)) covers else covers.withoutWheel(song)

    private fun Covers.withoutWheel(song: Song?) = Covers(address, song?.cover ?: DARK, accent)

    private fun painted(
        r: CoverRequest,
        drawn: Covers?,
    ) = guarded {
        if (r != wanted) return@guarded
        if (drawn == null) {
            // the next look asks again; the deadline goes on
            wanted = null
            if (up) plain()
            return@guarded
        }
        if (rests()) {
            // asked again when the card may begin
            wanted = null
            return@guarded
        }
        val m = music.takeIf { r.song != null }
        late = false
        stand(m)
        // a slow drawing: the number may be old by now
        val covers = if (drawn.wheel != null && nowS() >= drawn.wheel.mark.until) drawn.withoutWheel(r.song) else drawn
        val stamp = covers.wheel?.stamp ?: r.letter?.toString()
        val pictures = CarPictures(shelf.put(covers.address, r), covers.bitmap, covers.accent, stamp)
        val song = wordsOf(m)
        life.post(song, pictures)
        listed()
        words = song
        shown = r
        card.value = if (r.hasGlucose) OnCard(m?.app, own = m == null) else OnCard()
        settle(r)
        watchOpened(pictures.address)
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

    /** The glucose off, the song's own cover on, now. One that the car hasn't opened yet is taken from it too. */
    private fun plain() {
        // while the next song waits for its cover, the card has the one before
        val song = words.takeIf { awaited != null } ?: wordsOf(music.takeIf { postedOf != OWN })
        shelf.takeGlucose()
        val pictures = plainPictures(song, shelf)
        life.post(song, pictures)
        listed()
        words = song
        shown = null
        stepDue?.cancel()
        card.value = OnCard()
        watchOpened(pictures.address)
    }

    /** A picture that is due didn't come: the music's own card is better than an old value. */
    private fun tooLate() {
        if (!late) log("card closed: no picture in time")
        late = true
        // the car hasn't opened the last cover, so another card is in front, and stays there
        val hidden = unopened.isNotEmpty()
        shut()
        behind = behind || hidden
        // painted again later, it comes back
        if (painting?.isActive != true) wanted = null
    }

    /**
     * The car holds a number of ours that every other surface strikes through by now, or another person's, and hasn't opened a newer cover:
     * another card is in front, and nobody can change the picture there. Ours goes, and the picture with it. First it gets the song's own
     * cover, and goes on as it was: if the car opens that, nothing is replaced ([opened]).
     */
    private fun stepBack() {
        Log.d(CAR_TAG, "card holds an old number")
        if (scene?.facts?.replaces != true) return
        listOf(painting, songDue, deadline).forEach { it?.cancel() }
        songDue = null
        deadline = null
        wanted = null
        plain()
        leaving =
            scope.launch {
                delay(CardLife.GOODBYE_MS)
                leaving = null
                guarded(::replace)
            }
    }

    /** The old card ends now, and the next one begins behind the one in front. */
    private fun replace() {
        log("Sukrara's card in the car begins again, out of sight: it held an old picture")
        shut(life::drop)
        behind = true
        scene?.let(::update)
    }

    private fun close() {
        late = false
        wanted = null
        painting?.cancel()
        leaving?.cancel()
        leaving = null
        shut()
        behind = false
    }

    private fun shut(goodbye: () -> Unit = life::close) {
        listOf(songDue, coverDue, stepDue, deadline, oldDue, restDue, behindDue, frontDue).forEach { it?.cancel() }
        unopened.values.forEach { it.cancel() }
        unopened.clear()
        songDue = null
        deadline = null
        restDue = null
        behindDue = null
        coverDue = null
        awaited = null
        heldUntil = null
        val was = up
        up = false
        posted = null
        postedOf = null
        passed = null
        words = null
        shown = null
        card.value = OnCard()
        // last: it may fail, and the card is gone for us all the same
        if (was) goodbye()
    }

    private fun wordsOf(m: Music?): Song = m?.song ?: own()

    private fun request(
        s: CarScene,
        m: Music?,
    ): CoverRequest {
        val now = nowS()
        val cover = s.choices.cover(s.config).let { c -> s.facts.shape?.let { c.copy(shape = it) } ?: c }
        val pump = PumpCard.nextChangeAt(PumpCard.forCard(s.pump, now, s.treatments, s.config.pumpParams()), now)
        // only over music: its own card, with the song's own title, takes a number away also when Sukrara ends without a word
        val overMusic = s.choices.wheel && s.facts.shows && m != null && s.letter == null
        val number = if (overMusic) WheelRule.of(s.glucose, now, wheel.last) else null
        return CoverRequest(
            glucose = s.glucose.drawn(),
            treatments = s.treatments,
            pump = s.pump,
            config = s.config,
            stored = s.stored,
            older = s.older,
            cover = cover,
            song = m?.song,
            faces = CarFaces.of(s.facts.way, wheel = number != null),
            wheel = number,
            step = listOfNotNull(s.glucose.nextCardChangeAt(now), pump, number?.mark?.until).minOrNull().takeIf { s.letter == null },
            oldAt = s.glucose.valueOldAt(now).takeIf { s.letter == null },
            written = ClockText.signature() + Locale.getDefault(),
            letter = s.letter,
        )
    }

    /** Says in the bench's log whether the car opens [address]. */
    private fun watchOpened(address: Uri) {
        Log.d(CAR_TAG, "cover ${address.short} posted, reading ${readingAge()} s old")
        unopened[address] =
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
        // the shelf has only the newest two: an older one can't be opened any more
        while (unopened.size > MemoryShelf.KEPT) {
            val (oldest, timer) = unopened.entries.first()
            if (timer.isActive) break
            unopened.remove(oldest)
        }
    }

    /** The car has [cover]'s picture: what was posted before it doesn't matter any more. */
    private fun opened(cover: HeldCover?) =
        guarded {
            val address = cover?.address ?: return@guarded
            if (address in unopened) {
                val before = unopened.keys.takeWhile { it != address } + address
                before.forEach { unopened.remove(it)?.cancel() }
            }
            timeHeld()
            // the old number is gone from it: nothing needs to be replaced
            leaving?.let {
                it.cancel()
                leaving = null
                look()
            }
        }

    /**
     * How long what the car holds may stand there, wherever the card is: a number until it is struck everywhere, another person's or
     * source's glucose no longer than now. Then the car has [OPENED_WITHIN_MS] for a newer cover ([stepBack]).
     */
    private fun timeHeld() {
        val held = shelf.held.value
        val theirs = held?.glucose?.let { scene?.glucose?.isOfAnother(it) } == true
        val until =
            when {
                !up || held == null -> null
                theirs -> nowS().let { now -> minOf(heldUntil ?: now, now) }
                else -> held.oldAt
            }
        // the same: its timer runs, or has run
        if (until == heldUntil) return
        heldUntil = until
        oldDue?.cancel()
        oldDue =
            until?.let { at ->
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

        /** How long a song that has only its cover's address waits for the cover, ms: Spotify's came after 0.3 and 1.5 s (a real car, #403). */
        const val COVER_WAIT_MS = 4_000L

        /** A cover that the car would open is open by then, also on a very busy phone (2.7 s at most on the bench), ms. */
        const val OPENED_WITHIN_MS = 10_000L

        /** How long a card that begins out of sight says "paused": Android Auto has listed it by then, ms. */
        const val PAUSED_MS = 3_000L

        /** Android has put a session that says "playing" at the top of its list by then: it hears that on another thread, ms. */
        const val FRONT_MS = 200L

        /** After that, how long until our card says again that it plays, ms: a real car had the new list after 30 ms. */
        val SAID_AGAIN_MS = listOf(300L, 1_500L)

        /** A timer never comes before the second it waits for, ms. */
        private const val STEP_SLACK_MS = 500L

        /** Stands for a music session where there is none. */
        private val OWN = Any()
    }
}

/** There is something to show in this car: a glucose value, or the bench's letter. */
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
private fun GlucoseState.isOfAnother(before: GlucoseState): Boolean =
    spec != before.spec || name != before.name || (latest == null && before.latest != null)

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
