// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * The time source of all logic (inject it; never call `Instant.now()` in engines), so tests run on virtual time.
 * [zone] is read every time it is needed: the person travels and DST changes while the app runs.
 */
interface Clock {
    fun now(): Instant

    val zone: ZoneId

    /** How far this device's clock is behind the readings' (over 5 min: the person is told); null = it isn't ([HeardClock]). */
    val behind: Duration? get() = null

    /** How many times it proved earlier than others had said ([HeardClock], [TakenAhead]). */
    val takenBack: Int get() = 0

    /** [at] as this device's own clock would tell it: for what goes by that clock alone (a system alarm, another process). */
    fun here(at: Instant): Instant = at

    /** A reading taken [at] came from elsewhere, the newest of its answer; [live] = its phone said so at that very moment ([HeardClock]). */
    fun heard(
        at: Instant,
        live: Boolean = false,
    ) = Unit

    /**
     * The times of all readings of one answer: the newest counts ([heard]), but not one dated later than its server's own time (one
     * entry with a wrong date).
     */
    fun heard(answer: Collection<Instant>) = Unit

    /** A server answered, [at] by its own clock (its `Date`). */
    fun served(at: Instant) = Unit

    /** The [newest] reading stored that came from elsewhere, before anything was heard. */
    fun stored(newest: Instant) = Unit

    /** Another source: what the last one said counts no more. */
    fun forget() = Unit

    /**
     * This device's own clock stamps the readings of the source in use ([own]: its sensor, an app on it): they and the time go by that
     * one then, whatever anybody else says of it (somebody still followed, an account just signed in).
     */
    fun stamps(own: Boolean) = Unit
}

/** The device clock and its current time zone. */
object SystemClock : Clock {
    override fun now(): Instant = Instant.now()

    override val zone: ZoneId get() = ZoneId.systemDefault()
}
