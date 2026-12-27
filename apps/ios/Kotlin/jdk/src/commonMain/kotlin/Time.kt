// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "MemberVisibilityCanBePrivate")

package java.time

import java.time.format.DateTimeParseException
import java.util.floorDiv
import java.util.floorMod
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.resetSystemTimeZone
import platform.Foundation.systemTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneWithName

private const val DAY = 86_400L
private const val NANOS = 1_000_000_000L

/** java.time for the shared files: the same answers, the zones by iOS. */
class Instant private constructor(val epochSecond: Long, val nano: Int) : Comparable<Instant> {
    /** Only of a zone with one offset for ever. */
    fun atOffset(zone: ZoneId): OffsetDateTime = OffsetDateTime(this, atZone(zone).let { it.toLocalDateTime().toEpochSecond(ZoneOffset.UTC) - epochSecond })

    fun toEpochMilli(): Long = epochSecond * 1000 + nano / 1_000_000

    fun plusSeconds(s: Long): Instant = Instant(epochSecond + s, nano)

    fun minusSeconds(s: Long): Instant = Instant(epochSecond - s, nano)

    fun plusMillis(ms: Long): Instant = plusNanos(ms / 1000, ms % 1000 * 1_000_000)

    fun minusMillis(ms: Long): Instant = plusMillis(-ms)

    operator fun plus(d: Duration): Instant = plusNanos(d.seconds, d.nano.toLong())

    operator fun minus(d: Duration): Instant = plusNanos(-d.seconds, -d.nano.toLong())

    private fun plusNanos(s: Long, n: Long): Instant =
        (nano + n).let { Instant(epochSecond + s + floorDiv(it, NANOS), floorMod(it, NANOS).toInt()) }

    fun isBefore(other: Instant): Boolean = this < other

    fun isAfter(other: Instant): Boolean = this > other

    fun atZone(zone: ZoneId): ZonedDateTime = ZonedDateTime(LocalDateTime.ofInstant(this, zone), zone, epochSecond, nano)

    override fun compareTo(other: Instant): Int = compareValuesBy(this, other, { it.epochSecond }, { it.nano })

    override fun equals(other: Any?): Boolean = other is Instant && other.epochSecond == epochSecond && other.nano == nano

    override fun hashCode(): Int = epochSecond.hashCode() + 51 * nano

    /** ISO 8601 in UTC, with 3, 6 or 9 decimals or none. */
    override fun toString(): String {
        val time = floorMod(epochSecond, DAY).toInt()
        val clock = listOf(time / 3600, time / 60 % 60, time % 60).joinToString(":") { it.toString().padStart(2, '0') }
        val part = if (nano == 0) "" else "." + nano.toString().padStart(9, '0').removeSuffix("000").removeSuffix("000")
        return "${LocalDate.ofEpochDay(floorDiv(epochSecond, DAY))}T$clock${part}Z"
    }

    companion object {
        val EPOCH = Instant(0, 0)
        val MIN = Instant(-31_557_014_167_219_200, 0)
        val MAX = Instant(31_556_889_864_403_199, 999_999_999)

        fun now(): Instant = (NSDate().timeIntervalSince1970 * 1000).toLong().let(::ofEpochMilli)

        fun ofEpochSecond(s: Long): Instant = Instant(s, 0)

        /** `2026-01-02T03:04:05.678Z`, or with its offset. */
        fun parse(iso: CharSequence): Instant = OffsetDateTime.parse(iso).toInstant()

        fun ofEpochMilli(ms: Long): Instant = Instant(floorDiv(ms, 1000), floorMod(ms, 1000).toInt() * 1_000_000)
    }
}

class Duration private constructor(val seconds: Long, val nano: Int) : Comparable<Duration> {
    fun toMillis(): Long = seconds * 1000 + nano / 1_000_000

    fun toMinutes(): Long = seconds / 60

    fun toHours(): Long = seconds / 3600

    fun toDays(): Long = seconds / DAY

    val isNegative: Boolean get() = seconds < 0

    override fun compareTo(other: Duration): Int = compareValuesBy(this, other, { it.seconds }, { it.nano })

    override fun equals(other: Any?): Boolean = other is Duration && other.seconds == seconds && other.nano == nano

    override fun hashCode(): Int = seconds.hashCode() + 51 * nano

    override fun toString(): String = "$seconds.${nano.toString().padStart(9, '0')} s"

