#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# test.sh: builds Android's Kotlin for Apple and tries the wearer's sharing on this Mac, over a relay of its own.
cd "$(dirname "$0")" || exit 1
../Kotlin/build.sh -q :sharing:assembleSukraraKotlinReleaseXCFramework && swift test "$@"
