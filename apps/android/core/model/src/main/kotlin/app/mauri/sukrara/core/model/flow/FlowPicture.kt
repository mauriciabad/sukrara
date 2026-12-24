// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.flow

/** What a stop of the map is: a device has its sign in a grey disc, an app its icon, an account its icon with a cloud. */
enum class FlowKind { Device, App, Account }

/** Everything that can stand on the map (contracts/sources/flow.json `places`), in the order the map reads them. */
enum class FlowPlace(
    val id: String,
    val kind: FlowKind,
) {
    Sensor("sensor", FlowKind.Device),
    DexcomApp("dexcomApp", FlowKind.App),
    Juggluco("juggluco", FlowKind.App),
    LibreApp("libreApp", FlowKind.App),
    Pump("pump", FlowKind.Device),
    MiniMed("miniMed", FlowKind.App),
    Omnipod5("omnipod5", FlowKind.App),
    Aaps("aaps", FlowKind.App),
    EasyPatch("easyPatch", FlowKind.App),

    /** An app Sukrara can't name, or whose name only the site says (Loop, Trio…). */
    App("app", FlowKind.App),
    CareLink("careLink", FlowKind.Account),
    LibreLinkUp("libreLinkUp", FlowKind.Account),
    DexcomShare("dexcomShare", FlowKind.Account),
    Nightscout("nightscout", FlowKind.Account),
    EasyView("easyView", FlowKind.Account),

    /** An account in general (the lists). */
    Account("account", FlowKind.Account),

    /** Sukrara on another device. */
    Other("other", FlowKind.App),

    /** This Sukrara: where the ways meet. */
    Sukrara("sukrara", FlowKind.App),
    LibreView("libreView", FlowKind.Account),
    Tidepool("tidepool", FlowKind.Account),
    ;

    companion object {
        fun of(id: String): FlowPlace = entries.first { it.id == id }
    }
}

/** How a way goes, and so its sign and its line (dashed = it needs the internet). */
enum class FlowVia(
    val id: String,
    val dashed: Boolean,
) {
    Bluetooth("bluetooth", false),

    /** From one app to another on this phone: its notification, a broadcast, its web server. */
    Phone("phone", false),

    /** The home network. */
    Network("network", false),
    Internet("internet", true),

    /** Bluetooth, the internet or both: it can go either way, or this device can't tell. */
    Either("either", true),
}

/** What goes on in a way. Only [Works] is drawn whole: nothing else may look as if data came. */
enum class FlowNow(
    val id: String,
) {
    Works("works"),

    /** Nothing has come yet, and nothing is wrong (a sensor warming up, a pump app just allowed): faint. */
    Waiting("waiting"),

    /** It stopped: red up to the broken link, faint after it. */
    Broken("broken"),

    /** It comes, and Sukrara doesn't show it (docs/44 "Whose pump"): it ends at the crossed-out eye. */
    Held("held"),

    /** Not set up; the person could: faint. */
    Offered("offered"),
    ;

    companion object {
        fun of(id: String): FlowNow = entries.first { it.id == id }
    }
}

