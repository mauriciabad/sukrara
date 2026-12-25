// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

import app.mauri.sukrara.jdk.formatted
import java.lang.Character
import java.lang.Math
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Base64
import java.util.Locale
import java.util.TreeMap
import java.util.TreeSet
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Every answer here is the JDK's own (jshell, 21). */
class JdkTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun instants() {
        val t = Instant.ofEpochMilli(-1)
        assertEquals(-1, t.epochSecond)
        assertEquals("1969-12-31T23:59:59.999Z", t.toString())
        assertEquals("2024-02-29T12:00:00Z", Instant.ofEpochSecond(1_709_208_000).toString())
        assertEquals(-1, t.toEpochMilli())
        assertEquals(1499, Instant.ofEpochMilli(500).plusMillis(999).toEpochMilli())
        assertEquals(Duration.ofMillis(1500), Duration.between(Instant.ofEpochMilli(-700), Instant.ofEpochMilli(800)))
        assertEquals(-1, Duration.between(Instant.ofEpochMilli(500), Instant.EPOCH).seconds)
        assertEquals(Instant.ofEpochMilli(-500), Instant.EPOCH - Duration.ofMillis(500))
    }

    @Test
    fun daysAndZones() {
        assertEquals(19_782, LocalDate.parse("2024-02-29").toEpochDay())
        assertEquals("2024-03-01", LocalDate.ofEpochDay(19_783).toString())
        assertFailsWith<IllegalArgumentException> { LocalDate.parse("2023-02-29") }
        // summer time: 02:30 on 29 March 2026 doesn't exist and becomes 03:30; on 25 October it comes twice, the first counts
        fun at(day: String, minute: Int) = LocalDate.parse(day).atTime(LocalTime.ofSecondOfDay(minute * 60L)).atZone(madrid).toEpochSecond()
        assertEquals(1_774_747_800, at("2026-03-29", 150))
        assertEquals(1_774_747_800 + 1800, at("2026-03-29", 240))
        assertEquals(1_792_888_200, at("2026-10-25", 150))
        assertEquals(1_792_888_200 + 7200, at("2026-10-25", 210))
        assertEquals(150, Instant.ofEpochSecond(1_792_888_200).atZone(madrid).let { it.hour * 60 + it.minute })
    }

    @Test
    fun hashesAndKeys() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", MessageDigest.getInstance("SHA-256").digest("abc".encodeToByteArray()).toHexString())
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", MessageDigest.getInstance("SHA-256").digest(ByteArray(0)).toHexString())
        // RFC 4231, case 2
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec("Jefe".encodeToByteArray(), "HmacSHA256")) }
        assertEquals("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843", mac.doFinal("what do ya want for nothing?".encodeToByteArray()).toHexString())
        assertEquals("900150983cd24fb0d6963f7d28e17f72", MessageDigest.getInstance("MD5").digest("abc".encodeToByteArray()).toHexString())
        assertEquals("90015098-3cd2-3fb0-9696-3f7d28e17f72", UUID.nameUUIDFromBytes("abc".encodeToByteArray()).toString())
        assertEquals(BigInteger.valueOf(65_535 % 1000), BigInteger(1, byteArrayOf(0, -1, -1)).mod(BigInteger.valueOf(1000)))
        assertEquals(1, BigInteger("0100", 16).compareTo(BigInteger("ff", 16)))
        assertEquals(0, BigInteger(1, ByteArray(32)).signum())
        assertContentEquals(byteArrayOf(-5, -1), Base64.getUrlDecoder().decode("-_8"))
        assertEquals("-_8", Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(-5, -1)))
        val b = ByteBuffer.wrap(ByteBuffer.allocate(4).putShort(-2).putShort(515).array())
        assertEquals(listOf<Short>(-2, 515), listOf(b.short, b.short))
    }

    @Test
    fun numbersAndText() {
        fun f(form: String, vararg a: Any?) = formatted(form, Locale.ROOT, a)
        // a half goes up on the shortest digits, as the JDK's: C would write 5.5
        assertEquals(listOf("5.6", "0.3", "-0.1", "10.0", "3", "5.550"), listOf(f("%.1f", 5.55), f("%.1f", 0.25), f("%.1f", -0.05), f("%.1f", 9.95), f("%.0f", 2.5), f("%.3f", 5.55)))
        assertEquals("007 ff 255h 5%", f("%03d %02x %2\$dh %d%%", 7, 255, 5))
        assertEquals("5,6", formatted("%.1f", Locale.forLanguageTag("es-ES"), arrayOf(5.55)))
        assertEquals(listOf(3L, -2L, -3L, 0L), listOf(2.5, -2.5, -2.6, Double.NaN).map(Math::round))
        assertEquals(-1L, Math.floorDiv(-1L, 300L))
        assertEquals(299L, Math.floorMod(-1L, 300L))
        assertEquals("👍", Character.toChars(Character.codePointAt("👍a", 0)).concatToString())
        assertEquals(97, Character.codePointAt("👍a", 2))
    }

    @Test
    fun sorted() {
        val m = TreeMap<Long, Int>()
        for (i in listOf(5, 1, 9, 3)) m[i.toLong()] = i
        assertEquals(listOf(1L, 3L, 5L, 9L), m.keys.toList())
        assertEquals(listOf(5L, 3L, 5L, 9L, null), listOf(m.floorKey(8), m.lowerKey(5), m.ceilingKey(4), m.higherKey(5), m.higherKey(9)))
        assertEquals(listOf(3, 5), m.subMap(2, 9).values.toList())
        m.headMap(5).clear()
        assertEquals(listOf(5L, 9L), m.keys.toList())
        m.keys.retainAll(setOf(9L))
        assertEquals(9, m.lastEntry()?.value)
        assertEquals(listOf(3, 2, 1), TreeSet(listOf(2, 3, 1)).descendingSet().toList())
    }
}
