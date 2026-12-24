// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.flow

import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind

/** The device the map is on: it names itself (*This phone*), and the Mac uploads nothing. */
enum class FlowDevice(
    val id: String,
) {
    Phone("phone"),
    Mac("mac"),
}

/** Whose glucose shows: it words the sentences. [Unsaid] = the Mac, which doesn't ask. */
enum class FlowWhose(
    val id: String,
) {
    Yours("yours"),
    Theirs("theirs"),
    Unsaid("unsaid"),
}

/** Where the glucose comes from (sources.json ids, both apps'). */
enum class FlowSource(
    val id: String,
) {
    Sensor("sensor"),
    PhoneApp("phoneApp"),
    LanJuggluco("lanJuggluco"),
    Nightscout("nightscout"),
    LibreLinkUp("libreLinkUp"),
    MiniMed("miniMed"),
    DexcomApp("dexcomApp"),
    DexcomShare("dexcomShare"),
    Sukrara("sukrara"),
    ;

    companion object {
        fun of(kind: SourceKind): FlowSource = entries.first { it.id == kind.id }
    }
}

/** The sensor, as far as the ways need it: who else hears it, and which clinic's site takes its glucose. */
enum class FlowSensor(
    val id: String,
) {
    Libre3("libre3"),

    /** A Libre 1 or 2 that Juggluco reads. */
    Libre2("libre2"),

    /** A G7, ONE+ or Stelo: read beside the Dexcom app, which must stay (docs/23). */
    DexcomG7("dexcomG7"),

    /** A G6 or ONE: Sukrara takes the phone's place, so there is no Dexcom app. */
    DexcomG6("dexcomG6"),
    Another("another"),
    ;

    companion object {
        fun of(id: SourceId): FlowSensor =
            when (id) {
                SourceId.Libre3 -> Libre3
                SourceId.DexcomG7 -> DexcomG7
                SourceId.DexcomG6 -> DexcomG6
                else -> Another
            }
    }
}

/** The pump chosen (sources.json `pumpSystems`' ids); none = null. */
enum class FlowPump(
    val id: String,
) {
    MiniMed("miniMed"),
    Nightscout("nightscout"),
    Sukrara("sukrara"),
    Omnipod5("omnipod5"),
    Aaps("aaps"),
    Medtrum("medtrum"),
    Tandem("tandem"),
    Other("other"),
}

/** A piece of the way the hub knows about by itself: what it says of each goes in [FlowState.links]. */
enum class FlowLink(
    val id: String,
) {
    /** The sensor to Sukrara, read by Sukrara. */
    Sensor("sensor"),

    /** Juggluco to Sukrara. */
    Juggluco("juggluco"),

    /** The pump to its app: MiniMed Mobile says it lost it. */
    Pump("pump"),

    /** The pump's app to Sukrara: its notification, its broadcast. */
    PumpApp("pumpApp"),

    /** CareLink to Sukrara. */
    CareLink("careLink"),

    /** The Dexcom app's notification to Sukrara. */
    DexcomApp("dexcomApp"),

    /** LibreLinkUp, Dexcom Share or the Nightscout site to Sukrara. */
    Account("account"),

    /** Into that account, when it is known to have only old data. */
    Upload("upload"),

    /** The other Sukrara to this one. */
    Other("other"),

    /** Their glucose to the other Sukrara: its own source doesn't bring any (docs/44, sources/status.json). */
    OtherSource("otherSource"),
}

/** One place of the person's clinic that Sukrara sends to. [glucose] false = only their treatments go. */
data class FlowSend(
    val place: FlowPlace,
    val glucose: Boolean = true,
    val now: FlowNow = FlowNow.Works,
)

/**
 * The clinic: where Sukrara sends now ([sends], signed in and on), and whether the map may suggest it ([suggest]: nothing
 * set up and the *Share your data with your clinic* tip not closed; a closed tip is the person's no, on the map too).
 */
data class FlowClinic(
    val sends: List<FlowSend> = emptyList(),
    val suggest: Boolean = false,
)

/**
 * What the map is drawn from: what the hub says now, never what was chosen and hasn't connected. [pumpHeld]: the hub
 * withholds the pump (`PumpState.withheld`). [links]: every link that doesn't simply work.
 */
