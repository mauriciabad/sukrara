#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The Pebble emulator without a window, without sound and only on this machine: stands in for qemu-pebble (PEBBLE_QEMU_PATH).
Q="$HOME/Library/Application Support/Pebble SDK/SDKs/current/toolchain/bin/qemu-pebble"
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
exec "$Q" "${a[@]}"
