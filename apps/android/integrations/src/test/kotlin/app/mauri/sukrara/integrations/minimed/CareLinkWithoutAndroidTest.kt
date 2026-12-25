// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream

/**
 * CareLink's part of the MiniMed source runs where there is no Android (the Windows app compiles these files on a plain
 * JVM): read from the compiled classes, from its entry points to every class of Sukrara's they reach.
 */
class CareLinkWithoutAndroidTest {
    private val entries = listOf("CareLinkSource", "CareLinkChannel", "CareLinkTreatments", "MiniMedPumpSource")

    /** Every text in [name]'s constant pool: the classes it uses, its signatures and its source file's name. */
    private fun texts(name: String): List<String>? {
        val bytes = javaClass.classLoader!!.getResourceAsStream("$name.class") ?: return null
        return DataInputStream(bytes.buffered()).use { d ->
            d.skipBytes(8)
            val count = d.readUnsignedShort()
            val out = mutableListOf<String>()
            var i = 1
            while (i < count) {
                when (val tag = d.readUnsignedByte()) {
                    1 -> out += d.readUTF()
                    7, 8, 16, 19, 20 -> d.skipBytes(2)
                    15 -> d.skipBytes(3)
                    3, 4, 9, 10, 11, 12, 17, 18 -> d.skipBytes(4)
                    5, 6 -> d.skipBytes(8).also { i++ }
                    else -> error("$name: constant $tag")
                }
                i++
            }
            out
        }
    }

    private val reached: Map<String, List<String>> by lazy {
        val seen = sortedMapOf<String, List<String>>()
        val todo = ArrayDeque(entries.map { PART + it })
        while (todo.isNotEmpty()) {
            val name = todo.removeFirst()
            if (name in seen) continue
            val t = texts(name) ?: continue
            seen[name] = t
            t.forEach { text -> OURS.findAll(text).forEach { todo += it.groupValues[1] } }
        }
        seen
    }

    @Test
    fun `no class of Android's is reached`() {
        assertTrue("${reached.size} classes", reached.size > 100)
        val found =
            reached.flatMap { (name, texts) ->
                texts
                    .flatMap { ANDROID.findAll(it) }
                    .map { it.groupValues[1] }
                    .filter { it != COMPOSE_MARK }
                    .map { "$name: $it" }
            }
        assertEquals(emptyList<String>(), found)
    }

    /** What a build without Android picks from this folder (apps/windows/logic, `picked`): a file more or less says so here. */
    @Test
    fun `these files of the folder are the whole part`() {
        val files =
            reached
                // a class of its own, not one the compiler made inside another
                .filterKeys { it.startsWith(PART) && '$' !in it }
                .map { (_, texts) -> texts.single { FILE.matches(it) } }
                .distinct()
                .sorted()
        assertEquals(
            listOf(
                "CareLinkAccount.kt",
                "CareLinkChannel.kt",
                "CareLinkSource.kt",
                "CareLinkTimer.kt",
                "CareLinkTreatments.kt",
                "MiniMedPumpSource.kt",
            ),
            files,
        )
    }

    private companion object {
        const val PART = "app/mauri/sukrara/integrations/minimed/"
        val OURS = Regex("(?:^|[L(;\\[])(app/mauri/sukrara/[\\w/$]+)")
        val ANDROID = Regex("(?:^|[L(;\\[])(androidx?/[\\w/$]+)")
        val FILE = Regex("\\w+\\.kt")

        /** The Compose compiler marks every class of a module it runs on; nothing calls it. */
        const val COMPOSE_MARK = "androidx/compose/runtime/internal/StabilityInferred"
    }
}