data class FlowState(
    val device: FlowDevice = FlowDevice.Phone,
    val whose: FlowWhose = FlowWhose.Yours,
    /** Their name, when it is known. */
    val name: String? = null,
    val source: FlowSource? = null,
    val sensor: FlowSensor? = null,
    val pump: FlowPump? = null,
    val pumpHeld: Boolean = false,
    val links: Map<FlowLink, FlowNow> = emptyMap(),
    /** MiniMed Mobile's notification is read (never on a Mac). */
    val notification: Boolean = true,
    /** CareLink is signed in. */
    val careLink: Boolean = true,
    /** What uploads to the Nightscout site, when the site says it: *Loop*, *Trio*. */
    val looper: String? = null,
    /** Where the other Sukrara gets the glucose (its source status); null = it hasn't said. */
    val otherSource: FlowSource? = null,
    val clinic: FlowClinic = FlowClinic(),
    /**
     * Somebody said this pump is the person's whose glucose shows (`PumpPerson.said`): what an EasyView account's needs, and
     * this phone's Omnipod 5 or AAPS beside someone else's glucose (a parent's phone that runs the child's).
     */
    val pumpSaid: Boolean = false,
)

/** The lists' sections, each with its own map (Settings › Source › *Choose source*, *Choose pump*). */
enum class FlowList(
    val id: String,
) {
    Sensor("sensor"),
    App("app"),
    Online("online"),
    Other("other"),
    PumpTogether("pumpTogether"),
    PumpApart("pumpApart"),
    PumpNothing("pumpNothing"),
}

/**
 * THE map of how the glucose and the pump reach Sukrara (#315, contracts/sources/flow.json; the Mac's the same): the
 * stops, the ways with their signs, and what TalkBack reads. One pure function of what the hub says, so a page can't
 * draw something the hub doesn't know. Where anything stands is [FlowLayout]'s.
 *
 * The rules: a way Sukrara uses is always drawn; one it doesn't use only when the person must know it (the Dexcom app
 * that has to stay, the pump that hears the same sensor). A pump that isn't on the card never reaches Sukrara here
 * either, whatever the caller says ([held]).
 */
object FlowMap {
    /** The map of [s]. */
    fun of(s: FlowState): FlowPicture = Drawing(s).draw()

    /** The map of a section of the lists: how it works in general, with the person's own source where it shows ([s]). */
    fun list(
        section: FlowList,
        s: FlowState = FlowState(),
    ): FlowPicture = Drawing(s).list(section)

    /**
     * The pump isn't known to be the person's whose glucose shows (docs/44 "Whose pump", `PumpPerson`): the hub says
     * so, or nobody said it is ([FlowState.pumpSaid]) and it needs saying: an EasyView account's can't tell whose it is, and
     * this phone's is its person's while the glucose is someone else's.
     */
    fun held(s: FlowState): Boolean =
        s.pumpHeld || (
            !s.pumpSaid && (
                s.pump == FlowPump.Medtrum ||
                    (s.whose != FlowWhose.Yours && (s.pump == FlowPump.Omnipod5 || s.pump == FlowPump.Aaps))
            )
        )

    /**
     * What to suggest for the clinic, best first: only while Sukrara is the first to have your glucose. CareLink, the
     * Libre app and a Nightscout site already send it on, and twice would count double (sources/outputs.json).
     * LibreView takes a Libre 3 read here and a Libre 1 or 2 read by Juggluco; Tidepool takes any sensor.
     */
    fun suggested(s: FlowState): List<FlowPlace> {
        if (!s.clinic.suggest || s.clinic.sends.isNotEmpty() || s.device == FlowDevice.Mac || s.whose != FlowWhose.Yours) return emptyList()
        return when (s.source) {
            FlowSource.Sensor -> if (s.sensor == FlowSensor.Libre3) BOTH else listOf(FlowPlace.Tidepool)
            FlowSource.PhoneApp -> if (s.sensor == FlowSensor.Libre2) BOTH else listOf(FlowPlace.Tidepool)
            else -> emptyList()
        }
    }

    private val BOTH = listOf(FlowPlace.LibreView, FlowPlace.Tidepool)
}

