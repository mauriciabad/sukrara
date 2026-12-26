#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The Pebble emulator without a window, without sound and only on this machine: stands in for qemu-pebble (PEBBLE_QEMU_PATH).
Q="$HOME/Library/Application Support/Pebble SDK/SDKs/current/toolchain/bin/qemu-pebble"
[ -x "$Q" ] || Q="$HOME/.local/share/pebble-sdk/SDKs/current/toolchain/bin/qemu-pebble" # Linux
[ -x "$Q" ] || Q="$(find "$HOME/.local/share/pebble-sdk/SDKs/" -name qemu-pebble -type f 2>/dev/null | head -1)"
[ -x "$Q" ] || Q=qemu-pebble
a=()
for x in "$@"; do
  case "$x" in
    driver=*) x="driver=none,id=audio0" ;;
    sdl*) x="none" ;;
    tcp::*) x="tcp:127.0.0.1:${x#tcp::}" ;;
  esac
  a+=("$x")
done
[ -z "${QEMU_PIDS:-}" ] || echo $$ >> "$QEMU_PIDS" # test/screens/screens.py ends it if it never answers
exec "$Q" "${a[@]}"
