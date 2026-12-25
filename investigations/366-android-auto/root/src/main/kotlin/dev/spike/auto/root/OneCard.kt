// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.ContentResolver
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.MediaSessionManager.OnActiveSessionsChangedListener
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.lang.reflect.Method

/** Which of the music's two cards stays in the car: the music app's own, or Sukrara's copy of it. */
enum class Keep {
    PLAYER,
    COPY,
    ;

    companion object {
        fun of(name: String?) = entries.find { it.name.equals(name, ignoreCase = true) }
    }
}

/**
 * One card for the music instead of two. Sukrara posts a player that repeats the music app's, with the glucose on its cover, and Android
 * Auto shows a card for each. Here, inside Android Auto:
 *  - [Keep.PLAYER]: Sukrara's copy leaves the list of players, and the cover that Sukrara drew for it goes onto the music app's own card.
 *    Buttons, browsing, voice and the page behind a tap are the music app's, as without Sukrara. Nothing is drawn here: look, metrics and
 *    ageing are Sukrara's.
 *  - [Keep.COPY]: the music app's player leaves the list and the copy stays. For comparison: Android Auto keeps a card for the last music
 *    app also when that has no player on the list (seen on the bench), so an empty one is expected.
 *
 * Only while both are there. Sukrara's copy gone (switched off, crashed, no car): the list and the covers are the real ones again.
 *
 * Only the cover's *address* changes. The picture itself stays the song's, and that is what a car draws by itself, behind the wheel too:
 * no glucose goes where nobody can take it back (docs/58, "Two screens, two pictures").
 */
