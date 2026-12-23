---
apps: [android]
kind: fix
---
- **One notification while a new sensor warms up**: the countdown is now the glucose notification itself, with its bar and
  timer, instead of a second one that said the same. The LibreView maintenance notice also leaves once the glucose
  notification says it.
- A sensor countdown goes away when you forget the sensor or choose another glucose source.
- **MiniMed**: a sensor warming up shows *Warming up* until its first reading. Some places gave a wrong time, and a sensor's
  end that nobody had said followed from it.