/** One map being drawn. */
private class Drawing(
    private val s: FlowState,
) {
    private val stops = LinkedHashMap<FlowPlace, FlowStop>()
    private val ways = mutableListOf<FlowWay>()
    private val says = mutableListOf<FlowSaid>()

    private val mac = s.device == FlowDevice.Mac

    // MARK: words

    private fun person(
        yours: FlowWord,
        named: FlowWord,
        the: FlowWord,
    ) = when {
        s.whose == FlowWhose.Yours -> FlowName(yours)
        s.whose == FlowWhose.Theirs && s.name != null -> FlowName(named, s.name)
        else -> FlowName(the)
    }

    private val sensor get() = person(FlowWord.YourSensor, FlowWord.NamedSensor, FlowWord.TheSensor)

    /** This phone's own pump app while the glucose is someone else's: the pump is yours. */
    private val mine = !s.pumpSaid && s.whose == FlowWhose.Theirs && (s.pump == FlowPump.Omnipod5 || s.pump == FlowPump.Aaps)

    /** An EasyView account's beside someone else's glucose, and nobody said whose: neither yours nor theirs. */
    private val nobodys = !s.pumpSaid && s.whose == FlowWhose.Theirs && s.pump == FlowPump.Medtrum
    private val pump get() =
        when {
            mine -> FlowName(FlowWord.YourPump)
            nobodys -> FlowName(FlowWord.ThePump)
            else -> person(FlowWord.YourPump, FlowWord.NamedPump, FlowWord.ThePump)
        }

    private fun say(
        what: FlowSay,
        vararg args: FlowName,
    ) {
        says += FlowSaid(what, args.toList())
    }

    private fun word(w: FlowWord) = FlowName(w)

    // MARK: stops and ways

    private fun stop(
        place: FlowPlace,
        name: FlowName = FlowStop.usual(place),
        grey: Boolean = false,
        note: FlowWord? = null,
        offer: List<FlowPlace> = emptyList(),
    ) {
        stops.getOrPut(place) { FlowStop(place, name, grey, note, offer) }
    }

    /** A way between two places, each put on the map as itself when nothing else named it before. */
    private fun way(
        from: FlowPlace,
        to: FlowPlace,
        via: FlowVia,
        now: FlowNow = FlowNow.Works,
    ) {
        for (p in listOf(from, to)) if (p !in stops) stop(p)
        ways += FlowWay(from, to, via, now)
    }

    private fun now(link: FlowLink): FlowNow = s.links[link] ?: FlowNow.Works

    private fun works(link: FlowLink) = now(link) == FlowNow.Works

    private fun sukrara() {
        val other = stops.containsKey(FlowPlace.Other)
        stop(
            FlowPlace.Sukrara,
            word(
                if (!other) {
                    FlowWord.Sukrara
                } else if (mac) {
                    FlowWord.ThisMac
                } else {
                    FlowWord.ThisPhone
                },
            ),
        )
    }

    private fun looper() = s.looper?.let { FlowName(FlowWord.Given, it) }

    private fun done(): FlowPicture = FlowPicture(stops.values.sortedBy { it.place.ordinal }, ways.toList(), says.toList())

    // MARK: what is in use

    fun draw(): FlowPicture {
        val glucose = s.source
        // MiniMed's glucose comes out of its pump: they are one thing there
        val own =
            if (glucose ==
                FlowSource.MiniMed
            ) {
                FlowPump.MiniMed
            } else {
                s.pump.takeIf { it != FlowPump.Sukrara || glucose == FlowSource.Sukrara }
            }
        // an Omnipod 5 reads its own sensor, also before anything brings the glucose here
        val pumpsOwn = glucose == null && own == FlowPump.Omnipod5 && !FlowMap.held(s)
        when (glucose) {
            null -> {
                if (!pumpsOwn) stop(FlowPlace.Sensor, grey = true)
            }

            FlowSource.Sensor -> {
                direct(own)
            }

            FlowSource.PhoneApp -> {
                juggluco(FlowVia.Phone)
            }

            FlowSource.LanJuggluco -> {
                juggluco(FlowVia.Network)
            }

            FlowSource.Nightscout -> {
                site(own == FlowPump.Nightscout && !FlowMap.held(s))
            }

            FlowSource.LibreLinkUp -> {
                if (own == FlowPump.Omnipod5 && !FlowMap.held(s)) throughOmnipod() else libreLinkUp()
            }

            FlowSource.MiniMed -> {
                miniMed()
            }

            FlowSource.DexcomApp, FlowSource.DexcomShare -> {
                dexcom(own)
            }

            FlowSource.Sukrara -> {
                other(own == FlowPump.Sukrara)
            }
        }
        if (stops[FlowPlace.Pump] == null && own != null) pumpApart(own)
        if (pumpsOwn) way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth)
        if (glucose == null) say(if (says.isEmpty()) FlowSay.Nothing else FlowSay.ChooseGlucose)
        sukrara()
        if (glucose != null) clinic()
        return done()
    }

    private fun direct(pump: FlowPump?) {
        val app = s.sensor == FlowSensor.DexcomG7
        val heard = (app || s.sensor == FlowSensor.DexcomG6) && hearsDexcom(pump)
        if (app) way(FlowPlace.Sensor, FlowPlace.DexcomApp, FlowVia.Bluetooth)
        way(FlowPlace.Sensor, FlowPlace.Sukrara, FlowVia.Bluetooth, now(FlowLink.Sensor))
        when (now(FlowLink.Sensor)) {
            FlowNow.Broken -> {
                say(FlowSay.SensorLost, sensor)
            }

            FlowNow.Waiting -> {
                say(FlowSay.GlucoseWaiting)
            }

            else -> {
                when {
                    app && heard -> say(FlowSay.DirectDexcomPump, sensor, this.pump)
                    app -> say(FlowSay.DirectDexcom, sensor)
                    heard -> say(FlowSay.DirectPump, sensor, this.pump)
                    else -> say(FlowSay.Direct, sensor)
                }
            }
        }
        if (heard) dexcomPump(pump)
    }

    /** An Omnipod 5 and a Tandem take a Dexcom's glucose themselves, beside Sukrara. */
    private fun hearsDexcom(pump: FlowPump?) = (pump == FlowPump.Omnipod5 || pump == FlowPump.Tandem) && !FlowMap.held(s)

    /** The pump that hears the Dexcom ([hearsDexcom]), and what comes from it. */
    private fun dexcomPump(pump: FlowPump?) {
        way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth)
        if (pump == FlowPump.Omnipod5) pumpApp(FlowPlace.Omnipod5, FlowWord.TheOmnipod5App) else say(FlowSay.PumpNotLive, this.pump)
    }

    /** A Dexcom through its app: the notification on this phone, or the account it shares to (docs/56). */
    private fun dexcom(pump: FlowPump?) {
        val heard = hearsDexcom(pump)
        way(FlowPlace.Sensor, FlowPlace.DexcomApp, FlowVia.Bluetooth)
        if (s.source == FlowSource.DexcomShare) {
            way(FlowPlace.DexcomApp, FlowPlace.DexcomShare, FlowVia.Internet, now(FlowLink.Upload))
            way(FlowPlace.DexcomShare, FlowPlace.Sukrara, FlowVia.Internet, now(FlowLink.Account))
            when {
                accountStopped(FlowWord.DexcomShare) -> Unit
                heard -> say(FlowSay.DexcomSharePump, sensor, this.pump)
                else -> say(FlowSay.DexcomShare, sensor)
            }
        } else {
            way(FlowPlace.DexcomApp, FlowPlace.Sukrara, FlowVia.Phone, now(FlowLink.DexcomApp))
            when (now(FlowLink.DexcomApp)) {
                FlowNow.Broken -> say(FlowSay.GlucoseStopped, word(FlowWord.TheDexcomApp))
                FlowNow.Waiting -> say(FlowSay.GlucoseWaiting)
                else -> if (heard) say(FlowSay.DexcomOnPhonePump, sensor, this.pump) else say(FlowSay.DexcomOnPhone, sensor)
            }
        }
        if (heard) dexcomPump(pump)
    }

    private fun juggluco(via: FlowVia) {
        val phone = via == FlowVia.Phone
        // someone else's glucose in this phone's Juggluco: how it got there isn't known
        val far = phone && s.whose == FlowWhose.Theirs
        way(FlowPlace.Sensor, FlowPlace.Juggluco, if (far) FlowVia.Either else FlowVia.Bluetooth)
        way(FlowPlace.Juggluco, FlowPlace.Sukrara, via, now(FlowLink.Juggluco))
        when (now(FlowLink.Juggluco)) {
            FlowNow.Broken -> say(FlowSay.GlucoseStopped, word(FlowWord.Juggluco))
            FlowNow.Waiting -> say(FlowSay.GlucoseWaiting)
            else -> if (far) say(FlowSay.OnPhoneOnly) else say(if (phone) FlowSay.OnPhone else FlowSay.OnNetwork, sensor)
        }
    }

    /** The glucose's online account: what it says when it stopped or hasn't brought any yet; false = it works. */
    private fun accountStopped(
        account: FlowWord,
        both: Boolean = false,
    ): Boolean {
        val stopped = now(FlowLink.Account) == FlowNow.Broken || now(FlowLink.Upload) == FlowNow.Broken
        val waiting = now(FlowLink.Account) == FlowNow.Waiting || now(FlowLink.Upload) == FlowNow.Waiting
        when {
            stopped -> say(if (both) FlowSay.BothStopped else FlowSay.GlucoseStopped, word(account))
            waiting -> say(FlowSay.GlucoseWaiting)
        }
        return stopped || waiting
    }

    private fun libreLinkUp() {
        way(FlowPlace.Sensor, FlowPlace.LibreApp, FlowVia.Bluetooth)
        way(FlowPlace.LibreApp, FlowPlace.LibreLinkUp, FlowVia.Internet, now(FlowLink.Upload))
        way(FlowPlace.LibreLinkUp, FlowPlace.Sukrara, FlowVia.Internet, now(FlowLink.Account))
        if (!accountStopped(FlowWord.LibreLinkUp)) say(FlowSay.LibreLinkUp, sensor)
    }

    private fun site(withPump: Boolean) {
        looper()?.let { stop(FlowPlace.App, it) }
        way(FlowPlace.Sensor, FlowPlace.App, FlowVia.Bluetooth)
        if (withPump) way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth)
        way(FlowPlace.App, FlowPlace.Nightscout, FlowVia.Internet, now(FlowLink.Upload))
        way(FlowPlace.Nightscout, FlowPlace.Sukrara, FlowVia.Internet, now(FlowLink.Account))
        if (accountStopped(FlowWord.Nightscout, withPump)) return
        val app = looper() ?: word(FlowWord.AnApp)
        if (withPump) say(FlowSay.SiteBoth, sensor, pump, app) else say(FlowSay.Site, app)
    }

    /** An Omnipod 5 with a Libre 2 Plus or 3 Plus: the pod hears the sensor, its app sends the glucose to LibreLinkUp. */
    private fun throughOmnipod() {
        way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth)
        way(FlowPlace.Pump, FlowPlace.Omnipod5, FlowVia.Bluetooth, now(FlowLink.Pump))
        way(FlowPlace.Omnipod5, FlowPlace.Sukrara, FlowVia.Phone, now(FlowLink.PumpApp))
        way(FlowPlace.Omnipod5, FlowPlace.LibreLinkUp, FlowVia.Internet, now(FlowLink.Upload))
        way(FlowPlace.LibreLinkUp, FlowPlace.Sukrara, FlowVia.Internet, now(FlowLink.Account))
        val app = word(FlowWord.TheOmnipod5App)
        val account = word(FlowWord.LibreLinkUp)
        if (!works(FlowLink.Pump)) {
            say(FlowSay.PumpLost, app, pump)
            return
        }
        val glucose = works(FlowLink.Account) && works(FlowLink.Upload)
        when {
            glucose && works(FlowLink.PumpApp) -> {
                say(FlowSay.ThroughPump, sensor, pump, app)
                say(FlowSay.PumpThereGlucoseOnline, account)
            }

            glucose -> {
                say(FlowSay.GlucoseOnline, account)
                pumpQuiet(app)
            }

            else -> {
                accountStopped(FlowWord.LibreLinkUp)
                if (works(FlowLink.PumpApp)) say(FlowSay.PumpOnPhone, pump, app) else pumpQuiet(app)
            }
        }
    }

    private fun miniMed() {
        val phone = s.notification && !mac && s.whose == FlowWhose.Yours
        val online = s.careLink || !phone
        way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth)
        way(FlowPlace.Pump, FlowPlace.MiniMed, FlowVia.Bluetooth, now(FlowLink.Pump))
        if (phone) way(FlowPlace.MiniMed, FlowPlace.Sukrara, FlowVia.Phone, now(FlowLink.PumpApp))
        if (online) {
            way(FlowPlace.MiniMed, FlowPlace.CareLink, FlowVia.Internet)
            way(FlowPlace.CareLink, FlowPlace.Sukrara, FlowVia.Internet, now(FlowLink.CareLink))
        }
        val app = word(FlowWord.MiniMed)
        val account = word(FlowWord.CareLink)
        val here = phone && works(FlowLink.PumpApp)
        val there = online && works(FlowLink.CareLink)
        when {
            now(FlowLink.Pump) == FlowNow.Broken -> {
                say(FlowSay.PumpLost, app, pump)
            }

            now(FlowLink.Pump) == FlowNow.Waiting -> {
                say(FlowSay.GlucoseWaiting)
            }

            here || there -> {
                val all = (!phone || here) && (!online || there)
                if (all) say(FlowSay.ThroughPump, sensor, pump, app)
                when {
                    here && there -> {
                        say(FlowSay.BothWays, app, account)
                    }

                    here -> {
                        say(if (all) FlowSay.BothOnPhone else FlowSay.BothArriveOnPhone, app)
                        if (!all) say(FlowSay.NothingThrough, account)
                    }

                    else -> {
                        say(if (all) FlowSay.BothOnline else FlowSay.BothArriveOnline, account)
                        if (!all) say(FlowSay.NothingThrough, app)
                    }
                }
            }

            (!phone || now(FlowLink.PumpApp) == FlowNow.Waiting) && (!online || now(FlowLink.CareLink) == FlowNow.Waiting) -> {
                say(FlowSay.GlucoseWaiting)
            }

            phone && online -> {
                say(FlowSay.BothStoppedTwice, app, account)
            }

            else -> {
                say(FlowSay.BothStopped, if (phone) app else account)
            }
        }
    }

    private fun other(withPump: Boolean) {
        val name =
            when {
                s.whose == FlowWhose.Yours -> word(FlowWord.YourPhone)
                s.name != null -> FlowName(FlowWord.NamedSukrara, s.name)
                else -> word(FlowWord.OtherPhone)
            }
        stop(FlowPlace.Other, name)
        sukrara()
        // the other phone reads the sensor or an app on it: by Bluetooth. Any other source: it may come by the internet
        val near = s.otherSource in listOf(FlowSource.Sensor, FlowSource.PhoneApp, FlowSource.DexcomApp)
        val via = if (near) FlowVia.Bluetooth else FlowVia.Either
        way(FlowPlace.Sensor, FlowPlace.Other, via, now(FlowLink.OtherSource))
        if (withPump) way(FlowPlace.Pump, FlowPlace.Other, via)
        way(FlowPlace.Other, FlowPlace.Sukrara, FlowVia.Either, now(FlowLink.Other))
        when {
            now(FlowLink.Other) == FlowNow.Broken -> say(FlowSay.OtherStopped, name)
            now(FlowLink.Other) == FlowNow.Waiting || now(FlowLink.OtherSource) == FlowNow.Waiting -> say(FlowSay.GlucoseWaiting)
            now(FlowLink.OtherSource) == FlowNow.Broken -> say(FlowSay.OtherNoGlucose, name)
            else -> say(if (withPump) FlowSay.OtherBoth else FlowSay.Other, name)
        }
    }

    // MARK: a pump with a way of its own

    private fun pumpQuiet(app: FlowName) {
        if (now(FlowLink.PumpApp) == FlowNow.Waiting ||
            now(FlowLink.Pump) == FlowNow.Waiting
        ) {
            say(FlowSay.PumpWaiting, pump)
        } else {
            say(FlowSay.PumpStopped, pump, app)
        }
    }

    /** The pump, its [app] on this phone and Sukrara. */
    private fun pumpApp(
        app: FlowPlace,
        called: FlowWord,
    ) {
        val held = FlowMap.held(s)
        way(FlowPlace.Pump, app, FlowVia.Bluetooth, now(FlowLink.Pump))
        way(app, FlowPlace.Sukrara, FlowVia.Phone, if (held) FlowNow.Held else now(FlowLink.PumpApp))
        when {
            held -> say(FlowSay.PumpHeld, pump)
            works(FlowLink.Pump) && works(FlowLink.PumpApp) -> say(FlowSay.PumpOnPhone, pump, word(called))
            else -> pumpQuiet(word(called))
        }
    }

    private fun pumpApart(which: FlowPump) {
        val held = FlowMap.held(s)
        if (mine) stop(FlowPlace.Pump, word(FlowWord.YourPumpName))
        when (which) {
            FlowPump.Omnipod5 -> {
                pumpApp(FlowPlace.Omnipod5, FlowWord.TheOmnipod5App)
            }

            FlowPump.Aaps -> {
                pumpApp(FlowPlace.Aaps, FlowWord.Aaps)
            }

            FlowPump.Medtrum -> {
                way(FlowPlace.Pump, FlowPlace.EasyPatch, FlowVia.Bluetooth)
                way(FlowPlace.EasyPatch, FlowPlace.EasyView, FlowVia.Internet)
                way(FlowPlace.EasyView, FlowPlace.Sukrara, FlowVia.Internet, if (held) FlowNow.Held else now(FlowLink.PumpApp))
                when {
                    held -> say(FlowSay.PumpHeld, pump)
                    works(FlowLink.PumpApp) -> say(FlowSay.PumpOnline, pump, word(FlowWord.EasyPatch), word(FlowWord.EasyView))
                    else -> pumpQuiet(word(FlowWord.EasyView))
                }
            }

            FlowPump.MiniMed -> {
                miniMedPump(held)
            }

            FlowPump.Nightscout -> {
                // another site's pump than the one read now: it has no way here
                if (s.source == FlowSource.Nightscout) {
                    stop(FlowPlace.Pump, grey = true)
                    say(FlowSay.PumpHeld, pump)
                    return
                }
                looper()?.let { stop(FlowPlace.App, it) }
                way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth)
                way(FlowPlace.App, FlowPlace.Nightscout, FlowVia.Internet, if (held) FlowNow.Works else now(FlowLink.Upload))
                way(FlowPlace.Nightscout, FlowPlace.Sukrara, FlowVia.Internet, if (held) FlowNow.Held else now(FlowLink.Account))
                when {
                    held -> say(FlowSay.PumpHeld, pump)

                    works(
                        FlowLink.Upload,
                    ) &&
                        works(
                            FlowLink.Account,
                        )
                    -> say(FlowSay.PumpOnline, pump, looper() ?: word(FlowWord.AnApp), word(FlowWord.Nightscout))

                    else -> say(FlowSay.PumpStopped, pump, word(FlowWord.Nightscout))
                }
            }

            FlowPump.Sukrara, FlowPump.Tandem, FlowPump.Other -> {
                // nothing arrives from it, and nothing more is known: grey, before the first stop
                stop(FlowPlace.Pump, grey = true)
                if (s.source != null) say(FlowSay.PumpNothing, pump)
            }
        }
    }

    /** A 780G beside another sensor: the pump by MiniMed Mobile's notification and CareLink, as far as each is on. */
    private fun miniMedPump(held: Boolean) {
        val phone = s.notification && !mac && s.whose == FlowWhose.Yours
        val online = s.careLink || !phone
        val app = word(FlowWord.MiniMed)
        val account = word(FlowWord.CareLink)
        way(FlowPlace.Pump, FlowPlace.MiniMed, FlowVia.Bluetooth, now(FlowLink.Pump))
        if (phone) way(FlowPlace.MiniMed, FlowPlace.Sukrara, FlowVia.Phone, if (held) FlowNow.Held else now(FlowLink.PumpApp))
        if (online) {
            way(FlowPlace.MiniMed, FlowPlace.CareLink, FlowVia.Internet)
            way(FlowPlace.CareLink, FlowPlace.Sukrara, FlowVia.Internet, if (held) FlowNow.Held else now(FlowLink.CareLink))
        }
        val here = phone && works(FlowLink.PumpApp)
        val there = online && works(FlowLink.CareLink)
        when {
            held -> {
                say(FlowSay.PumpHeld, pump)
            }

            !works(FlowLink.Pump) || (!here && !there) -> {
                pumpQuiet(if (phone || !works(FlowLink.Pump)) app else account)
            }

            here && there -> {
                say(FlowSay.PumpBothWays, pump, app, account)
            }

            here -> {
                say(FlowSay.PumpOnPhone, pump, app)
                if (online) say(FlowSay.NothingThrough, account)
            }

            else -> {
                say(FlowSay.PumpOnline, pump, app, account)
                if (phone) say(FlowSay.NothingThrough, app)
            }
        }
    }

    // MARK: the clinic

    private fun clinic() {
        if (mac) return
        val arrives = ways.any { it.to == FlowPlace.Sukrara && it.now == FlowNow.Works }
        for (send in s.clinic.sends) {
            way(FlowPlace.Sukrara, send.place, FlowVia.Internet, send.now)
            val name = word(FlowWord.of(send.place.id))
            when {
                send.now == FlowNow.Broken -> say(FlowSay.ClinicStopped, name)
                send.now == FlowNow.Waiting -> say(FlowSay.ClinicWaiting, name)
                arrives && send.now == FlowNow.Works -> say(if (send.glucose) FlowSay.ClinicGlucose else FlowSay.ClinicTreatments, name)
            }
        }
        val offer = FlowMap.suggested(s)
        val first = offer.firstOrNull() ?: return
        stop(first, grey = true, note = FlowWord.SetUp, offer = offer)
        way(FlowPlace.Sukrara, first, FlowVia.Internet, FlowNow.Offered)
        say(FlowSay.ClinicOffer, word(FlowWord.of(first.id)))
    }

    // MARK: the lists

    fun list(section: FlowList): FlowPicture {
        when (section) {
            FlowList.Sensor -> {
                way(FlowPlace.Sensor, FlowPlace.Sukrara, FlowVia.Bluetooth)
                say(FlowSay.ListSensor)
                listClinic(FlowWord.LibreOptional, FlowWord.LibreOnly, "Libre")
            }

            FlowList.App -> {
                // on a phone two apps can be here (Juggluco, the Dexcom app); a Mac reads Juggluco alone
                val app = if (mac) FlowPlace.Juggluco else FlowPlace.App
                if (!mac) stop(app, word(FlowWord.AppHere))
                way(FlowPlace.Sensor, app, FlowVia.Bluetooth)
                way(app, FlowPlace.Sukrara, if (mac) FlowVia.Network else FlowVia.Phone)
                say(if (mac) FlowSay.ListNetwork else FlowSay.ListPhone)
                listClinic(FlowWord.Libre2Optional, FlowWord.Libre2Only, "Libre\u00A02")
            }

            FlowList.Online -> {
                way(FlowPlace.Sensor, FlowPlace.App, FlowVia.Bluetooth)
                way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet)
                way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet)
                say(FlowSay.ListOnline)
            }

            FlowList.Other -> {
                stop(FlowPlace.Other, word(if (s.whose == FlowWhose.Theirs) FlowWord.TheirPhone else FlowWord.OtherPhone))
                way(FlowPlace.Sensor, FlowPlace.Other, FlowVia.Either)
                sukrara()
                way(FlowPlace.Other, FlowPlace.Sukrara, FlowVia.Either)
                say(FlowSay.ListOther)
            }

            FlowList.PumpTogether -> {
                way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth)
                way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth)
                if (!mac) way(FlowPlace.App, FlowPlace.Sukrara, FlowVia.Phone)
                way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet)
                way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet)
                say(if (mac) FlowSay.ListTogetherOnline else FlowSay.ListTogether)
            }

            FlowList.PumpApart -> {
                ownWay()
                way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth)
                if (mac) {
                    way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet)
                    way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet)
                } else {
                    way(FlowPlace.App, FlowPlace.Sukrara, FlowVia.Phone)
                }
                say(if (mac) FlowSay.ListApartOnline else FlowSay.ListApart)
            }

            FlowList.PumpNothing -> {
                stop(FlowPlace.Pump, grey = true)
                ownWay()
                say(FlowSay.ListGlucoseOnly)
            }
        }
        sukrara()
        return done()
    }

    /**
     * The glucose's own way in the pump's list, one line for whatever stands on it: by Bluetooth when today's source is
     * on this phone, else Bluetooth or the internet.
     */
    private fun ownWay() {
        val via =
            when (s.source) {
                FlowSource.Sensor, FlowSource.PhoneApp, FlowSource.DexcomApp -> FlowVia.Bluetooth
                FlowSource.LanJuggluco -> FlowVia.Network
                else -> FlowVia.Either
            }
        way(FlowPlace.Sensor, FlowPlace.Sukrara, via)
    }

    /** LibreView in the lists: what the section can do, so said with its condition and never a button. */
    private fun listClinic(
        optional: FlowWord,
        only: FlowWord,
        sensor: String,
    ) {
        if (mac || s.whose != FlowWhose.Yours) return
        val libre = FlowName(FlowWord.Given, sensor)
        for (send in s.clinic.sends) {
            if (send.place == FlowPlace.LibreView) stop(FlowPlace.LibreView, note = only)
            way(FlowPlace.Sukrara, send.place, FlowVia.Internet)
            if (send.place == FlowPlace.LibreView) say(FlowSay.ListLibreViewOn, libre) else say(FlowSay.ListTidepool)
        }
        if (s.clinic.sends.isNotEmpty() || !s.clinic.suggest) return
        stop(FlowPlace.LibreView, grey = true, note = optional)
        way(FlowPlace.Sukrara, FlowPlace.LibreView, FlowVia.Internet, FlowNow.Offered)
        say(FlowSay.ListLibreView, libre)
    }
}
