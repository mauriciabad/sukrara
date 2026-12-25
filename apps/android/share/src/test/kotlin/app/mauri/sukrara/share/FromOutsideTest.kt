// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.core.model.Survived
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** One message that can't be read is dropped and noted, whatever reading it does; nothing else is caught. */
class FromOutsideTest {
    private val noted = mutableListOf<Pair<String, Throwable>>()
    private val before = Survived.note

    init {
        Survived.note = { what, e -> noted += what to e }
    }

    @After fun putBack() {
        Survived.note = before
    }

    @Test fun aMessageThatIsReadComesThrough() {
        assertEquals("ok", fromOutside("m") { "ok" })
        // what is no message at all isn't a failure: nothing to note
        assertNull(fromOutside<String>("m") { null })
        assertEquals(emptyList<Any>(), noted)
    }

    @Test fun oneThatCannotBeReadIsDroppedAndNoted() {
        fun deeper(n: Int): Int = deeper(n + 1) + 1
        val errors = listOf(IllegalStateException("a word of it"), OutOfMemoryError("one array of it"))
        for (e in errors) assertNull(fromOutside<String>("m") { throw e })
        assertNull(fromOutside("m") { deeper(0) })
        assertEquals(listOf("m", "m", "m"), noted.map { it.first })
        assertEquals(errors, noted.take(2).map { it.second })
        assertEquals(StackOverflowError::class.java, noted.last().second.javaClass)
        assertEquals("ok", fromOutside("m") { "ok" })
    }

    @Test fun aFaultOfOursStillShows() {
        assertThrows(AssertionError::class.java) { fromOutside<String>("m") { throw AssertionError("ours") } }
        assertThrows(NoSuchMethodError::class.java) { fromOutside<String>("m") { throw NoSuchMethodError("ours") } }
        assertEquals(emptyList<Any>(), noted)
    }
}
