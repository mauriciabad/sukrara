// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Our icons' range colour as a colour filter of their own (#118): System UI's Compose `StatusBarIcon` hands every
 * icon a `BlendModeColorFilter`; the module draws ours with a new one in the range colour and leaves System UI's
 * untouched, so no other icon can ever take Sukrara's colour, also if System UI starts sharing one filter between
 * icons. Plain reflection over the filter's class, so the JVM tests run it on classes of the same shapes.
 *
 * Three shapes (#237): Compose's own, a constructor `(color: Long, blendMode: Int, …)` as Kotlin compiles Compose's
 * value classes (any further parameter takes the platform filter when it can, else null: Kotlin's constructor
 * marker); what R8 leaves in an optimized System UI (the Android 17 emulator's), the abstract `ColorFilter` merged
 * into it: a constructor that takes only the platform filter, with the colour and the mode set afterwards on its
 * `long` and `int` fields (they make its `equals`, so Compose sees the new filter); and what R8 leaves on the owner's
 * Pixel (Android 17, read from its `SystemUIGoogle.apk`): **no constructor at all**, R8 inlined it, so System UI
 * allocates the class and runs `ColorFilter`'s `(platform filter)` constructor itself, then sets the two fields. That
 * one is built the same way: allocated without a constructor ([Allocate]), the superclass's platform-filter field set,
 * then the colour and the mode.
 */
class TintFilter private constructor(
    /** Null = R8 inlined it: the filter is allocated and [nativeField] set instead. */
    private val constructor: Constructor<*>?,
    private val blendMode: Field?,
    /** The merged shapes' colour field; null = the colour and the mode are the constructor's first two parameters. */
    private val colorField: Field?,
    private val nativeType: Class<*>,
    /** The inlined shape's platform filter, a field of the superclass (`ColorFilter.nativeColorFilter`). */
    private val nativeField: Field? = null,
    private val filterClass: Class<*>? = null,
) {
    /** The filter takes the platform filter (else Compose builds its own from the colour and the mode). */
    val takesNative: Boolean get() = nativeField != null || constructor?.parameterTypes?.any { it.isAssignableFrom(nativeType) } == true

    /**
     * The colour System UI tints this icon with (#284: the ink of the bar it is drawn on, light or dark whatever the
     * theme), or null when it isn't an sRGB colour this can read.
     */
    fun colorOf(original: Any): Int? =
        runCatching {
            val field = inkField ?: return@runCatching null
            unpacked(field.getLong(original))
        }.getOrNull()

    /** The filter's colour: Compose's packed `Color` (a long field named `color`, else the only long field). */
    private val inkField: Field? =
        colorField ?: (filterClass ?: constructor?.declaringClass)?.let { type ->
            val longs = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.type == Long::class.javaPrimitiveType }
            (longs.firstOrNull { it.name == "color" } ?: longs.singleOrNull())?.apply { isAccessible = true }
        }

    /** A new filter in [argb] with [original]'s blend mode and [native] (the platform filter) where it is taken. */
    fun make(
        original: Any,
        argb: Int,
        native: Any,
    ): Any {
        val mode = blendMode?.getInt(original) ?: SRC_IN
        val inArgs = colorField == null
        val made =
            if (constructor == null) {
                Allocate.instance(checkNotNull(filterClass)).also { checkNotNull(nativeField).set(it, native) }
            } else {
                val args =
                    constructor.parameterTypes.mapIndexed { i, type ->
                        when {
                            inArgs && i == 0 -> packed(argb)
                            inArgs && i == 1 -> mode
                            type.isAssignableFrom(nativeType) -> native
                            else -> null
                        }
                    }
                constructor.newInstance(*args.toTypedArray())
            }
        if (!inArgs) {
            colorField.setLong(made, packed(argb))
            blendMode?.setInt(made, mode)
        }
        return made
    }

    companion object {
        /** Compose's `BlendMode.SrcIn`, when the original's mode can't be read. */
        const val SRC_IN = 5

        /** Compose's packed sRGB colour of [argb]: ARGB in the high 32 bits. */
        fun packed(argb: Int): Long = (argb.toLong() and 0xFFFFFFFFL) shl 32

        /** [packed]'s inverse: the ARGB of a packed sRGB colour (colour space id 0 in the low 6 bits), else null. */
        fun unpacked(color: Long): Int? = if (color and 0x3FL == 0L) (color ushr 32).toInt() else null

        /**
         * How to build [filterClass] (`androidx.compose.ui.graphics.BlendModeColorFilter`) with [nativeType]
         * (`android.graphics.ColorFilter`), or null when it has neither shape. Compose's shape first, preferring a
         * constructor that takes the platform filter, then the fewest parameters; else R8's merged one.
         */
        fun of(
            filterClass: Class<*>,
            nativeType: Class<*>,
        ): TintFilter? {
            val long = Long::class.javaPrimitiveType
            val int = Int::class.javaPrimitiveType
            val fields = filterClass.declaredFields.filter { !Modifier.isStatic(it.modifiers) }

            fun field(
                type: Class<*>?,
                name: String,
            ): Field? =
                fields
                    .filter { it.type == type }
                    .let { f -> f.firstOrNull { it.name == name } ?: f.singleOrNull() }
                    ?.apply { isAccessible = true }
            val mode = field(int, "blendMode")
            val shaped =
                filterClass.declaredConstructors.filter { c ->
                    val p = c.parameterTypes
                    p.size >= 2 && p[0] == long && p[1] == int && p.drop(2).none { it.isPrimitive }
                }
            val chosen =
                shaped.minWithOrNull(
                    compareBy<Constructor<*>> { c -> if (c.parameterTypes.drop(2).any { it.isAssignableFrom(nativeType) }) 0 else 1 }
                        .thenBy { it.parameterCount },
                )
            if (chosen != null) return TintFilter(chosen.apply { isAccessible = true }, mode, null, nativeType)
            // R8's merged shape: (platform filter) only, the colour on a field of its own
            val color = field(long, "color") ?: return null
            val merged =
                filterClass.declaredConstructors.firstOrNull { c ->
                    c.parameterTypes.isNotEmpty() && c.parameterTypes.all { it.isAssignableFrom(nativeType) }
                }
            if (merged != null) return TintFilter(merged.apply { isAccessible = true }, mode, color, nativeType)
            // R8's inlined shape: no constructor that takes anything, the platform filter on the superclass
            if (filterClass.declaredConstructors.any { it.parameterCount > 0 }) return null
            val native =
                generateSequence(filterClass.superclass) { it.superclass }
                    .flatMap { it.declaredFields.asSequence() }
                    .firstOrNull { !Modifier.isStatic(it.modifiers) && it.type.isAssignableFrom(nativeType) }
                    ?.apply { isAccessible = true } ?: return null
            if (!Allocate.available) return null
            return TintFilter(null, mode, color, nativeType, native, filterClass)
        }
    }
}

/**
 * An instance of a class without running a constructor of its own: what System UI's own code does for a filter whose
 * constructor R8 inlined (`new-instance`, then the superclass's constructor). `sun.misc.Unsafe.allocateInstance`, on
 * ART as on the JVM (Gson's way); the fields are then set by reflection.
 */
internal object Allocate {
    private val unsafe: Any? =
        runCatching {
            val c = Class.forName("sun.misc.Unsafe")
            c.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        }.getOrNull()
    private val allocate: Method? =
        unsafe?.let {
            runCatching {
                it.javaClass.getMethod(
                    "allocateInstance",
                    Class::class.java,
                )
            }.getOrNull()
        }

    val available: Boolean get() = allocate != null

    fun instance(type: Class<*>): Any = checkNotNull(allocate).invoke(unsafe, type)
}

/**
 * Compose's `Image(painter, contentDescription: String?, modifier, alignment, contentScale, alpha, colorFilter,
 * composer, changed, default)` as compiled: ten parameters, the description a `String`, the colour filter one that
 * takes [TintFilter]'s class. Declared `ColorFilter` in Compose itself, `BlendModeColorFilter` in a System UI whose R8
 * merged the two (#237); the other types R8 narrows too (`ContentScale`), so they aren't checked.
 */
object ImageShape {
    fun matches(
        m: Method,
        filterClass: Class<*>,
    ): Boolean =
        m.name == "Image" &&
            m.parameterCount == 10 &&
            m.parameterTypes[1] == String::class.java &&
            m.parameterTypes[6].isAssignableFrom(filterClass)
}