    companion object {
        val ZERO = Duration(0, 0)

        fun ofDays(d: Long): Duration = Duration(d * DAY, 0)

        fun ofHours(h: Long): Duration = Duration(h * 3600, 0)

        fun ofMinutes(m: Long): Duration = Duration(m * 60, 0)

        fun ofSeconds(s: Long): Duration = Duration(s, 0)

        fun ofMillis(ms: Long): Duration = Duration(floorDiv(ms, 1000), floorMod(ms, 1000).toInt() * 1_000_000)

        fun between(from: LocalDateTime?, to: LocalDateTime?): Duration = Duration(to!!.toEpochSecond(ZoneOffset.UTC) - from!!.toEpochSecond(ZoneOffset.UTC), 0)

        fun between(from: Instant, to: Instant): Duration {
            val nanos = to.nano - from.nano
            val less = if (nanos < 0) 1 else 0
            return Duration(to.epochSecond - from.epochSecond - less, nanos + less * NANOS.toInt())
        }
    }
}

class ZoneId private constructor(private val zone: NSTimeZone) {
    val id: String get() = zone.name

    /** Seconds east of Greenwich at that moment. */
    internal fun offset(at: Long): Long = zone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(at.toDouble()))

    val rules: Rules get() = Rules()

    inner class Rules {
        fun getOffset(at: Instant) = Offset(offset(at.epochSecond).toInt())

        /** Of a wall clock's time: of an hour that is shown twice, the first pass's. */
        fun getOffset(at: LocalDateTime) = at.toEpochSecond(ZoneOffset.UTC).let { wall -> Offset((wall - at.atZone(this@ZoneId).toEpochSecond()).toInt()) }
    }

    class Offset internal constructor(val totalSeconds: Int)

    override fun equals(other: Any?): Boolean = other is ZoneId && other.id == id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    companion object {
        fun of(id: String): ZoneId = ZoneId(requireNotNull(NSTimeZone.timeZoneWithName(id)) { "no zone $id" })

        /** Asked anew: a person travels while the app runs. */
        fun systemDefault(): ZoneId {
            NSTimeZone.resetSystemTimeZone()
            return ZoneId(NSTimeZone.systemTimeZone)
        }
    }
}

object ZoneOffset {
    val UTC: ZoneId = ZoneId.of("GMT")
}

class LocalTime private constructor(private val second: Int) : Comparable<LocalTime> {
    val hour: Int get() = second / 3600
    val minute: Int get() = second / 60 % 60

    fun toSecondOfDay(): Int = second

    override fun compareTo(other: LocalTime): Int = second.compareTo(other.second)

    override fun equals(other: Any?): Boolean = other is LocalTime && other.second == second

    override fun hashCode(): Int = second

    override fun toString(): String = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    companion object {
        val MIDNIGHT = LocalTime(0)

        fun of(hour: Int, minute: Int): LocalTime = of(hour, minute, 0)

        fun of(hour: Int, minute: Int, second: Int): LocalTime {
            if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) throw DateTimeException("not a time of day: $hour:$minute:$second")
            return ofSecondOfDay(hour * 3600L + minute * 60 + second)
        }

        fun ofSecondOfDay(s: Long): LocalTime {
            require(s in 0 until DAY) { "not a time of day: $s" }
            return LocalTime(s.toInt())
        }
    }
}

class LocalDate private constructor(private val day: Long) : Comparable<LocalDate> {
    fun toEpochDay(): Long = day

    fun plusDays(d: Long): LocalDate = LocalDate(day + d)

    fun minusDays(d: Long): LocalDate = LocalDate(day - d)

    fun atTime(t: LocalTime): LocalDateTime = LocalDateTime(this, t)

    fun atTime(hour: Int, minute: Int, second: Int): LocalDateTime = LocalDateTime(this, LocalTime.of(hour, minute, second))

    fun atStartOfDay(zone: ZoneId): ZonedDateTime = atTime(LocalTime.MIDNIGHT).atZone(zone)

    fun isBefore(other: LocalDate): Boolean = day < other.day

    fun isAfter(other: LocalDate): Boolean = day > other.day

    override fun compareTo(other: LocalDate): Int = day.compareTo(other.day)

    override fun equals(other: Any?): Boolean = other is LocalDate && other.day == day

    override fun hashCode(): Int = day.hashCode()

    /** yyyy-mm-dd (days in years of 400, whose last day is 29 February). */
    override fun toString(): String {
        val z = day + 719_468
        val era = floorDiv(z, 146_097)
        val doe = floorMod(z, 146_097)
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        return "${year.toString().padStart(4, '0')}-${two(month)}-${two(doy - (153 * mp + 2) / 5 + 1)}"
    }

