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
 * Two shapes (#237): Compose's own, a constructor `(color: Long, blendMode: Int, …)` as Kotlin compiles Compose's
 * value classes (any further parameter takes the platform filter when it can, else null: Kotlin's constructor
 * marker); and what R8 leaves in an optimized System UI (Android 17's), the abstract `ColorFilter` merged into it: a
 * constructor that takes only the platform filter, with the colour and the mode set afterwards on its `long` and `int`
 * fields (they make its `equals`, so Compose sees the new filter).
 */
class TintFilter private constructor(
    private val constructor: Constructor<*>,
    private val blendMode: Field?,
    /** The merged shape's colour field; null = the colour and the mode are the constructor's first two parameters. */
    private val colorField: Field?,
    private val nativeType: Class<*>,
) {
    /** The filter takes the platform filter (else Compose builds its own from the colour and the mode). */
    val takesNative: Boolean get() = constructor.parameterTypes.any { it.isAssignableFrom(nativeType) }

    /** A new filter in [argb] with [original]'s blend mode and [native] (the platform filter) where it is taken. */
    fun make(
        original: Any,
        argb: Int,
        native: Any,
    ): Any {
        val mode = blendMode?.getInt(original) ?: SRC_IN
        val inArgs = colorField == null
        val args =
            constructor.parameterTypes.mapIndexed { i, type ->
                when {
                    inArgs && i == 0 -> packed(argb)
                    inArgs && i == 1 -> mode
                    type.isAssignableFrom(nativeType) -> native
                    else -> null
                }
            }
        val made = constructor.newInstance(*args.toTypedArray())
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
                } ?: return null
            return TintFilter(merged.apply { isAccessible = true }, mode, color, nativeType)
        }
    }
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
