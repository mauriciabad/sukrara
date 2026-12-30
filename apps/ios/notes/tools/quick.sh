#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# quick.sh <branch> [test filter] [page …] : does the pushed branch compile, do its near tests pass, what do its pages look like. On GitHub.
#   filter: as for `swift test --filter`; `near` or nothing = the test files your branch changed; `none` = only compile; `all`; `-` = no tests, only pages
#   page: [scene:]page[:light,dark,es,ax][?argument=value&…], what `-page` opens (DebugPage.swift, and your rows and pictures in Places), `home`, or `build` = only build the app
#   KOTLIN=1 before it: with Android's sharing engine (minutes more; tests of Tests/PhoneSharingTests get it by themselves)
# Waits without a word, then says what happened. Exit: 0 all right, 1 something failed, 2 asked wrongly, 3 replaced by your newer call, or joined into ios-wave, 4 GitHub.
exec python3 -u "$(dirname "$0")/quick.py" "$@"
