// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.annotation.StringRes
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.icons.Service

/** THE names of the pumps a person chooses from (Settings › Source, setup): makers' and apps' names, not translated. */
@get:StringRes
val PumpSystem.nameRes: Int
    get() =
        when (this) {
            PumpSystem.MiniMed -> R.string.ds_pump_minimed
            PumpSystem.Nightscout -> R.string.ds_pump_loop
            PumpSystem.Sukrara -> R.string.ds_source_short_sukrara
            PumpSystem.Omnipod5 -> R.string.ds_pump_omnipod5
            PumpSystem.Aaps -> R.string.ds_pump_aaps
            PumpSystem.Medtrum -> R.string.ds_pump_medtrum
            PumpSystem.Tandem -> R.string.ds_pump_tslim
            PumpSystem.TandemMobi -> R.string.ds_pump_mobi
            PumpSystem.Other -> R.string.ds_pump_yours
        }

/** The app or account Sukrara reads this pump from; null = none. */
val PumpSystem.service: Service?
    get() =
        when (this) {
            PumpSystem.MiniMed -> Service.MiniMed
            PumpSystem.Nightscout -> Service.Nightscout
            PumpSystem.Sukrara -> Service.Sukrara
            PumpSystem.Omnipod5 -> Service.Omnipod5
            PumpSystem.Aaps -> Service.Aaps
            PumpSystem.Medtrum -> Service.EasyPatch
            PumpSystem.Tandem, PumpSystem.TandemMobi, PumpSystem.Other -> null
        }
