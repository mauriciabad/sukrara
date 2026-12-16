---
apps: [android]
kind: fix
---
- **A blank widget opens Sukrara**: a widget left empty (Sukrara had stopped while it was measuring the widget's size) ignored taps. A tap opens the app now, and widgets are drawn also while the phone's storage is full.
