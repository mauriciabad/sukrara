// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.ComponentName
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.graph.CarCover
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Whether Android Auto shows on a car's screen now (`content://androidx.car.app.connection`, 2 = projection). */
interface CarLink {
    /** From the first answer on, then at each change. null = it failed, twice: no card stands on that, and there may be a car. */
    val connected: Flow<Boolean?>

    /** Asks again: an Android Auto that ended without a word never says that the car is gone. */
    fun look()
}

/**
 * Sukrara's one notification access. Its only implementation is in `:app` (`CarMusicAccess.kt`), the one file of the car's code
 * that names `ListenerAccess`. The access is all that is needed: the listener may be unbound, and no notification is read.
 */
interface MusicAccess {
    /** `integrations.minimed.MiniMedListener`: the component Android knows, never another. */
    val listener: ComponentName

    fun granted(): Boolean

    /** Whether Android refuses it for how Sukrara was installed. */
    fun restriction(): AccessRestriction

    /** Android's page of it. */
    fun openPage()

    /** Sukrara's App info. */
    fun openAppInfo()
}

/**
 * The music on this phone. [play] and [song] come on the car thread, in the order the music app said them, every one: a `StateFlow`
 * would swallow a short pause, and ours would not start after the music's.
 */
interface MusicWatch {
    /** Says the music there is now ([Listener.music]) before it returns; false = Android refuses: no access. */
    fun start(listener: Listener): Boolean

    fun stop()

    /**
     * What our session would take from the phone while there is no music: the way to the app that Android wakes with *play*. Null = it
     * can't be told, or the app has no way that Sukrara could name: then no session of ours may stand without music (docs/58).
     */
    fun wakes(): KeyWay?

    interface Listener {
        /** Other music, or none for [LINGER_MS]. */
        fun music(now: Music?)

        /** Also "paused" for a music app that ended while it played: it can't say it any more. */
        fun play(now: Play)

        fun song(now: Song)
    }

    companion object {
        /** How long a music app may be gone before *Sukrara's card* takes its place, ms: some end their session between songs. */
        const val LINGER_MS = 3_000L
    }
}

/** Where a media key goes when no app has a session; [keys] null = nowhere, so there is nothing to lose. */
data class KeyWay(
    val keys: PendingIntent?,
)

/** A button of the car's card, a key of the wheel or of the headphones. */
sealed interface CarCommand {
    data class Key(
        val event: KeyEvent,
    ) : CarCommand

    data object Play : CarCommand

    data object Pause : CarCommand

    data object Stop : CarCommand

    data object Next : CarCommand

    data object Previous : CarCommand

    data object Forward : CarCommand

    data object Back : CarCommand

    data class SeekTo(
        val ms: Long,
    ) : CarCommand

    data class Button(
        val action: String,
    ) : CarCommand
}

/**
 * Sends a [CarCommand] to the music, at once and on the car thread. Our own session's state never changes from it, only from what the
 * music then says. No command answers an alert (contracts/alerts/SPEC.md §4).
 */
interface MusicRemote {
    /**
     * To the session on the card; without one, only *play* goes on, to the app Android would give the key to
     * (`AudioManager.dispatchMediaKeyEvent`). Never while that app is Sukrara: the key would come back here without end.
     */
    fun send(command: CarCommand)
}

/** Our media session. No sound, no audio focus, no notification, no browser service, no media button receiver. [CardLife] says when. */
interface CardSession {
    /**
     * Makes it if there is none. The car sees it once it has a state and a song. [remote] = where its buttons go from now on. It names no
     * page: Android Auto opens the app whose session it is, Sukrara, whatever a session names (docs/58), and nobody else shows ours.
     *
     * [keys] = what Android sends a media key to once nobody has a session any more. After Sukrara's own alarm Android takes our
     * session for the last one that played, forgets the music app and remembers only what this one names. Without it the headphones'
     * *play* would wake nothing after the drive.
     */
    fun open(
        keys: PendingIntent?,
        remote: MusicRemote,
    )

