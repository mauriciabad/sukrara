#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
cd ~/sukrara-backups/ios-foundation; P=()
for p in otherSensors otherSensorG7 otherSensorSettings otherSensorHome; do P+=("$p:es,dark,ax"); done
for s in searching waitsForApp isItYours; do P+=("otherSensorHome:es,dark,ax?otherSensor=$s"); done
for s in notFound found noSession calibration error; do P+=("otherSensorHome:es?otherSensor=$s"); done
P+=("otherSensorSettings:es,ax?otherSensor=isItYours" "otherSensorSettings:es?otherSensor=waitsForApp" "whereFrom:es")
KOTLIN=1 ./quick.sh sensors-next "${1:-all}" "${P[@]}"
