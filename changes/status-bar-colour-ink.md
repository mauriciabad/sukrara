---
apps: [android]
kind: fix
---
- **Status bar value readable on every wallpaper**: with root, the value's range colour now follows whether the status
  bar's icons are white or black (not the light or dark theme), as light tints beside white icons and deep shades beside
  black ones, so a low stays readable on a coloured wallpaper or app bar
  ([#284](https://github.com/mauriciabad/sukrara/issues/284)).
