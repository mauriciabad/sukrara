// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import android.content.res.Resources
import androidx.annotation.StringRes
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.flow.FlowName
import app.mauri.sukrara.core.model.flow.FlowPicture
import app.mauri.sukrara.core.model.flow.FlowSay
import app.mauri.sukrara.core.model.flow.FlowWord

/** The map's words and sentences (contracts/sources/flow.json `words`, `sentences`; `FlowTextsTest`). */
object FlowTexts {
    /** [name] as the map writes it under a stop, or as it goes inside a sentence. */
    fun name(
        res: Resources,
        name: FlowName,
    ): String {
        name.word.brand?.let { return it }
        val id = word(name.word) ?: return name.arg.orEmpty()
        return if (name.arg == null) res.getString(id) else res.getString(id, name.arg)
    }

    /** What TalkBack reads: every sentence, each with a capital whatever word goes first. */
    fun says(
        res: Resources,
        picture: FlowPicture,
    ): String =
        picture.says.joinToString(" ") { s ->
            res.getString(sentence(s.say), *s.args.map { name(res, it) }.toTypedArray()).replaceFirstChar(Char::uppercaseChar)
        }

    @StringRes
    internal fun word(word: FlowWord): Int? =
        when (word) {
            FlowWord.Sensor -> R.string.ds_flow_sensor
            FlowWord.Pump -> R.string.ds_flow_pump
            FlowWord.DexcomApp -> R.string.ds_flow_dexcom_app
            FlowWord.LibreApp -> R.string.ds_flow_libre_app
            FlowWord.Omnipod5 -> R.string.ds_flow_omnipod5
            FlowWord.ItsApp -> R.string.ds_flow_its_app
            FlowWord.AppHere -> R.string.ds_flow_app_here
            FlowWord.ItsAccount -> R.string.ds_flow_its_account
            FlowWord.ThisPhone -> R.string.ds_flow_this_phone
            FlowWord.ThisMac -> R.string.ds_flow_this_mac
            FlowWord.YourPhone -> R.string.ds_flow_your_phone
            FlowWord.OtherPhone -> R.string.ds_flow_other_phone
            FlowWord.TheirPhone -> R.string.ds_flow_their_phone
            FlowWord.NamedSukrara -> R.string.ds_flow_named_sukrara
            FlowWord.YourPumpName -> R.string.ds_flow_your_pump_name
            FlowWord.LibreOptional -> R.string.ds_flow_libre_optional
            FlowWord.Libre2Optional -> R.string.ds_flow_libre2_optional
            FlowWord.LibreOnly -> R.string.ds_flow_libre_only
            FlowWord.Libre2Only -> R.string.ds_flow_libre2_only
            FlowWord.SetUp -> R.string.ds_flow_set_up
            FlowWord.YourSensor -> R.string.ds_flow_your_sensor
            FlowWord.NamedSensor -> R.string.ds_flow_named_sensor
            FlowWord.TheSensor -> R.string.ds_flow_the_sensor
            FlowWord.YourPump -> R.string.ds_flow_your_pump
            FlowWord.NamedPump -> R.string.ds_flow_named_pump
            FlowWord.ThePump -> R.string.ds_flow_the_pump
            FlowWord.AnApp -> R.string.ds_flow_an_app
            FlowWord.TheOmnipod5App -> R.string.ds_flow_the_omnipod5_app
            FlowWord.TheDexcomApp -> R.string.ds_flow_the_dexcom_app
            else -> null
        }

