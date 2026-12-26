// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.flow

/** The sentences of the map (contracts/sources/flow.json `sentences` has each text; both apps' strings hold the same). */
enum class FlowSay(
    val id: String,
) {
    // nothing connected
    Nothing("nothing"),
    ChooseGlucose("chooseGlucose"),

    // the glucose
    Direct("direct"),
    DirectDexcom("directDexcom"),
    DirectPump("directPump"),
    DirectDexcomPump("directDexcomPump"),
    SensorLost("sensorLost"),
    OnPhone("onPhone"),
    OnPhoneOnly("onPhoneOnly"),
    OnNetwork("onNetwork"),
    LibreLinkUp("libreLinkUp"),
    DexcomShare("dexcomShare"),
    DexcomSharePump("dexcomSharePump"),
    DexcomOnPhone("dexcomOnPhone"),
    DexcomOnPhonePump("dexcomOnPhonePump"),
    Site("site"),
    SiteBoth("siteBoth"),
    GlucoseWaiting("glucoseWaiting"),
    GlucoseStopped("glucoseStopped"),
    ThroughPump("throughPump"),
    BothOnPhone("bothOnPhone"),
    BothOnline("bothOnline"),
    BothWays("bothWays"),
    BothArriveOnPhone("bothArriveOnPhone"),
    BothArriveOnline("bothArriveOnline"),
    PumpThereGlucoseOnline("pumpThereGlucoseOnline"),
    GlucoseOnline("glucoseOnline"),
    BothStopped("bothStopped"),
    BothStoppedTwice("bothStoppedTwice"),
    PumpLost("pumpLost"),
    Other("other"),
    OtherBoth("otherBoth"),
    OtherStopped("otherStopped"),
    OtherNoGlucose("otherNoGlucose"),

    // the pump, when it has a way of its own
    PumpOnPhone("pumpOnPhone"),
    PumpOnline("pumpOnline"),
    PumpBothWays("pumpBothWays"),
    PumpStopped("pumpStopped"),
    PumpWaiting("pumpWaiting"),
    PumpNotLive("pumpNotLive"),
    PumpNothing("pumpNothing"),
    PumpHeld("pumpHeld"),
    NothingThrough("nothingThrough"),

    // the clinic
    ClinicGlucose("clinicGlucose"),
    ClinicTreatments("clinicTreatments"),
    ClinicStopped("clinicStopped"),
    ClinicWaiting("clinicWaiting"),
    ClinicOffer("clinicOffer"),

    // the lists
    ListSensor("listSensor"),
    ListPhone("listPhone"),
    ListNetwork("listNetwork"),
    ListOnline("listOnline"),
    ListOther("listOther"),
    ListTogether("listTogether"),
    ListTogetherOnline("listTogetherOnline"),
    ListApart("listApart"),
    ListApartOnline("listApartOnline"),
    ListGlucoseOnly("listGlucoseOnly"),
    ListLibreView("listLibreView"),
    ListLibreViewOn("listLibreViewOn"),
    ListTidepool("listTidepool"),
    ;

    companion object {
        fun of(id: String): FlowSay = entries.first { it.id == id }
    }
}