    private fun two(n: Long) = n.toString().padStart(2, '0')

    companion object {
        private val ISO = Regex("""(\d{4})-(\d\d)-(\d\d)""")

        fun ofEpochDay(day: Long): LocalDate = LocalDate(day)

        fun ofInstant(at: Instant, zone: ZoneId): LocalDate = LocalDateTime.ofInstant(at, zone).toLocalDate()

        /** Throws for anything but a day that exists, as the JDK does. */
        fun parse(iso: CharSequence): LocalDate {
            val (y, m, d) = (ISO.matchEntire(iso) ?: throw DateTimeParseException("not a date")).destructured
            return day(y.toInt(), m.toInt(), d.toInt()) ?: throw DateTimeParseException("not a date")
        }

        /** Throws for a day that doesn't exist. */
        fun of(year: Int, month: Int, day: Int): LocalDate = day(year, month, day) ?: throw DateTimeException("no such day: $year-$month-$day")

        private fun day(y: Int, m: Int, d: Int): LocalDate? {
            if (y !in 0..9999 || m !in 1..12 || d !in 1..31) return null
            val year = (if (m <= 2) y - 1 else y).toLong()
            val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
            val yoe = floorMod(year, 400)
            val date = LocalDate(floorDiv(year, 400) * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468)
            // 31 April is 1 May by this reckoning
            return date.takeIf { it.toString().endsWith("-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}") }
        }
    }
}

class LocalDateTime internal constructor(private val date: LocalDate, private val time: LocalTime) {
    val hour: Int get() = time.hour
    val minute: Int get() = time.minute

    /** As if the clock were [zone]'s. */
    fun toEpochSecond(zone: ZoneId): Long = (date.toEpochDay() * DAY + time.toSecondOfDay()).let { if (zone == ZoneOffset.UTC) it else atZone(zone).toEpochSecond() }

    fun plusDays(d: Long): LocalDateTime = LocalDateTime(date.plusDays(d), time)

    fun isBefore(other: LocalDateTime): Boolean = toEpochSecond(ZoneOffset.UTC) < other.toEpochSecond(ZoneOffset.UTC)

    fun isAfter(other: LocalDateTime): Boolean = other.isBefore(this)

    fun toLocalDate(): LocalDate = date

    fun toLocalTime(): LocalTime = time

    /** An hour that the clock skips is moved on by it; of one that it shows twice, the first. */
    fun atZone(zone: ZoneId): ZonedDateTime {
        val local = date.toEpochDay() * DAY + time.toSecondOfDay()
        val before = zone.offset(local - DAY)
        val after = zone.offset(local - before)
        val at = if (after != before && zone.offset(local - after) == after) local - after else local - before
        return Instant.ofEpochSecond(at).atZone(zone)
    }

    override fun equals(other: Any?): Boolean = other is LocalDateTime && other.date == date && other.time == time

    override fun hashCode(): Int = date.hashCode() xor time.hashCode()

    override fun toString(): String = "${date}T$time"

    fun format(form: java.time.format.DateTimeFormatter): String = form.format(this)

    companion object {
        fun of(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): LocalDateTime =
            LocalDateTime(LocalDate.of(year, month, day), LocalTime.of(hour, minute, second))

        private val ISO = Regex("""(\d{4}-\d\d-\d\d)[Tt](\d\d):(\d\d)(?::(\d\d)(?:[.]\d{0,9})?)?""")

        fun of(date: LocalDate, time: LocalTime): LocalDateTime = LocalDateTime(date, time)

        /** A time without a zone: `2026-01-02T03:04:05`. Parts of a second are left out. */
        fun parse(iso: CharSequence): LocalDateTime {
            val (day, hour, minute, second) = (ISO.matchEntire(iso) ?: throw DateTimeParseException("not a time")).destructured
            val time =
                try {
                    LocalTime.of(hour.toInt(), minute.toInt(), second.ifEmpty { "0" }.toInt())
                } catch (e: DateTimeException) {
                    throw DateTimeParseException("not a time")
                }
            return LocalDateTime(LocalDate.parse(day), time)
        }

        @Suppress("UNUSED_PARAMETER")
        fun ofEpochSecond(s: Long, nano: Int, zone: ZoneId): LocalDateTime = ofInstant(Instant.ofEpochSecond(s), zone)

        fun ofInstant(at: Instant, zone: ZoneId): LocalDateTime {
            val local = at.epochSecond + zone.offset(at.epochSecond)
            return LocalDateTime(LocalDate.ofEpochDay(floorDiv(local, DAY)), LocalTime.ofSecondOfDay(floorMod(local, DAY)))
        }
    }
}

