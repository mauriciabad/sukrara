// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.newsensor

import androidx.annotation.StringRes
import app.mauri.sukrara.feature.sensor.R
import app.mauri.sukrara.feature.sensor.anyRunning
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.sensor.IdKind
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.SensorSetup
import app.mauri.sukrara.sensor.ble.LinkStatus

/** A button on a new-sensor page. The screen turns each into an intent, a permission request or a machine event. */
enum class NewSensorAction(
    @param:StringRes val label: Int,
) {
    TryAgain(R.string.newsensor_action_try_again),
    SignIn(R.string.newsensor_action_sign_in),
    NfcSettings(R.string.newsensor_action_nfc_settings),
    BluetoothSettings(R.string.newsensor_action_bt_settings),
    AllowBluetooth(R.string.newsensor_action_allow),
    AllowNotifications(R.string.newsensor_action_allow),
    AppSettings(R.string.newsensor_action_app_settings),
    Continue(R.string.newsensor_action_continue),
    ContinueAnyway(R.string.newsensor_action_continue_anyway),
    Pair(R.string.newsensor_action_pair),
    NotNow(R.string.newsensor_action_not_now),
    UseJuggluco(R.string.newsensor_action_use_juggluco),

    /** The Dexcom app is on another phone, so nothing can be read beside it here: what it shares online instead. */
    UseDexcomShare(R.string.newsensor_action_use_dexcom_share),

    /** Goes on past the takeover warning. */
    TakeOver(R.string.newsensor_action_take_over),

    /** The sensor the scan found is the one the person wears (#133). */
    UseIt(R.string.newsensor_action_use_it),

    /** Skip the device the scan found and look on (#133): an old sensor still bonded, or one never authenticated. */
    LookForAnother(R.string.newsensor_action_look_for_another),

    /** The sensor that still gives readings stays: leaves the flow, as the page's main button (#375). */
    Wait(R.string.newsensor_action_wait),

    /** Ends it and goes on. */
    PairNow(R.string.newsensor_action_pair_now),
    Cancel(R.string.newsensor_action_cancel),
    Close(R.string.newsensor_action_close),
    Done(R.string.newsensor_action_done),
    ;

    /** Leaves the flow (shown as the last, quiet button). */
    val isExit: Boolean get() = this == Cancel || this == Close || this == Done
}

/**
 * What one step shows: plain-words [title] and [text], an optional [note], a spinner while [busy], and its buttons
 * (the first is the main one). Pure, so the "every state has a way out" rule is a unit test (NewSensorPageTest).
 */
data class NewSensorPage(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    val actions: List<NewSensorAction>,
    @param:StringRes val note: Int? = null,
    /** The button [note] is about: it stands right over that one, not over them all. */
    val noteOf: NewSensorAction? = null,
    val busy: Boolean = false,
    /** Filled into the title's and the text's `%1$s` (a family's brand name, not translated; a found sensor's start). */
    val arg: String? = null,
    /** The warning look (the untested-sensor confirmation). */
    val warning: Boolean = false,
    /** The first button outlined, not filled: the page's rows hold what to do first (an app to force-stop). */
    val quietMain: Boolean = false,
)

