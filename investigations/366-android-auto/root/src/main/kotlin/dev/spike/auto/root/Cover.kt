// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.lang.reflect.Method

/**
 * The glucose on the cover of whatever plays, only in the car. Every player's metadata reaches Android Auto through
 * Android's public `MediaController`: what `getMetadata` returns, and what a registered `Callback` is told. Both get a
 * copy with the glucose drawn on the cover; the player, the phone's lock screen and the watch keep the real one.
 *
 * Only while a car is connected ([start] … [stop]); before that, and with the switch off, everything passes unchanged.
 */
class Cover(
    private val say: (String) -> Unit,
) {
    private class Listener(
        val controller: WeakReference<MediaController>,
        val callback: WeakReference<MediaController.Callback>,
        val handler: Handler,
    )

    /** What to draw now, or null: leave the cover alone. */
    @Volatile private var drawn: (() -> Look?)? = null

    @Volatile private var disabled = false
    /** The music's one card ([OneCard]): it goes first. */
    var one: OneCard? = null

    private val listeners = ArrayList<Listener>()
    private val hooked = HashSet<Method>()

    /** The last covers drawn: Android Auto asks for the metadata more often than it changes. */
    private val cache =
        object : LinkedHashMap<Any, Bitmap>(8, .75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Any, Bitmap>) = size > 3
        }

    class Look(
        val draw: Draw,
        val snap: Snap,
    )

    fun install(hooks: Hooks) {
        val type = MediaController::class.java
        hooks.after(type.getDeclaredMethod("getMetadata")) { self, _, md -> dress((self as MediaController).packageName, md as? MediaMetadata) }
        val register = type.getDeclaredMethod("registerCallback", MediaController.Callback::class.java, Handler::class.java)
        hooks.before(register) { self, args ->
            val callback = args[0] as? MediaController.Callback
            if (callback != null && callback !is OneCard.Ears) listen(hooks, self as MediaController, callback, args[1] as? Handler)
            args
        }
        hooks.before(type.getDeclaredMethod("unregisterCallback", MediaController.Callback::class.java)) { _, args ->
            synchronized(listeners) { listeners.removeAll { l -> l.callback.get().let { it == null || it === args[0] } } }
            args
        }
        say("cover: MediaController hooked")
    }

    private fun listen(
        hooks: Hooks,
        controller: MediaController,
        callback: MediaController.Callback,
        handler: Handler?,
    ) {
        synchronized(listeners) {
            listeners.removeAll { it.callback.get() == null || it.controller.get() == null }
            val on = handler ?: Looper.myLooper()?.let(::Handler) ?: Handler(Looper.getMainLooper())
            listeners += Listener(WeakReference(controller), WeakReference(callback), on)
        }
        // Android Auto's own override: found by the name Android gives it, in whatever class it is
        var type: Class<*>? = callback.javaClass
        while (type != null && type != MediaController.Callback::class.java) {
            val method = type.declaredMethods.find { it.name == "onMetadataChanged" && it.parameterTypes.contentEquals(arrayOf(MediaMetadata::class.java)) }
            if (method != null) {
                if (synchronized(hooked) { hooked.add(method) }) {
                    hooks.before(method) { self, args -> listOf(dress(playerOf(self), args[0] as? MediaMetadata)) }
                    say("cover: a listener for the player's changes, in ${type.name}")
                }
                return
            }
            type = type.superclass
        }
    }

    private fun playerOf(callback: Any?) =
        synchronized(listeners) { listeners.find { it.callback.get() === callback }?.controller?.get() }?.packageName

    /** Like [stop], for what Android Auto asks from now on. What it already has changes with [refresh]. */
    fun start(look: () -> Look?) {
        if (!disabled) drawn = look
    }

    fun stop() {
        drawn = null
        synchronized(cache) { cache.clear() }
    }

    /** Off until this process ends. */
    fun off() {
        disabled = true
        drawn = null
    }

    /** The song is the same but the glucose isn't: tells Android Auto its metadata again, on its own thread. */
    fun refresh() {
        for (l in synchronized(listeners) { listeners.toList() }) {
            l.handler.post {
                try {
                    val controller = l.controller.get() ?: return@post
                    val callback = l.callback.get() ?: return@post
                    // unregistered meanwhile: it must not hear from us
                    if (synchronized(listeners) { l !in listeners }) return@post
                    controller.metadata?.let(callback::onMetadataChanged)
                } catch (t: Throwable) {
                    say("cover: telling it again failed: $t")
                }
            }
        }
    }

    /** [md] with the glucose on its cover, or [md] itself: no car, switched off, our own lab, nothing playing. */
    fun dress(
        player: String?,
        md: MediaMetadata?,
    ): MediaMetadata? {
        if (md == null || md.containsKey(MARK)) return md
        one?.dress(player, md)?.let { return it }
        val look = drawn?.invoke() ?: return md
        if (player != null && OURS.any(player::startsWith)) return md
        val base = ART.firstNotNullOfOrNull(md::getBitmap)
        if (base == null && md.getText(MediaMetadata.METADATA_KEY_TITLE).isNullOrEmpty()) return md
        val at = System.currentTimeMillis()
        val key = listOf(base?.let { System.identityHashCode(it) to it.generationId }, look.snap, look.snap.old(at), look.snap.gone(at))
        val art = synchronized(cache) { cache[key] } ?: look.draw.cover(base, look.snap, at).also { synchronized(cache) { cache[key] = it } }
        val out = MediaMetadata.Builder(md)
        for (k in ART) out.putBitmap(k, art)
        // or the car would load the player's own picture from its address
        for (k in ADDRESSES) if (md.containsKey(k)) out.putString(k, null)
        say(if (base != null) "cover: drawn on ${player ?: "a player"}'s own" else "cover: ${player ?: "a player"} gives only an address, a dark ground instead")
        return out.putLong(MARK, 1).build()
    }

    companion object {
        /** On what is dressed already: it comes by here twice. */
        const val MARK = "$LAB.DRESSED"
        private val OURS = listOf("dev.spike.auto", "app.mauri.sukrara")
        private val ART = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        private val ADDRESSES =
            listOf(
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
            )
    }
}