class OneCard(
    private val say: (String) -> Unit,
    /** Android Auto shall hear the players' songs again ([Cover.refresh]). */
    private val songsAgain: () -> Unit,
) {
    private class Listener(
        val of: WeakReference<OnActiveSessionsChangedListener>,
        val handler: Handler,
    )

    /** What Sukrara's copy says now. */
    private data class Copy(
        val title: String?,
        val cover: Uri?,
        /** The range's colour for the play button and the progress, by day and by night. */
        val colours: Map<String, Long>,
    )

    @Volatile private var keep: Keep? = null

    @Volatile private var disabled = false

    /** The music app whose card Sukrara repeats, for as long as both are on the list. */
    @Volatile private var player: String? = null

    @Volatile private var copy: Copy? = null

    private val listeners = ArrayList<Listener>()
    private val hooked = HashSet<Method>()

    /** The list as Android gave it last. */
    private var all: List<MediaController> = emptyList()
    private var watched: MediaController? = null

    /** Ours on Sukrara's copy: [Cover] leaves it alone. */
    inner class Ears : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = heard(metadata)
    }

    private val ears = Ears()

    fun install(hooks: Hooks) {
        val type = MediaSessionManager::class.java
        hooks.after(type.getDeclaredMethod("getActiveSessions", android.content.ComponentName::class.java)) { _, _, r -> only(r as List<*>) }
        // one with a Handler, one without, one of the system's with an Executor
        for (m in type.declaredMethods.filter { it.name == "addOnActiveSessionsChangedListener" }) {
            hooks.before(m) { _, args ->
                args.firstNotNullOfOrNull { it as? OnActiveSessionsChangedListener }?.let { listen(hooks, it, args.firstNotNullOfOrNull { a -> a as? Handler }) }
                args
            }
        }
        hooks.before(type.getDeclaredMethod("removeOnActiveSessionsChangedListener", OnActiveSessionsChangedListener::class.java)) { _, args ->
            synchronized(listeners) { listeners.removeAll { l -> l.of.get().let { it == null || it === args[0] } } }
            args
        }
        // whoever opens a player's address with our mark on it gets Sukrara's cover. Each of these calls the next, and any may be the first
        for (m in ContentResolver::class.java.declaredMethods) {
            if (m.name in OPENS && m.parameterTypes.firstOrNull() == Uri::class.java) hooks.before(m) { _, args -> listOf(real(args[0] as? Uri)) + args.drop(1) }
        }
        say("one card: the list of players hooked")
    }

    private fun listen(
        hooks: Hooks,
        listener: OnActiveSessionsChangedListener,
        handler: Handler?,
    ) {
        synchronized(listeners) {
            listeners.removeAll { it.of.get() == null }
            if (listeners.none { it.of.get() === listener }) {
                listeners += Listener(WeakReference(listener), handler ?: Handler(Looper.myLooper() ?: Looper.getMainLooper()))
            }
        }
        var type: Class<*>? = listener.javaClass
        while (type != null) {
            val method = type.declaredMethods.find { it.name == "onActiveSessionsChanged" && it.parameterTypes.contentEquals(arrayOf(List::class.java)) }
            if (method != null) {
                if (synchronized(hooked) { hooked.add(method) }) {
                    hooks.before(method) { _, args -> listOf((args[0] as? List<*>)?.let(::only)) }
                    say("one card: a listener for the list, in ${type.name}")
                }
                return
            }
            type = type.superclass
        }
    }

    /** From the settings; also while the car is connected. */
    fun choose(which: Keep?) {
        if (disabled || which == keep) return
        keep = which
        again()
    }

    /** Off until this process ends. */
    fun off() {
        disabled = true
        keep = null
        again()
    }

    /** Android Auto's list, without the card that goes. */
    private fun only(list: List<*>): List<*> {
        val now = list.filterIsInstance<MediaController>()
        // not from inside the listener that is being told
        if (look(now)) MAIN.post(songsAgain)
        return without(list)
    }

    private fun without(list: List<*>): List<*> {
        val goes =
            when (keep) {
                Keep.PLAYER -> SUKRARA
                Keep.COPY -> player
                null -> null
            }
        return if (player == null || goes == null) list else list.filterNot { (it as? MediaController)?.packageName == goes }
    }

    /** True: what stands on the music app's card changes with it. */
    @Synchronized
    private fun look(now: List<MediaController>): Boolean {
        all = now
        val theirs = now.find { it.packageName == SUKRARA }
        if (theirs?.sessionToken != watched?.sessionToken) {
            watched?.unregisterCallback(ears)
            watched = theirs
            theirs?.registerCallback(ears, MAIN)
            copy = theirs?.metadata?.let(::read)
        }
        return pair()
    }

    /**
     * The first with the song that the copy has. Then it stays, also between two songs, when their titles differ for a moment: else a
     * second card would come and go with each song. *Sukrara's card*, the one without music, repeats nobody's song and stays.
     */
    private fun pair(): Boolean {
        val before = player
        val others = all.filterNot { it.packageName == SUKRARA || it.packageName.startsWith(LABS) }
        player =
            when {
                keep == null || watched == null -> null
                others.any { it.packageName == before } -> before
                else -> copy?.title?.let { t -> others.find { titleOf(it.metadata) == t } }?.packageName
            }
        if (player != before) say(player?.let { "one card: Sukrara repeats $it, ${keep?.name?.lowercase()} stays" } ?: "one card: both are the real ones again")
        return player != before
    }

    /** Sukrara's copy has a new cover or song. */
    private fun heard(metadata: MediaMetadata?) {
        val changed: Boolean
        synchronized(this) {
            copy = metadata?.let(::read)
            changed = pair()
        }
        if (changed) tellList()
        if (changed || player != null && keep == Keep.PLAYER) songsAgain()
    }

    private fun again() {
        synchronized(this) { pair() }
        tellList()
        MAIN.post(songsAgain)
    }

    /** Android tells its list only as a player comes or goes. */
    private fun tellList() {
        for (l in synchronized(listeners) { listeners.toList() }) {
            l.handler.post {
                try {
                    // through the hook above, so with one card less
                    l.of.get()?.onActiveSessionsChanged(synchronized(this) { all.toList() })
                } catch (t: Throwable) {
                    say("one card: telling the list again failed: $t")
                }
            }
        }
    }

    /**
     * [md] of the music app [from] with the address of Sukrara's cover, or null: not ours to change. Only for the same song, so that no
     * song ever has another one's cover.
     *
     * Android Auto loads only addresses of the app they come from (its texts: *Not loading image uri … supplied by …*). So the
     * app's own address stays, with our mark on it, and [real] leads it to Sukrara's.
     */
    fun dress(
        from: String?,
        md: MediaMetadata,
    ): MediaMetadata? {
        val now = copy
        val cover = now?.cover
        if (keep != Keep.PLAYER || from == null || from != player || cover == null || titleOf(md) != now.title) return null
        val its = ADDRESSES.firstNotNullOfOrNull { md.getString(it) }?.let(Uri::parse)?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
        val address = its?.buildUpon()?.appendQueryParameter(MARK, cover.toString())?.build() ?: cover
        say(if (its != null) "one card: Sukrara's cover on $from's card" else "one card: $from gives no address of its own, Sukrara's instead: Android Auto may refuse it")
        return MediaMetadata
            .Builder(md)
            .apply { ADDRESSES.forEach { putString(it, address.toString()) } }
            .apply { now.colours.forEach(::putLong) }
            .putLong(Cover.MARK, 1)
            .build()
    }

    /** The address behind our mark; every other one as it is. */
    private fun real(uri: Uri?): Uri? =
        uri
            ?.takeIf { it.isHierarchical && MARK in it.encodedQuery.orEmpty() }
            ?.getQueryParameter(MARK)
            ?.let(Uri::parse)
            // only ever to Sukrara
            ?.takeIf { it.authority == COVERS }
            ?.also { say("one card: Android Auto opens Sukrara's cover") } ?: uri

    private fun read(md: MediaMetadata) =
        Copy(
            titleOf(md),
            ADDRESSES.firstNotNullOfOrNull { md.getString(it) }?.let(Uri::parse)?.takeIf { it.authority == COVERS },
            COLOURS.filter(md::containsKey).associateWith(md::getLong),
        )

    /** As Sukrara reads it (`songOf` in :car). */
    private fun titleOf(md: MediaMetadata?): String? =
        listOf(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE).firstNotNullOfOrNull { k ->
            md?.getText(k)?.toString()?.takeIf(String::isNotBlank)
        }

    companion object {
        const val SUKRARA = "app.mauri.sukrara"

        /** Sukrara's provider of covers (`CarCoverProvider`), which serves Android Auto alone. */
        const val COVERS = "$SUKRARA.carcover"
        const val MARK = "sukrara_cover"
        private const val LABS = "dev.spike.auto"
        private val MAIN by lazy { Handler(Looper.getMainLooper()) }
        private val OPENS = setOf("openInputStream", "openAssetFileDescriptor", "openTypedAssetFileDescriptor", "openFileDescriptor", "getType")
        /** `androidx.car.app.mediaextensions.MetadataExtras`, as Sukrara's copy has them. */
        val COLOURS = listOf("", "_DARK").map { "androidx.car.app.mediaextensions.KEY_MEDIA_ACCENT_COLOR$it" }
        val ADDRESSES =
            listOf(
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
            )
    }
}