fun NewSensorStep.page(): NewSensorPage =
    when (this) {
        NewSensorStep.Idle -> {
            NewSensorPage(R.string.newsensor_checking_title, R.string.newsensor_checking_text, listOf(NewSensorAction.Cancel), busy = true)
        }

        is NewSensorStep.ChooseSensor -> {
            NewSensorPage(
                R.string.newsensor_choose_title,
                R.string.newsensor_choose_text,
                listOf(NewSensorAction.Cancel),
            )
        }

        is NewSensorStep.ConfirmUntested -> {
            NewSensorPage(
                R.string.newsensor_untested_title,
                R.string.newsensor_untested_text,
                listOf(NewSensorAction.ContinueAnyway, NewSensorAction.Cancel),
                arg = profile.label,
                warning = true,
            )
        }

        is NewSensorStep.SensorSetupStep -> {
            val dexcom = profile in DEXCOM
            NewSensorPage(
                R.string.newsensor_setup_title,
                when (val setup = profile.setup) {
                    is SensorSetup.TypedId -> {
                        if (setup.kind ==
                            IdKind.TransmitterId
                        ) {
                            R.string.newsensor_setup_transmitter_text
                        } else {
                            R.string.newsensor_setup_serial_text
                        }
                    }

                    is SensorSetup.BlePasskey -> {
                        R.string.newsensor_setup_pin_text
                    }

                    else -> {
                        R.string.newsensor_setup_vendor_text
                    }
                },
                if (dexcom) {
                    listOf(NewSensorAction.Pair, NewSensorAction.UseDexcomShare, NewSensorAction.Cancel)
                } else {
                    listOf(NewSensorAction.Pair, NewSensorAction.Cancel)
                },
                note = R.string.newsensor_dexcom_elsewhere.takeIf { dexcom },
                noteOf = NewSensorAction.UseDexcomShare,
                arg = profile.label,
            )
        }

        NewSensorStep.CoreMissing -> {
            NewSensorPage(
                R.string.newsensor_core_missing_title,
                R.string.newsensor_core_missing_text,
                listOf(NewSensorAction.UseJuggluco, NewSensorAction.Cancel),
            )
        }

        NewSensorStep.NoNfc -> {
            NewSensorPage(
                R.string.newsensor_no_nfc_title,
                R.string.newsensor_no_nfc_text,
                listOf(NewSensorAction.UseJuggluco, NewSensorAction.Cancel),
            )
        }

        // the text's and the note's times are the screen's: the warm-up's length, and when the sensor ends
        is NewSensorStep.StillWorking -> {
            NewSensorPage(
                R.string.newsensor_working_title,
                if (sensor.juggluco) R.string.newsensor_working_juggluco_text else R.string.newsensor_working_text,
                listOf(NewSensorAction.Wait, NewSensorAction.PairNow),
                note =
                    when {
                        sensor.pastEnd -> R.string.newsensor_working_past_end
                        sensor.endsAt != null -> R.string.newsensor_working_ends
                        else -> null
                    },
            )
        }

        NewSensorStep.NfcOff -> {
            NewSensorPage(
                R.string.newsensor_nfc_off_title,
                R.string.newsensor_nfc_off_text,
                listOf(NewSensorAction.NfcSettings, NewSensorAction.Cancel),
            )
        }

        NewSensorStep.NeedsLibreViewSignIn -> {
            NewSensorPage(
                R.string.newsensor_signin_title,
                R.string.newsensor_signin_text,
                listOf(NewSensorAction.SignIn, NewSensorAction.Cancel),
            )
        }

        // the rows ([StopAppSteps]) carry the main action while an app runs: *Continue anyway* is then the quiet one
        is NewSensorStep.StopOtherApps -> {
            NewSensorPage(
                if (apps.size > 1) R.string.newsensor_stop_apps_title else R.string.newsensor_stop_app_title,
                R.string.newsensor_stop_text,
                listOf(if (apps.anyRunning) NewSensorAction.ContinueAnyway else NewSensorAction.Continue, NewSensorAction.Cancel),
                quietMain = apps.anyRunning,
            )
        }

        // the Libre app's rows only where it is installed (it may hold the sensor from another phone)
        is NewSensorStep.TakeoverFromLibreApp -> {
            NewSensorPage(
                R.string.newsensor_takeover_libre_title,
                if (apps.isEmpty()) R.string.newsensor_takeover_libre_text else R.string.newsensor_takeover_libre_text_here,
                listOf(NewSensorAction.TakeOver, NewSensorAction.Cancel),
                note = R.string.newsensor_takeover_libre_back,
                quietMain = apps.anyRunning,
            )
        }

        NewSensorStep.NeedsBluetoothPermission -> {
            NewSensorPage(
                R.string.newsensor_bt_permission_title,
                R.string.newsensor_bt_permission_text,
                listOf(NewSensorAction.AllowBluetooth, NewSensorAction.AppSettings, NewSensorAction.Cancel),
            )
        }

        NewSensorStep.BluetoothOff -> {
            NewSensorPage(
                R.string.newsensor_bt_off_title,
                R.string.newsensor_bt_off_text,
                listOf(NewSensorAction.BluetoothSettings, NewSensorAction.Cancel),
            )
        }

        NewSensorStep.NeedsNotifications -> {
            NewSensorPage(
                R.string.newsensor_notifications_title,
                R.string.newsensor_notifications_text,
                listOf(NewSensorAction.AllowNotifications, NewSensorAction.NotNow, NewSensorAction.Cancel),
            )
        }

        NewSensorStep.WaitingForTap -> {
            NewSensorPage(R.string.newsensor_tap_title, R.string.newsensor_tap_text, listOf(NewSensorAction.Cancel))
        }

        // the tap is being read: no way out for these few seconds (stopping could lose a started sensor's pairing)
        NewSensorStep.ReadingNfc -> {
            NewSensorPage(R.string.newsensor_reading_title, R.string.newsensor_reading_text, emptyList(), busy = true)
        }

        is NewSensorStep.NfcFailed -> {
            when (cause) {
                NfcFailure.MovedTooSoon -> {
                    NewSensorPage(
                        R.string.newsensor_failed_moved_title,
                        R.string.newsensor_failed_moved_text,
                        listOf(NewSensorAction.TryAgain, NewSensorAction.UseJuggluco, NewSensorAction.Done),
                    )
                }

                NfcFailure.Libre2 -> {
                    NewSensorPage(
                        R.string.newsensor_failed_libre2_title,
                        R.string.newsensor_failed_libre2_text,
                        listOf(NewSensorAction.UseJuggluco, NewSensorAction.Done),
                    )
                }

                NfcFailure.OtherSensor -> {
                    NewSensorPage(
                        R.string.newsensor_failed_not_libre3_title,
                        R.string.newsensor_failed_not_libre3_text,
                        listOf(NewSensorAction.UseJuggluco, NewSensorAction.Done),
                    )
                }

                // a card or another tag answered: the sensor itself can still be tapped
                NfcFailure.NotASensor -> {
                    NewSensorPage(
                        R.string.newsensor_failed_not_sensor_title,
                        R.string.newsensor_failed_not_sensor_text,
                        listOf(NewSensorAction.TryAgain, NewSensorAction.Done),
                    )
                }

                NfcFailure.SensorEnded -> {
                    NewSensorPage(
                        R.string.newsensor_failed_ended_title,
                        R.string.newsensor_failed_ended_text,
                        listOf(NewSensorAction.TryAgain, NewSensorAction.UseJuggluco, NewSensorAction.Done),
                    )
                }
            }
        }

        NewSensorStep.TakeoverFailed -> {
            NewSensorPage(
                R.string.newsensor_takeover_title,
                R.string.newsensor_takeover_other_text,
                listOf(NewSensorAction.TryAgain, NewSensorAction.Done),
            )
        }

        // the scan found a sensor started well before this pairing (#133): is it the one being worn?
        is NewSensorStep.ConnectingBle if link is LinkStatus.ConfirmSensor -> {
            NewSensorPage(
                R.string.newsensor_confirm_title,
                R.string.newsensor_confirm_text,
                listOf(NewSensorAction.UseIt, NewSensorAction.LookForAnother, NewSensorAction.Close),
                arg = Freshness.timeText(link.startEpoch, since.epochSecond),
            )
        }

        is NewSensorStep.ConnectingBle -> {
            NewSensorPage(
                R.string.newsensor_connecting_title,
                when {
                    link == LinkStatus.Scanning -> R.string.newsensor_scanning_text
                    link == LinkStatus.SensorNotFound -> R.string.newsensor_not_found_text
                    link == LinkStatus.EnterPin -> R.string.newsensor_enter_pin_text
                    link == LinkStatus.WaitingForVendorApp -> R.string.newsensor_vendor_app_text
                    link == LinkStatus.NoSession -> R.string.newsensor_no_session_text
                    profile.needsScan -> R.string.newsensor_scanning_text
                    activated -> R.string.newsensor_connecting_started_text
                    else -> R.string.newsensor_connecting_paired_text
                },
                // a G7 the Dexcom app never authenticates (it moved to the new sensor): a way to look for that one (#133)
                if (link == LinkStatus.WaitingForVendorApp) {
                    listOf(NewSensorAction.LookForAnother, NewSensorAction.Close)
                } else {
                    listOf(NewSensorAction.Close)
                },
                note = R.string.newsensor_keeps_going,
                busy = true,
            )
        }

        is NewSensorStep.BleFailed -> {
            when (cause) {
                BleFailure.BluetoothOff -> {
                    NewSensorPage(
                        R.string.newsensor_bt_off_title,
                        R.string.newsensor_ble_off_text,
                        listOf(NewSensorAction.BluetoothSettings, NewSensorAction.TryAgain, NewSensorAction.Close),
                    )
                }

                BleFailure.PermissionMissing -> {
                    NewSensorPage(
                        R.string.newsensor_bt_permission_title,
                        R.string.newsensor_ble_permission_text,
                        listOf(NewSensorAction.AllowBluetooth, NewSensorAction.AppSettings, NewSensorAction.Close),
                    )
                }

                BleFailure.WrongId, BleFailure.Refused, BleFailure.BondFailed -> {
                    NewSensorPage(
                        R.string.newsensor_pair_failed_title,
                        when (cause) {
                            BleFailure.WrongId -> R.string.newsensor_wrong_id_text
                            BleFailure.Refused -> R.string.newsensor_refused_text
                            else -> R.string.newsensor_bond_failed_text
                        },
                        listOf(NewSensorAction.TryAgain, NewSensorAction.Close),
                    )
                }

                BleFailure.Timeout -> {
                    NewSensorPage(
                        R.string.newsensor_ble_timeout_title,
                        R.string.newsensor_ble_timeout_text,
                        listOf(NewSensorAction.TryAgain, NewSensorAction.Close),
                        note = R.string.newsensor_keeps_going,
                    )
                }
            }
        }

        is NewSensorStep.WarmingUp -> {
            NewSensorPage(
                R.string.newsensor_warming_title,
                R.string.newsensor_warming_text,
                listOf(NewSensorAction.Close),
                note = R.string.newsensor_keeps_going,
            )
        }

        NewSensorStep.Ready -> {
            NewSensorPage(R.string.newsensor_ready_title, R.string.newsensor_ready_text, listOf(NewSensorAction.Done))
        }

        NewSensorStep.UsingJuggluco -> {
            NewSensorPage(R.string.newsensor_juggluco_title, R.string.newsensor_juggluco_text, listOf(NewSensorAction.Done))
        }

        // the screen closes itself on these two (they show for one frame at most)
        NewSensorStep.LeftRunning -> {
            NewSensorPage(R.string.newsensor_connecting_title, R.string.newsensor_keeps_going, listOf(NewSensorAction.Done))
        }

        NewSensorStep.Cancelled -> {
            NewSensorPage(R.string.newsensor_screen_title, R.string.newsensor_checking_text, listOf(NewSensorAction.Done))
        }
    }

/** The families whose app can share with Dexcom Share. */
private val DEXCOM = setOf(SensorProfile.DexcomG7, SensorProfile.DexcomG7Long, SensorProfile.DexcomG6)