    fun post(play: Play)

    /** The song's words and both pictures together, so that a new title never stands under the old picture. */
    fun post(
        song: Song,
        pictures: CarPictures,
    )

    /**
     * Has Android tell every app its list of players once more, in today's order, and never fails. It does so by itself when a player comes
     * or goes, not when one starts to play. Our own session stays as it is.
     */
    fun listAgain()

    /** Ends it now, and never fails. */
    fun end()
}

/** What the car gets for a song. [accent] = the range's colour for the play button, null once the value is old. */
data class CarPictures(
    val address: Uri,
    val bitmap: Bitmap,
    val accent: Int?,
    /**
     * What the song's title gets when [bitmap] is anything but the song's own cover, and only then: a car may keep the first picture that
     * it gets with a title ([WheelNumber]). null = the song's own title.
     */
    val stamp: String? = null,
)

/** A [CoverRequest], drawn: the picture for the address and the one for the bitmap ([Faces]). Nobody draws on them again. */
class Covers(
    val address: Bitmap,
    val bitmap: Bitmap,
    val accent: Int?,
    /** The number on [bitmap]; null = there is none, also where one was asked for and the card has words in its place. */
    val wheel: WheelNumber? = null,
)

/** Draws, off the car thread, one at a time. */
interface CoverPainter {
    /** Null = it couldn't: the glucose is taken off the card. */
    suspend fun paint(request: CoverRequest): Covers?
}

/** Everything a cover is drawn from: equal requests draw the same pictures. */
data class CoverRequest(
    /** Only what a card draws of it ([drawn]): a heartbeat isn't a new picture. */
    val glucose: GlucoseState,
    val treatments: List<Treatment>,
    val pump: PumpState,
    val config: GraphConfig,
    /** The stored days before the live window, and before those: a metric over days counts them. */
    val stored: List<Reading>,
    val older: List<GlucosePoint>,
    /** The look, what stands on it, and the form of the address's picture. */
    val cover: CarCover,
    /** Null = Sukrara's own card. */
    val song: Song?,
    val faces: Faces,
    /** The number for the car's own screens, as [faces] has it for the bitmap; null = none. */
    val wheel: WheelNumber?,
    /** When the picture changes next by its age alone, s: the same all through one step of it. */
    val step: Long?,
    /** When its number is struck through everywhere, s (`valueOldAt`); null = it shows none that will be. */
    val oldAt: Long?,
    /** How times and words are written. */
    val written: String,
    /** The bench: this letter on both pictures instead of anything else. */
    val letter: Char? = null,
) {
    /** A glucose value may stand on one of the pictures. */
    val hasGlucose: Boolean get() = letter == null && (faces.address == Face.Glucose || faces.bitmap == Face.Glucose)
}

/** Serves the pictures by address: only the newest two, only to Android Auto. */
interface CoverShelf {
    /** [of] = what [picture] was drawn from; null = the song's own cover, or a dark one. */
    fun put(
        picture: Bitmap,
        of: CoverRequest? = null,
    ): Uri

    /**
     * What the car has of the card that stands: the newest cover it has opened, null = none yet. The only sign of what it took. It
     * doesn't say that our card is in front: Android Auto opens ours beside the music's own card too.
     */
    val held: StateFlow<HeldCover?>

    /** Nothing drawn from a glucose can be opened any more: only a song's own cover. */
    fun takeGlucose()

    /** The card is gone, and what the car had of it. Its last cover, without glucose, can still be opened. */
    fun cardGone()

    fun clear()
}

/** A cover that the car opened. */
class HeldCover(
    val address: Uri,
    private val of: CoverRequest?,
) {
    /** The glucose on it, a letter's isn't one; null = none. */
    val glucose: GlucoseState? get() = of?.takeIf { it.hasGlucose }?.glucose

    /** When its number is struck through everywhere, s; null = it is already, or there is none. */
    val oldAt: Long? get() = of?.takeIf { it.hasGlucose }?.oldAt
}