/** The words of the map (flow.json `words`, both apps' strings). `%1$s` = [FlowName.arg]. */
enum class FlowWord(
    val id: String,
    /** A brand's name, the same in every language; null = a word, in the strings. */
    val brand: String? = null,
) {
    Sensor("sensor"),
    Pump("pump"),
    Juggluco("juggluco", "Juggluco"),
    DexcomApp("dexcomApp"),
    LibreApp("libreApp"),
    MiniMed("miniMed", "MiniMed Mobile"),
    Omnipod5("omnipod5"),
    Aaps("aaps", "AAPS"),
    EasyPatch("easyPatch", "EasyPatch"),
    ItsApp("itsApp"),

    /** An app on this phone that reads the sensor: which one, the rows under the map say. */
    AppHere("appHere"),
    ItsAccount("itsAccount"),
    CareLink("careLink", "CareLink"),
    LibreLinkUp("libreLinkUp", "LibreLinkUp"),
    DexcomShare("dexcomShare", "Dexcom Share"),
    Nightscout("nightscout", "Nightscout"),
    EasyView("easyView", "EasyView"),
    LibreView("libreView", "LibreView"),
    Tidepool("tidepool", "Tidepool"),
    Sukrara("sukrara", "Sukrara"),
    ThisPhone("thisPhone"),
    ThisMac("thisMac"),
    YourPhone("yourPhone"),
    OtherPhone("otherPhone"),
    TheirPhone("theirPhone"),

    /** *Ana's Sukrara*. */
    NamedSukrara("namedSukrara"),

    /** [FlowName.arg] as it is: a name the site says. */
    Given("given"),

    /** Your pump on a map of someone else's glucose. */
    YourPumpName("yourPumpName"),

    // a note under a name
    LibreOptional("libreOptional"),
    Libre2Optional("libre2Optional"),
    LibreOnly("libreOnly"),
    Libre2Only("libre2Only"),
    SetUp("setUp"),

    // inside a sentence
    YourSensor("yourSensor"),
    NamedSensor("namedSensor"),
    TheSensor("theSensor"),
    YourPump("yourPump"),
    NamedPump("namedPump"),
    ThePump("thePump"),
    AnApp("anApp"),
    TheOmnipod5App("theOmnipod5App"),
    TheDexcomApp("theDexcomApp"),
    ;

    companion object {
        fun of(id: String): FlowWord = entries.first { it.id == id }
    }
}

/** A [word] with what goes in it (a person's name, an app's). */
data class FlowName(
    val word: FlowWord,
    val arg: String? = null,
)

/**
 * One circle of the map. [grey]: not connected, or nothing arrives from it. [offer]: what the person could set up here
 * (the clinic), the first one drawn; not empty = the stop is a button that leads there.
 */
data class FlowStop(
    val place: FlowPlace,
    val name: FlowName,
    val grey: Boolean = false,
    val note: FlowWord? = null,
    val offer: List<FlowPlace> = emptyList(),
) {
    companion object {
        /** What [place] is called when nothing says another name. */
        fun usual(place: FlowPlace): FlowName =
            FlowName(
                when (place) {
                    FlowPlace.App -> FlowWord.ItsApp
                    FlowPlace.Account -> FlowWord.ItsAccount
                    FlowPlace.Other -> FlowWord.OtherPhone
                    else -> FlowWord.of(place.id)
                },
            )
    }
}

/** One way between two stops. */
data class FlowWay(
    val from: FlowPlace,
    val to: FlowPlace,
    val via: FlowVia,
    val now: FlowNow = FlowNow.Works,
)

/** A sentence of what TalkBack reads (flow.json `sentences`); its first letter is a capital whatever goes first. */
data class FlowSaid(
    val say: FlowSay,
    val args: List<FlowName> = emptyList(),
)

/** The map, before any place or size: what [FlowMap] makes and [FlowLayout] puts on the page. */
data class FlowPicture(
    val stops: List<FlowStop>,
    val ways: List<FlowWay>,
    val says: List<FlowSaid>,
) {
    /**
     * The stops that have nothing to send: no device, and nothing comes to them. Their ways are faint, so what still
     * arrives is what is still dark.
     */
    val idle: Set<FlowPlace> by lazy {
        val out = mutableSetOf<FlowPlace>()
        repeat(stops.size) {
            for (s in stops) {
                val into = ways.filter { it.to == s.place }
                if (s.place.kind != FlowKind.Device && into.isNotEmpty() &&
                    into.all { it.now != FlowNow.Works || it.from in out }
                ) {
                    out += s.place
                }
            }
        }
        out
    }

    /** [w] is drawn faint: nothing goes through it. */
    fun faint(w: FlowWay): Boolean = w.from in idle || w.now == FlowNow.Waiting || w.now == FlowNow.Offered
}
