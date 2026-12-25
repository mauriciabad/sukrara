---
apps: [android]
kind: fix
features: [glance.widgets]
not-mac: the renderer has it too, but the lowest widget macOS has is 138 pt tall, and the rule is for cards under 100
not-windows: the renderer has it too, but the lowest widget of the Widgets board is 184 tall, and the rule is for cards under 100
not-iphone: its Lock Screen widget comes with the iPhone's first version, which says so
---
- **A widget one row tall always has its graph**: at its smallest, or once something was logged, the graph's place stayed empty.
  In a narrow one the glucose is a little larger, and *No reading since…*, *Warming up* and *Sensor ended* have the whole widget:
  they stood small under a ring, or cut by the graph.
