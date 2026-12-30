// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.secure.SecretBox
import java.io.File

private val COMMENT = listOf("//", "*", "/*", "import ")

/** The app's own code without its comments: every module's and flavor's, but nothing of the debug build or the tests. */
internal fun appCode(): List<Pair<File, List<String>>> {
    val root = File(System.getProperty("user.dir")).parentFile!!
    val found =
        root
            .walkTopDown()
            .onEnter { dir ->
                dir.name !in setOf("build", "build-logic", ".gradle") &&
                    !(dir.parentFile.name == "src" && Regex("debug|test.*|androidTest").matches(dir.name))
            }.filter { it.extension == "kt" }
            .map { f -> f to f.readLines().filterNot { l -> COMMENT.any { l.trimStart().startsWith(it) } } }
            .toList()
    check(found.any { it.first.name == "AppGraph.kt" } && found.any { it.first.name == "DataModule.kt" }) { "no code in $root" }
    return found
}

/** The Keystore isn't there in a test: what is stored is what is written. */
internal object OpenBox : SecretBox {
    override fun seal(
        alias: String,
        plaintext: ByteArray,
        aad: ByteArray,
    ) = plaintext

    override fun open(
        alias: String,
        sealed: ByteArray,
        aad: ByteArray,
    ) = sealed
}
