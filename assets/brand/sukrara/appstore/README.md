<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# Sukrara — Mac App Store screenshots

`screenshots.html` lays out the Mac App Store screenshots: 2880 × 1800, Apple's largest Mac size, no alpha. Each one
puts real `sukrara-snap` renders on the brand gradient: the menu bar title and panel, windows and widgets. It adds a
caption (en or es), a plain window frame and a plain menu bar. The data in every picture is `sukrara-snap`'s synthetic
data: Marta and the made-up example day (website/README.md › Pictures). Never a person's. The seven shots are `hero`, `alerts`,
`pump`, `follow`, `widgets`, `report` and `dark`.

Make them on the Mac, from the repo root. First, the raw renders (a debug build, offline, nothing posted):

```sh
cd apps/macos && swift build --product sukrara-snap && SNAP="$(swift build --product sukrara-snap --show-bin-path)/sukrara-snap"
R=~/Pictures/sukrara-appstore/raw
for s in windows showcase; do "$SNAP" $s $R/en/$s; "$SNAP" $s-es $R/es/$s; done
"$SNAP" showcase-low $R/en/showcase; "$SNAP" showcase-low-es $R/es/showcase
cd ../..
```

The `windows` renders take the screen's own scale, so run `sukrara-snap` on a Mac with a Retina screen. When this Mac has no room
to build it, let GitHub's Mac build it and run it here. An Xcode older than 27 leaves the texts uncompiled there, and the Spanish renders
come out in English: `xcrun xcstringstool compile <bundle>/Localizable.xcstrings --output-directory <bundle>` first.

Then the screenshots, with headless Chrome. Check that they have no alpha channel:

```sh
n=1; for s in hero alerts pump follow widgets report dark; do for l in en es; do
  mkdir -p ~/Pictures/sukrara-appstore/$l
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --hide-scrollbars \
    --force-device-scale-factor=2 --allow-file-access-from-files --virtual-time-budget=3000 --window-size=1440,900 \
    --screenshot="$HOME/Pictures/sukrara-appstore/$l/0$n-$s.png" \
    "file://$PWD/assets/brand/sukrara/appstore/screenshots.html?shot=$s&lang=$l&raw=file://$HOME/Pictures/sukrara-appstore/raw"
done; n=$((n+1)); done
sips -g pixelWidth -g pixelHeight -g hasAlpha ~/Pictures/sukrara-appstore/en/01-hero.png   # 2880, 1800, no
```

The PNGs stay outside the repo, like the Play media. They are uploaded in App Store Connect › 0.x › Mac, in this order,
for each language. A shot never shows the GitHub version's update row or an *Eat carbs* / *Take insulin* pill
(docs/20-publishing.md › *Mac App Store: review risk*). Render them again when the menu bar panel, Settings › Alerts,
the follow step, the widgets or the report change visibly.
