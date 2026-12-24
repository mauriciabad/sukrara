// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.platform

import kotlinx.datetime.TimeZone
import kotlinx.datetime.atDate
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleDecimalSeparator

/** Whole seconds and nanoseconds, like java.time's: MIN and the far future of *until turned off* need its range. */
actual class Instant(private val s: Long, private val nano: Int) : Comparable<Instant> {
    actual fun getEpochSecond(): Long = s

    actual fun toEpochMilli(): Long = s * 1000 + nano / 1_000_000

    actual fun plusSeconds(s: Long): Instant = Instant(this.s + s, nano)

    actual fun minusSeconds(s: Long): Instant = Instant(this.s - s, nano)

    actual fun plusMillis(ms: Long): Instant = plusNanos(ms.floorDiv(1000L), ms.mod(1000L).toInt() * 1_000_000)

    internal fun plusNanos(s: Long, n: Int): Instant = (nano + n).let { Instant(this.s + s + it / NANOS, it % NANOS) }

    actual fun isBefore(other: Instant): Boolean = this < other

    actual fun isAfter(other: Instant): Boolean = this > other

    actual fun atZone(zone: ZoneId): ZonedDateTime = ZonedDateTime(this, zone)

    internal val kt: kotlin.time.Instant get() = kotlin.time.Instant.fromEpochSeconds(s, nano)
    internal val nanos: Int get() = nano

    override fun compareTo(other: Instant): Int = compareValuesBy(this, other, { it.s }, { it.nano })

    override fun equals(other: Any?): Boolean = other is Instant && s == other.s && nano == other.nano

    override fun hashCode(): Int = s.hashCode() * 31 + nano

    override fun toString(): String = kt.toString()
}

private const val NANOS = 1_000_000_000

actual operator fun Instant.plus(d: Duration): Instant = plusNanos(d.getSeconds(), d.nanos)

actual operator fun Instant.minus(d: Duration): Instant = plusNanos(-d.getSeconds() - 1, NANOS - d.nanos)

actual fun instantNow(): Instant = kotlin.time.Clock.System.now().let { Instant(it.epochSeconds, it.nanosecondsOfSecond) }

actual fun instantOfEpochSecond(s: Long): Instant = Instant(s, 0)

actual fun instantOfEpochMilli(ms: Long): Instant = Instant(ms.floorDiv(1000L), ms.mod(1000L).toInt() * 1_000_000)

actual val INSTANT_MIN: Instant = Instant(-31_557_014_167_219_200L, 0)

actual class Duration(private val s: Long, internal val nanos: Int) : Comparable<Duration> {
    actual fun getSeconds(): Long = s

    actual fun toMillis(): Long = s * 1000 + nanos / 1_000_000

    actual fun toMinutes(): Long = s.floorDiv(60L)

    override fun compareTo(other: Duration): Int = compareValuesBy(this, other, { it.s }, { it.nanos })

    override fun equals(other: Any?): Boolean = other is Duration && s == other.s && nanos == other.nanos

    override fun hashCode(): Int = s.hashCode() * 31 + nanos

    override fun toString(): String = "${s}s"
}

actual fun durationOfSeconds(s: Long): Duration = Duration(s, 0)

actual fun durationBetween(from: Instant, to: Instant): Duration {
    val n = to.nanos - from.nanos
    return Duration(to.getEpochSecond() - from.getEpochSecond() - if (n < 0) 1 else 0, if (n < 0) n + NANOS else n)
}

actual abstract class ZoneId {
    internal abstract val tz: TimeZone
}

private data class Zone(override val tz: TimeZone) : ZoneId()

/** From an IANA name (tests, a server's answer). */
fun zoneOf(id: String): ZoneId = Zone(TimeZone.of(id))

actual fun systemZone(): ZoneId = Zone(TimeZone.currentSystemDefault())

actual val UTC: ZoneId = Zone(TimeZone.UTC)

actual class LocalTime(internal val t: kotlinx.datetime.LocalTime) {
    actual fun getHour(): Int = t.hour

    actual fun getMinute(): Int = t.minute

    override fun equals(other: Any?): Boolean = other is LocalTime && t == other.t

    override fun hashCode(): Int = t.hashCode()
}

actual fun localTimeOf(minuteOfDay: Int): LocalTime = LocalTime(kotlinx.datetime.LocalTime(minuteOfDay / 60, minuteOfDay % 60))

actual class LocalDate(internal val d: kotlinx.datetime.LocalDate) {
    actual fun toEpochDay(): Long = d.toEpochDays()

    actual fun plusDays(d: Long): LocalDate = localDateOfEpochDay(toEpochDay() + d)

    actual fun minusDays(d: Long): LocalDate = plusDays(-d)

    actual fun atTime(t: LocalTime): LocalDateTime = LocalDateTime(t.t.atDate(d))

    override fun equals(other: Any?): Boolean = other is LocalDate && d == other.d

    override fun hashCode(): Int = d.hashCode()

    override fun toString(): String = d.toString()
}

actual fun localDateOfEpochDay(day: Long): LocalDate = LocalDate(kotlinx.datetime.LocalDate.fromEpochDays(day))

actual fun localDateOrNull(iso: String): LocalDate? = runCatching { LocalDate(kotlinx.datetime.LocalDate.parse(iso)) }.getOrNull()

actual class LocalDateTime(internal val dt: kotlinx.datetime.LocalDateTime) {
    actual fun toLocalDate(): LocalDate = LocalDate(dt.date)

    actual fun toLocalTime(): LocalTime = LocalTime(dt.time)

    actual fun atZone(zone: ZoneId): ZonedDateTime =
        dt.toInstant(zone.tz).let { ZonedDateTime(Instant(it.epochSeconds, it.nanosecondsOfSecond), zone) }

    override fun equals(other: Any?): Boolean = other is LocalDateTime && dt == other.dt

    override fun hashCode(): Int = dt.hashCode()
}

actual class ZonedDateTime(private val at: Instant, private val zone: ZoneId) {
    private val local by lazy(LazyThreadSafetyMode.NONE) { LocalDateTime(at.kt.toLocalDateTime(zone.tz)) }

    actual fun toLocalDate(): LocalDate = local.toLocalDate()

    actual fun toLocalTime(): LocalTime = local.toLocalTime()

    actual fun getZone(): ZoneId = zone

    actual fun toEpochSecond(): Long = at.getEpochSecond()
}

actual typealias Locale = NSLocale

actual val ROOT_LOCALE: Locale = NSLocale("en_US_POSIX")

actual fun decimalSeparator(locale: Locale): Char = (locale.objectForKey(NSLocaleDecimalSeparator) as? String)?.firstOrNull() ?: '.'
