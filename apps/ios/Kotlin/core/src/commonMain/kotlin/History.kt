// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.ReportWindow
import java.io.File
import java.io.Reader
import java.io.StringReader
import java.time.LocalDate
import kotlin.reflect.KClass

// What the JVM's Kotlin has by itself; the files of this package find these instead.
internal typealias Math = java.lang.Math

internal val Any.javaClass: KClass<*> get() = this::class

internal enum class Charsets { UTF_8, US_ASCII, UTF_16LE, UTF_16BE }

internal fun String.toByteArray(charset: Charsets): ByteArray = encodeToByteArray()

internal fun String(bytes: ByteArray, charset: Charsets): String = String(bytes, 0, bytes.size, charset)

internal fun String(bytes: ByteArray, from: Int, count: Int, charset: Charsets): String {
    if (charset == Charsets.UTF_8 || charset == Charsets.US_ASCII) return bytes.decodeToString(from, from + count)
    val first = if (charset == Charsets.UTF_16BE) 0 else 1
    return CharArray(count / 2) { i ->
        val at = from + 2 * i
        (((bytes[at + first].toInt() and 0xFF) shl 8) or (bytes[at + 1 - first].toInt() and 0xFF)).toChar()
    }.concatToString()
}

internal fun String(chars: CharArray, from: Int, count: Int): String = chars.concatToString(from, from + count)

internal fun Reader.readText(): String =
    buildString {
        val part = CharArray(1 shl 16)
        while (true) {
            val n = read(part)
            if (n < 0) break
            append(part.concatToString(0, n))
        }
    }

internal fun File.bufferedReader(charset: Charsets): Reader = StringReader(readBytes().decodeToString())

internal fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, with: (V, V) -> V): V? {
    val new = this[key]?.let { with(it, value) } ?: value
    this[key] = new
    return new
}

/** CareLink's reports online: an iPhone doesn't ask for them yet (`CareLinkSource` reads the last day alone), so nobody makes one of these. */
class CareLinkOnline private constructor() {
    var totals = false
    var waiting: (OnlineWait) -> Unit = {}

    suspend fun begin(): String = no()

    suspend fun range(): Pair<LocalDate?, LocalDate?> = no()

    suspend fun window(patientId: String, w: ReportWindow): String = no()

    private fun no(): Nothing = error("Swift's")

    companion object {
        const val BETWEEN_MS = 1_000L

        fun emptyReport(text: String): Boolean = false
    }
}
