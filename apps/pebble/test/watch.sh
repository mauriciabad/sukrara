#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds a program for this computer with the watch's own C, its link, its storage and its words on the stand-in for a watch (watch/):
#   watch.sh <program> <its own .c files…>
# test/run.sh and Android's PebbleMeetsWatchTest use it.
set -e
here="$(cd "$(dirname "$0")/.." && pwd)"
to="$1"
shift
exec ${CC:-cc} -std=gnu11 -O1 -g -Wall -Wextra -Werror -Wno-unused-parameter -fsanitize=address,undefined -fno-sanitize-recover=all \
  -I"$here/test/watch" -I"$here/test" -I"$here/gen" -I"$here/shared" "$here/gen/sk_payload.c" "$here"/shared/sk_*.c \
  "$here/gen/sk_words.c" "$here/shared/pb_link.c" "$here/shared/pb_ring.c" "$here/shared/pb_say.c" "$here/shared/pb_send.c" \
  "$here/shared/pb_store.c" "$here/test/watch/watch.c" "$@" -lm -o "$to"
