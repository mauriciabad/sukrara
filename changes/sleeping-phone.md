---
apps: [android]
kind: fix
---
- **Glucose and alarms on time while the phone sleeps**: with LibreLinkUp or Nightscout as the source, a sleeping phone could ask for new glucose 10 minutes to hours late, and a low rang late with it. It now asks every 5 minutes, every 2 near a low, and at once when the screen comes on. Medtrum EasyView's pump data comes every 5 minutes too.
