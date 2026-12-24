// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.mauri.sukrara.share.crypto.SdkNostrCrypto
import org.jetbrains.skia.Surface
import java.io.File

/** Which native libraries this machine's Java loads: the database's, Nostr's, Skia and Windows' DPAPI. */
object Natives {
    @JvmStatic
    fun main(args: Array<String>) {
        println("Java ${System.getProperty("java.version")} ${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
        fun check(what: String, block: () -> Any?) = println(runCatching(block).fold({ "ok      $what: $it" }, { "FAILED  $what: $it" }))
        check("nostr-sdk (rust-nostr by JNA)") { SdkNostrCrypto().generate().public.toString().length }
        check("sqlite-bundled") {
            val f = File.createTempFile("probe", ".db")
            BundledSQLiteDriver().open(f.path).use { c -> c.prepare("SELECT sqlite_version()").use { it.step(); it.getText(0) } }
        }
        check("Skia") { Surface.makeRasterN32Premul(8, 8).use { it.canvas.clear(-1); it.width } }
        if ("windows" in System.getProperty("os.name").lowercase()) check("DPAPI") { KeyLock.Dpapi.open(KeyLock.Dpapi.seal(byteArrayOf(1, 2, 3))).toList() }
    }
}