class ZonedDateTime internal constructor(private val local: LocalDateTime, val zone: ZoneId, private val at: Long, val nano: Int = 0) {
    val hour: Int get() = local.hour
    val minute: Int get() = local.minute

    fun toLocalDate(): LocalDate = local.toLocalDate()

    fun toLocalTime(): LocalTime = local.toLocalTime()

    fun toLocalDateTime(): LocalDateTime = local

    fun toEpochSecond(): Long = at

    fun toOffsetDateTime(): OffsetDateTime =
        OffsetDateTime(Instant.ofEpochMilli(at * 1000 + nano / 1_000_000), local.toEpochSecond(ZoneOffset.UTC) - at)

    fun toInstant(): Instant = Instant.ofEpochMilli(at * 1000 + nano / 1_000_000)

    /** Of an hour that the clock shows twice, the first pass. */
    fun withEarlierOffsetAtOverlap(): ZonedDateTime = pass(-DAY) { it < at }

    /** The second. */
    fun withLaterOffsetAtOverlap(): ZonedDateTime = pass(DAY) { it > at }

    private fun pass(way: Long, isIt: (Long) -> Boolean): ZonedDateTime {
        val wall = at + zone.offset(at)
        val offset = zone.offset(at + way)
        val other = wall - offset
        return if (isIt(other) && zone.offset(other) == offset) Instant.ofEpochSecond(other).atZone(zone) else this
    }

    companion object {
        /** The JDK's preferred offset isn't here: nobody gives one. */
        @Suppress("UNUSED_PARAMETER")
        fun ofLocal(local: LocalDateTime, zone: ZoneId, preferred: Nothing?): ZonedDateTime = local.atZone(zone)
    }

    /** Seconds east of Greenwich. */
    val offsetSeconds: Int get() = zone.offset(at).toInt()
}

/** A moment written with its offset, in ISO 8601: `2026-01-02T03:04:05.678+01:00`. */
class OffsetDateTime internal constructor(private val at: Instant, private val offset: Long = 0) {
    fun toInstant(): Instant = at

    fun toLocalDate(): LocalDate = LocalDate.ofEpochDay((at.epochSecond + offset).floorDiv(DAY))

    /** Only 0: the seconds stay whole. */
    fun withNano(nano: Int): OffsetDateTime = OffsetDateTime(Instant.ofEpochSecond(at.epochSecond).also { require(nano == 0) }, offset)

    /** As the JDK writes it: no seconds when they are 0, `Z` for no offset. */
    override fun toString(): String {
        fun two(n: Long) = n.toString().padStart(2, '0')
        val time = (at.epochSecond + offset).mod(DAY.toLong())
        val far = kotlin.math.abs(offset)
        return buildString {
            append(toLocalDate()).append('T').append(two(time / 3600)).append(':').append(two(time / 60 % 60))
            if (time % 60 > 0 || at.nano > 0) append(':').append(two(time % 60))
            if (at.nano > 0) append('.').append((at.nano / 1_000_000).toString().padStart(3, '0'))
            if (offset == 0L) append('Z') else append(if (offset < 0) '-' else '+').append(two(far / 3600)).append(':').append(two(far / 60 % 60))
        }
    }

    companion object {
        private val FORM = Regex("""(\d{4}-\d\d-\d\d)[Tt](\d\d):(\d\d)(?::(\d\d)(?:[.](\d{0,9}))?)?(?:[Zz]|([+-])(\d\d):?(\d\d)?)""")

        fun parse(iso: CharSequence): OffsetDateTime {
            val m = FORM.matchEntire(iso) ?: throw DateTimeParseException("not a time")
            val (day, hour, minute, second, part, sign, hours, minutes) = m.destructured
            if (hour.toInt() > 23 || minute.toInt() > 59 || second.ifEmpty { "0" }.toInt() > 59) throw DateTimeParseException("not a time")
            val offset = (hours.ifEmpty { "0" }.toInt() * 3600 + minutes.ifEmpty { "0" }.toInt() * 60) * if (sign == "-") -1 else 1
            val local = LocalDate.parse(day).toEpochDay() * DAY + hour.toInt() * 3600 + minute.toInt() * 60 + second.ifEmpty { "0" }.toInt()
            return OffsetDateTime(Instant.ofEpochMilli((local - offset) * 1000 + part.padEnd(3, '0').take(3).toInt()))
        }
    }
}
