// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The range colour goes on a filter of our own (#118): System UI's filter object is never changed. Run on classes of
 * the shapes Kotlin compiles Compose's `BlendModeColorFilter` to (value-class parameters: `long`, `int`).
 */
class TintFilterTest {
    /** android.graphics.ColorFilter's stand-in. */
    open class Native

    class Marker

    /** Compose's: the internal constructor takes the platform filter, the public one builds it. */
    @Suppress("unused")
    class Full private constructor(
        val color: Long,
        val blendMode: Int,
        val native: Native?,
    ) {
        constructor(color: Long, blendMode: Int, native: Native, marker: Marker?) : this(color, blendMode, native)
        constructor(color: Long, blendMode: Int, marker: Marker?) : this(color, blendMode, null as Native?)
    }

    /** What R8 may leave: only the public constructor. */
    class Public(
        val color: Long,
        val blendMode: Int,
        @Suppress("unused") marker: Marker?,
    )

    class Other(
        val color: Int,
    )

    private val red = 0xFFE53935.toInt()

    @Test fun `a new filter in our colour, System UI's left as it was`() {
        val tint = checkNotNull(TintFilter.of(Full::class.java, Native::class.java))
        assertTrue(tint.takesNative)
        val system = Full(TintFilter.packed(0xFFFFFFFF.toInt()), 3, Native(), null)
        val native = Native()
        val ours = tint.make(system, red, native) as Full
        assertNotSame(system, ours)
        assertEquals(TintFilter.packed(red), ours.color)
        assertEquals(3, ours.blendMode) // System UI's mode
        assertSame(native, ours.native)
        // the shared one is untouched
        assertEquals(TintFilter.packed(0xFFFFFFFF.toInt()), system.color)
        assertEquals(3, system.blendMode)
    }

    @Test fun `without the platform filter's constructor Compose builds its own`() {
        val tint = checkNotNull(TintFilter.of(Public::class.java, Native::class.java))
        val ours = tint.make(Public(0, 5, null), red, Native()) as Public
        assertEquals(TintFilter.packed(red), ours.color)
        assertEquals(5, ours.blendMode)
    }

    /**
     * What R8 leaves in Android 17's optimized System UI (#237, read from its APK): Compose's abstract `ColorFilter`
     * merged into this class, one constructor that takes the platform filter, the colour and mode as plain fields.
     */
    @Suppress("unused")
    class Merged(
        val nativeColorFilter: Native,
    ) {
        @JvmField var blendMode: Int = 0

        @JvmField var color: Long = 0
    }

    /** Compose's `Image` as compiled; the merged System UI declares its filter as the filter class itself. */
    @Suppress("unused", "UNUSED_PARAMETER")
    object Images {
        @JvmStatic fun Image(
            painter: Any,
            desc: String?,
            modifier: Any,
            alignment: Any,
            scale: Any,
            alpha: Float,
            filter: Any?,
            composer: Any,
            changed: Int,
            default: Int,
        ) = Unit

        @JvmStatic fun Image(
            painter: Any,
            desc: String?,
            modifier: Any,
            alignment: Any,
            scale: Any,
            alpha: Float,
            filter: Merged?,
            composer: Any,
            changed: Int,
            default: Int,
        ) = Unit

        @JvmStatic fun Image(
            painter: Any,
            desc: String?,
            modifier: Any,
            alignment: Any,
            scale: Any,
            alpha: Float,
            filter: Other?,
            composer: Any,
            changed: Int,
            default: Int,
        ) = Unit
    }

    @Test fun `R8's merged filter class gets our colour on its fields`() {
        val tint = checkNotNull(TintFilter.of(Merged::class.java, Native::class.java))
        assertTrue(tint.takesNative)
        val system = Merged(Native()).apply { blendMode = 3 }
        val native = Native()
        val ours = tint.make(system, red, native) as Merged
        assertNotSame(system, ours)
        assertSame(native, ours.nativeColorFilter)
        assertEquals(TintFilter.packed(red), ours.color)
        assertEquals(3, ours.blendMode)
        assertEquals(0L, system.color)
    }

    /** Compose's abstract `ColorFilter`, kept as the superclass on the owner's Pixel: it holds the platform filter. */
    abstract class Base(
        @JvmField val nativeColorFilter: Native?,
    )

    /**
     * What R8 leaves on the owner's Pixel (Android 17, read from its `SystemUIGoogle.apk`, #237): no constructor of its
     * own (inlined: System UI allocates it and runs `ColorFilter`'s), the colour and mode as plain fields. A JVM class
     * always has one, so this one takes nothing, as the shape's test needs.
     */
    @Suppress("unused")
    class Inlined private constructor() : Base(null) {
        @JvmField var blendMode: Int = 0

        @JvmField var color: Long = 0
    }

    @Test fun `R8's inlined filter class is allocated, its platform filter and colour set`() {
        val tint = checkNotNull(TintFilter.of(Inlined::class.java, Native::class.java))
        assertTrue(tint.takesNative)
        val system = Allocate.instance(Inlined::class.java) as Inlined
        system.blendMode = 3
        system.color = TintFilter.packed(0xFFFFFFFF.toInt())
        val native = Native()
        val ours = tint.make(system, red, native) as Inlined
        assertNotSame(system, ours)
        assertSame(native, ours.nativeColorFilter)
        assertEquals(TintFilter.packed(red), ours.color)
        assertEquals(3, ours.blendMode)
        // the shared one is untouched
        assertEquals(TintFilter.packed(0xFFFFFFFF.toInt()), system.color)
        assertNull(system.nativeColorFilter)
    }

    @Test fun `Image is found whether its filter is declared as ColorFilter or as the filter class`() {
        val found = Images::class.java.declaredMethods.filter { ImageShape.matches(it, Merged::class.java) }
        // the Any one (Compose's ColorFilter stands in) and the Merged one; never another class's
        assertEquals(setOf(Any::class.java, Merged::class.java), found.map { it.parameterTypes[6] }.toSet())
    }

    @Test fun `another shape is no filter`() = assertNull(TintFilter.of(Other::class.java, Native::class.java))

    @Test fun `colours pack as Compose's sRGB`() {
        assertEquals(0xFFE53935L shl 32, TintFilter.packed(red))
        assertEquals(0L, TintFilter.packed(0))
        assertEquals(red, TintFilter.unpacked(TintFilter.packed(red)))
        // another colour space (its id in the low bits) isn't read
        assertNull(TintFilter.unpacked(TintFilter.packed(red) or 7L))
    }

    @Test fun `System UI's ink is read from its filter in every shape (#284)`() {
        val black = 0xFF000000.toInt()
        val full = checkNotNull(TintFilter.of(Full::class.java, Native::class.java))
        assertEquals(black, full.colorOf(Full(TintFilter.packed(black), 5, Native(), null)))
        val merged = checkNotNull(TintFilter.of(Merged::class.java, Native::class.java))
        assertEquals(red, merged.colorOf(Merged(Native()).apply { color = TintFilter.packed(red) }))
        val inlined = checkNotNull(TintFilter.of(Inlined::class.java, Native::class.java))
        val system = (Allocate.instance(Inlined::class.java) as Inlined).apply { color = TintFilter.packed(0xFFFFFFFF.toInt()) }
        assertEquals(0xFFFFFFFF.toInt(), inlined.colorOf(system))
        // not a filter of its shape: unknown, the clock's colour is used then
        assertNull(full.colorOf(Any()))
    }
}
