<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# Nightscout as a source

The Nightscout source's cases (docs/44 step 1, docs/54 I1), every file written by `generate.py`
(`python3 -I generate.py`; change a case there, never the JSON). Android (`NightscoutSourceContractTest`,
`NsPumpContractTest`) and the Mac (`NightscoutContractTests`, `NightscoutPumpTests`) pass every case.

| File | What |
|---|---|
| `entries.json` | glucose entries → readings |
| `treatments.json` | the treatments both ways (`cases`); the pump's treatments (`pump`, `pumpNow`) |
| `devicestatus.json` | the pump's `devicestatus`, uploader by uploader |
| `sites.json` | the site's address |
| `sensor-life.json` | the sensor's life from *Sensor Start* |
| `poll.json` | when the site is asked again |

## The pump's cases: whose samples

Each pump case starts from an uploader's own documented sample, test fixture or serializer (times moved to the cases'
now), pinned to the commit read:

| Uploader | Source |
|---|---|
| AAPS 4.0.1 | [examples.json](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/core/nssdk/src/commonMain/kotlin/app/aaps/core/nssdk/remotemodel/examples.json) (its own devicestatus and treatment samples), [PumpStatusProviderImpl.kt](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/implementation/src/commonMain/kotlin/app/aaps/implementation/pump/PumpStatusProviderImpl.kt) (`pump`, "50+ U"), [TreatmentMapper.kt](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/core/nssdk/src/commonMain/kotlin/app/aaps/core/nssdk/mapper/TreatmentMapper.kt), [RunningModeExtension.kt](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/plugins/sync/src/commonMain/kotlin/app/aaps/plugins/sync/nsclientV3/extensions/RunningModeExtension.kt) (`OpenAPS Offline`) |
| AAPS 3.4.2.6 | the pod's 75 U stand-in: [OmnipodDashPumpPlugin.kt](https://github.com/nightscout/AndroidAPS/blob/598e2eb39c7e15876e4c42876a2162bffcb4fe5f/pump/omnipod/dash/src/main/kotlin/app/aaps/pump/omnipod/dash/OmnipodDashPumpPlugin.kt), [#5572](https://github.com/nightscout/AndroidAPS/issues/5572) |
| Loop 3.8.2 | NightscoutKit [models](https://github.com/LoopKit/NightscoutKit/tree/ece8646e2b51594a9ab3a693f06cb75b91386ed9/Sources/NightscoutKit/Models) (DeviceStatus, PumpStatus, LoopStatus, treatments), NightscoutService [extensions](https://github.com/LoopKit/NightscoutService/tree/a2723bbcb4014ac079c09c310d62484761aedf04/NightscoutServiceKit/Extensions) (StoredDosingDecision, DoseEntry, OverrideTreament, StoredSettings: `loopSettings.dosingEnabled`) |
| Trio 1.0.2 | [NightscoutStatus.swift](https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Models/NightscoutStatus.swift), [DosingMode.swift](https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Models/DosingMode.swift), [PumpHistoryStorage.swift](https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/APS/Storage/PumpHistoryStorage.swift), [OverrideStorage.swift](https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/APS/Storage/OverrideStorage.swift) |
| OpenAPS (oref0) | [ns-status.js](https://github.com/openaps/oref0/blob/88cf032aa74ff25f69464a7d9cd601ee3940c0b3/bin/ns-status.js), its fixture in [command-behavior.tests.sh](https://github.com/openaps/oref0/blob/88cf032aa74ff25f69464a7d9cd601ee3940c0b3/tests/command-behavior.tests.sh) |
| tconnectsync | [parser/nightscout.py](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/parser/nightscout.py), its fixtures in [tests/sync/tandemsource](https://github.com/jwoglom/tconnectsync/tree/96627162f7344f058e02e77bbb4461e6df5f2336/tests/sync/tandemsource) |
| Glooko (nightscout-connect) | [lib/sources/glooko](https://github.com/nightscout/nightscout-connect/tree/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/glooko) (map.js, convert.js, pump-state.js) |
| Nightscout | [pump.js](https://github.com/nightscout/cgm-remote-monitor/blob/c6a0d8ed65637bc90d3090e6e7a0f752041c57fd/lib/plugins/pump.js) (an Insulet pump with no reservoir shows "50+ U"), [profile API](https://github.com/nightscout/cgm-remote-monitor/blob/c6a0d8ed65637bc90d3090e6e7a0f752041c57fd/lib/api/profile/index.js) (`/profile/current`) |
