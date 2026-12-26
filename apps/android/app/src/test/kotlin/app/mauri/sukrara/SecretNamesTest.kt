// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.secure.SecretName
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Every secret the app keeps is one its SecureStore accepts: a name that isn't in [SecretName.ALL] is refused at the first
 * read or write (a follower couldn't join, #155; no Garmin watch ever got the key it signs with, #429). The names are read
 * from the code, every call on a SecureStore, so a new one can't be forgotten here: a list by hand lacked the same name as the
 * store's, and the tests' own store takes any.
 */
class SecretNamesTest {
    private val code = appCode().map { (file, lines) -> file.nameWithoutExtension to lines.joinToString("\n") }

    @Test fun everySecretTheCodeKeepsIsListed() {
        val used = code.filter { (_, text) -> "ecureStore" in text }.flatMap { (file, text) -> namesIn(file, text) }
        assertEquals(SecretName.ALL.toSortedSet(), used.toSortedSet())
    }

    @Test fun theNamesAreFoundHoweverTheyAreGiven() {
        val text =
            """
            class A(private val secure: SecureStore) {
                suspend fun a() = secure.read(ONE)
                suspend fun b() = secure
                    .write(SecretName.JUGGLUCO, x)
                suspend fun c(id: Id) = secure.delete(nameOf(id))
                private suspend fun make(name: String) = secure.exists(name)
                suspend fun d() = make(FOUR)
                const val ONE = "one"
                const val TWO = "two"
                const val THREE = "three"
                const val FOUR = SecretName.SENSOR
                fun nameOf(id: Id) = if (id.a) TWO else THREE
            }
            """.trimIndent()
        assertEquals(setOf("one", SecretName.JUGGLUCO, "two", "three", SecretName.SENSOR), namesIn("A", text).toSet())
        // a name its class is made with: the default, and what another file makes it with
        assertEquals(
            setOf(SecretName.WATCH_KEY, SecretName.PEBBLE_WATCH),
            code
                .filter {
                    it.first == "WatchWrites"
                }.flatMap { namesIn(it.first, it.second) }
                .toSet(),
        )
    }

    /** What the calls on a SecureStore in [text] name. */
    private fun namesIn(
        file: String,
        text: String,
    ): List<String> {
        val stores = Regex("""\b(\w+): SecureStore\b""").findAll(text).map { it.groupValues[1] }.toSet() + "secureStore"
        val call = Regex("""\b(?:${stores.joinToString("|")})\s*\.\s*(?:read|write|delete|exists)\(\s*([\w.]+)(\()?""")
        return call.findAll(text).toList().flatMap { c ->
            val (name, isCall) = c.destructured
            when {
                // a function of this file that picks one: every constant it can give
                isCall.isNotEmpty() -> constants(Regex("""fun $name\([^\n]*""").find(text)?.value.orEmpty())

                isConstant(name) -> listOf(name)

                // a parameter of the function around it: what that one is called with; or a value the class is made with
                else -> given(text, text.substring(0, c.range.first), name).ifEmpty { madeWith(text, name) }
            }.also { check(it.isNotEmpty()) { "$file: the secret's name in ${c.value} can't be read: give it as a constant" } }
                .map { valueOf(it, file, text) }
        }
    }

    private fun isConstant(name: String) = name.substringAfterLast('.').let { it == it.uppercase() }

    private fun constants(line: String) =
        Regex("""\b(?:\w+\.)?[A-Z][A-Z_]+\b""").findAll(line.substringAfter('=', "")).map { it.value }.toList()

    private fun given(
        text: String,
        before: String,
        parameter: String,
    ): List<String> {
        val around = Regex("""fun (\w+)\(\s*$parameter: String""").findAll(before).lastOrNull() ?: return emptyList()
        return Regex("""(?<!fun )\b${around.groupValues[1]}\(\s*([\w.]+)""")
            .findAll(text)
            .map { it.groupValues[1] }
            .filter(::isConstant)
            .toList()
    }

    /** What the class in [text] with the value [parameter] in its constructor is made with: its default, and every place that says one. */
    private fun madeWith(
        text: String,
        parameter: String,
    ): List<String> {
        val made =
            Regex("""(?s)\bclass (\w+)\((?:(?!\n\)).)*?\bval $parameter: String(?: = ([\w.]+))?,""").find(text) ?: return emptyList()
        val (name, default) = made.destructured
        val said = Regex("""\b$name\([^()]*?\b((?:\w+\.)?[A-Z][A-Z_]+)\)""")
        // or a function that makes it with its own parameter: what that one is called with
        val by = Regex("""fun (\w+)\((\w+): String\) =\s+$name\([^()]*\b\2\b""")
        val through =
            code.flatMap { (_, t) ->
                by.findAll(t).toList().flatMap { f ->
                    Regex("""(?<!fun )\b${f.groupValues[1]}\(((?:\w+\.)?[A-Z][A-Z_]+)\)""").findAll(t).map { it.groupValues[1] }
                }
            }
        return listOf(default).filter(String::isNotEmpty) + code.flatMap { (_, t) -> said.findAll(t).map { it.groupValues[1] } } + through
    }

    /** The text of the constant [name], as [file] or the class it names says it. */
    private fun valueOf(
        name: String,
        file: String,
        text: String,
    ): String {
        val owner = name.substringBeforeLast('.', "")
        val there = if (owner.isEmpty()) text else owners(owner.substringBefore('.'))
        val value = Regex("""\bval ${name.substringAfterLast('.')} = ("([^"$]+)"|[\w.]+)""").find(there)
        check(value != null) { "$file: no constant $name" }
        return value.groupValues[2].ifEmpty { valueOf(value.groupValues[1], file, there) }
    }

    private fun owners(name: String): String {
        val here = Regex("""\b(?:object|class) $name\b""")
        return code.map { it.second }.firstOrNull { here.containsMatchIn(it) } ?: error("no $name in the code")
    }
}