    @StringRes
    internal fun sentence(say: FlowSay): Int =
        when (say) {
            FlowSay.Nothing -> R.string.ds_flow_say_nothing
            FlowSay.ChooseGlucose -> R.string.ds_flow_say_choose_glucose
            FlowSay.Direct -> R.string.ds_flow_say_direct
            FlowSay.DirectDexcom -> R.string.ds_flow_say_direct_dexcom
            FlowSay.DirectPump -> R.string.ds_flow_say_direct_pump
            FlowSay.DirectDexcomPump -> R.string.ds_flow_say_direct_dexcom_pump
            FlowSay.SensorLost -> R.string.ds_flow_say_sensor_lost
            FlowSay.OnPhone -> R.string.ds_flow_say_on_phone
            FlowSay.OnPhoneOnly -> R.string.ds_flow_say_on_phone_only
            FlowSay.OnNetwork -> R.string.ds_flow_say_on_network
            FlowSay.LibreLinkUp -> R.string.ds_flow_say_libre_link_up
            FlowSay.DexcomShare -> R.string.ds_flow_say_dexcom_share
            FlowSay.DexcomSharePump -> R.string.ds_flow_say_dexcom_share_pump
            FlowSay.DexcomOnPhone -> R.string.ds_flow_say_dexcom_on_phone
            FlowSay.DexcomOnPhonePump -> R.string.ds_flow_say_dexcom_on_phone_pump
            FlowSay.Site -> R.string.ds_flow_say_site
            FlowSay.SiteBoth -> R.string.ds_flow_say_site_both
            FlowSay.GlucoseWaiting -> R.string.ds_flow_say_glucose_waiting
            FlowSay.GlucoseStopped -> R.string.ds_flow_say_glucose_stopped
            FlowSay.ThroughPump -> R.string.ds_flow_say_through_pump
            FlowSay.BothOnPhone -> R.string.ds_flow_say_both_on_phone
            FlowSay.BothOnline -> R.string.ds_flow_say_both_online
            FlowSay.BothWays -> R.string.ds_flow_say_both_ways
            FlowSay.BothArriveOnPhone -> R.string.ds_flow_say_both_arrive_on_phone
            FlowSay.BothArriveOnline -> R.string.ds_flow_say_both_arrive_online
            FlowSay.PumpThereGlucoseOnline -> R.string.ds_flow_say_pump_there_glucose_online
            FlowSay.GlucoseOnline -> R.string.ds_flow_say_glucose_online
            FlowSay.BothStopped -> R.string.ds_flow_say_both_stopped
            FlowSay.BothStoppedTwice -> R.string.ds_flow_say_both_stopped_twice
            FlowSay.PumpLost -> R.string.ds_flow_say_pump_lost
            FlowSay.Other -> R.string.ds_flow_say_other
            FlowSay.OtherBoth -> R.string.ds_flow_say_other_both
            FlowSay.OtherStopped -> R.string.ds_flow_say_other_stopped
            FlowSay.OtherNoGlucose -> R.string.ds_flow_say_other_no_glucose
            FlowSay.PumpOnPhone -> R.string.ds_flow_say_pump_on_phone
            FlowSay.PumpOnline -> R.string.ds_flow_say_pump_online
            FlowSay.PumpBothWays -> R.string.ds_flow_say_pump_both_ways
            FlowSay.PumpStopped -> R.string.ds_flow_say_pump_stopped
            FlowSay.PumpWaiting -> R.string.ds_flow_say_pump_waiting
            FlowSay.PumpNotLive -> R.string.ds_flow_say_pump_not_live
            FlowSay.PumpNothing -> R.string.ds_flow_say_pump_nothing
            FlowSay.PumpHeld -> R.string.ds_flow_say_pump_held
            FlowSay.NothingThrough -> R.string.ds_flow_say_nothing_through
            FlowSay.ClinicGlucose -> R.string.ds_flow_say_clinic_glucose
            FlowSay.ClinicTreatments -> R.string.ds_flow_say_clinic_treatments
            FlowSay.ClinicStopped -> R.string.ds_flow_say_clinic_stopped
            FlowSay.ClinicWaiting -> R.string.ds_flow_say_clinic_waiting
            FlowSay.ClinicOffer -> R.string.ds_flow_say_clinic_offer
            FlowSay.ListSensor -> R.string.ds_flow_say_list_sensor
            FlowSay.ListPhone -> R.string.ds_flow_say_list_phone
            FlowSay.ListNetwork -> R.string.ds_flow_say_list_network
            FlowSay.ListOnline -> R.string.ds_flow_say_list_online
            FlowSay.ListOther -> R.string.ds_flow_say_list_other
            FlowSay.ListTogether -> R.string.ds_flow_say_list_together
            FlowSay.ListTogetherOnline -> R.string.ds_flow_say_list_together_online
            FlowSay.ListApart -> R.string.ds_flow_say_list_apart
            FlowSay.ListApartOnline -> R.string.ds_flow_say_list_apart_online
            FlowSay.ListGlucoseOnly -> R.string.ds_flow_say_list_glucose_only
            FlowSay.ListLibreView -> R.string.ds_flow_say_list_libre_view
            FlowSay.ListLibreViewOn -> R.string.ds_flow_say_list_libre_view_on
            FlowSay.ListTidepool -> R.string.ds_flow_say_list_tidepool
        }
}
