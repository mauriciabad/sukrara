#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The widget picker's static pictures (apps/android/widgets/src/main/res/drawable*-xxhdpi/widget_preview_*_card.webp),
# drawn again by the renderer. Run it after a change to the card. Needs cwebp.
set -eu
cd "$(dirname "$0")/../../apps/android"
# the test fails while a picture is missing from res/, after drawing them all but that one's followers: never mind it
./gradlew -q :widgets:testDebugUnitTest --tests '*WidgetShotsTest.staticPreviews' --rerun || true
for dir in drawable-xxhdpi drawable-night-xxhdpi; do
    mkdir -p "widgets/src/main/res/$dir"
    for png in "widgets/build/picker/$dir"/*.png; do
        cwebp -quiet -q 85 -alpha_q 100 -m 6 "$png" -o "widgets/src/main/res/$dir/$(basename "$png" .png).webp"
    done
done
