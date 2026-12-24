// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.Context
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Android Auto's switches for the car widgets ("Earth") and the new look they live in ("Cielo"). Google sets them from
 * afar; Android Auto reads each through an object that holds the switch's name. The classes of those objects are the
 * ones [Finder] found on this phone for exactly this Android Auto, and here their getters answer with [wanted] when the
 * object's name is one of these. Nothing is written anywhere: without the module, or after an update of Android Auto,
 * Google's own values are back.
 */
class Flags(
    private val hooks: Hooks,
    private val setup: Setup,
    private val say: (String) -> Unit,
) {
    val wanted: Map<String, Any> = if (setup.widgetsMore) WIDGETS + MORE else WIDGETS

    var installed = false
        private set

    @Volatile private var disabled = false

    /** The String field that holds the name, once one was recognised. */
    @Volatile private var nameField: Field? = null

    fun off() {
        disabled = true
    }

    fun install(
        cl: ClassLoader,
        build: String,
    ) {
        if (setup.flagClasses.isEmpty()) return say("widgets: open the lab on the phone once, so that it finds the class")
        if (setup.flagBuild != build) return say("widgets: Android Auto was updated since: open the lab on the phone once")
        val classes = setup.flagClasses.mapNotNull { name -> runCatching { Class.forName(name, false, cl) }.getOrNull() }
        val getters = classes.flatMap(::getters)
        if (classes.none(::holdsText) || getters.none { it.returnType == Any::class.java }) {
            return say("widgets: ${setup.flagClasses.size} classes, but not of the known shape: left alone")
        }
        var count = 0
        for (g in getters) {
            runCatching { hooks.after(g) { self, _, was -> answer(self, was) } }
                .onSuccess { count++ }
                .onFailure { say("widgets: ${g.declaringClass.name}.${g.name} can't be hooked: $it") }
        }
        installed = count > 0
        say("widgets: $count getters in ${classes.size} classes")
    }

    /** The getter's own answer, or ours: only for a wanted name, and only in place of a value of the same type. */
    fun answer(
        self: Any?,
        was: Any?,
    ): Any? {
        if (disabled || self == null || was == null) return was
        val name = nameOf(self) ?: return was
        val ours = wanted[name] ?: return was
        if (ours.javaClass != was.javaClass) return was.also { say("widgets: $name is a ${was.javaClass.name}: left alone") }
        say("widgets: $name = $ours" + if (was == ours) " already" else " (was ${was.toString().ifEmpty { "empty" }})")
        return ours
    }

    private fun nameOf(self: Any): String? {
        nameField?.let { f -> if (f.declaringClass.isInstance(self)) return f.get(self) as? String }
        var type: Class<*>? = self.javaClass
        while (type != null && type != Any::class.java) {
            for (f in type.declaredFields) {
                if (f.type != String::class.java || Modifier.isStatic(f.modifiers)) continue
                f.isAccessible = true
                val text = f.get(self) as? String ?: continue
                // "Group__switch": the other text is the package it belongs to
                if (NAME.matches(text)) return text.also { nameField = f }
            }
            type = type.superclass
        }
        return null
    }

    companion object {
        private val NAME = Regex("[A-Za-z][A-Za-z0-9]*__[A-Za-z0-9_]+")

        /** The new look, also in a car without a touchscreen, and the widgets in it. */
        val WIDGETS =
            mapOf(
                "CieloFeature__cielo_status" to "system_theme",
                "CieloFeature__cielo_focus_enabled" to true,
                "CieloFeature__earth_enabled" to true,
                "CieloFeature__earth_status" to "CAR.SYS",
            )

        /** Widgets and the other cards mixed. Reported to hide the side card on a 1280 x 720 screen. */
        val MORE =
            mapOf(
                "CieloFeature__use_draggable_dashboard" to true,
                "CieloFeature__earth_dashboard_widget_combo_enabled" to true,
                "CieloFeature__earth_mini_dashboard_card_enabled" to true,
            )

        private fun holdsText(c: Class<*>) =
            generateSequence<Class<*>>(c) { it.superclass }.any { t -> t.declaredFields.any { it.type == String::class.java && !Modifier.isStatic(it.modifiers) } }

        /**
         * What may hand out a switch's value: no arguments, or up to three with a Context among them, and an object or a
         * yes/no as the result. Never one that returns a text: that could be the name itself.
         */
        fun getters(c: Class<*>): List<Method> =
            c.declaredMethods.filter { m ->
                !Modifier.isStatic(m.modifiers) &&
                    !Modifier.isAbstract(m.modifiers) &&
                    !m.isSynthetic &&
                    m.name != "equals" &&
                    m.returnType in listOf(Any::class.java, Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType) &&
                    (m.parameterCount == 0 || m.parameterCount <= 3 && Context::class.java in m.parameterTypes)
            }
    }
}
