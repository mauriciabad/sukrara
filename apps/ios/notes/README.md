# Notes for whoever goes on with the iPhone and the watch

What is left, and in which order: [`../NEXT.md`](../NEXT.md). These are the working notes behind it, as they were written on 25 to 27 December 2026: what was
tried, what was seen red and green on which commit, what is suspected, and what a second reader must look at. They aren't kept up to date.
**Delete a note as soon as its branch is on `next` and nothing in it is open.**

| Note | For |
|---|---|
| [`watch.md`](watch.md) | The Apple Watch app: state, what is left before a wrist, *First evening with the watch*, the graph page that never comes to rest |
| [`watch-plan.md`](watch-plan.md) and [its drawings](../../../docs/img/ios-watch) | How the watch app was designed: every page and state, where alarms ring |
| [`watch-logging.md`](watch-logging.md) · [`watch-alerts.md`](watch-alerts.md) · [`watch-first-page.md`](watch-first-page.md) | Its three parts: the messages, the traps |
| [`review-watch-doses.md`](review-watch-doses.md) · [`review-watch-alerts.md`](review-watch-alerts.md) · [`review-watch-cures.md`](review-watch-cures.md) | Independent reviews: what was cured, what may follow |
| [`review-seats.md`](review-seats.md) · [`review-version.md`](review-version.md) · [`version-712c9cec9.md`](version-712c9cec9.md) | The version on `ios-next`: clearing alerts, what is still open, what to watch on a real iPhone |
| [`widget-ground.md`](widget-ground.md) | The Home Screen widget's box |
| [`clock.md`](clock.md) · [`review-clock.md`](review-clock.md) | The device's clock is wrong (#396) |
| [`siri.md`](siri.md) · [`review-siri.md`](review-siri.md) | Asking Siri, before it is switched on |
| [`sensors.md`](sensors.md) | Dexcom G7; what SmartGuide, the G6 and AiDEX X need |
| [`carelink-90-days.md`](carelink-90-days.md) | CareLink's reports by themselves |
| [`decisions.md`](decisions.md) | What the owner decided, and what was decided for them |
| [`pictures.md`](pictures.md) | How every page is pictured without a sound |

**[`tools/`](tools)** holds the scripts the notes name, as they ran on one Mac: the signed builds, the installer for a test iPhone, the silent run of a release build,
the test runs, the pictures. In the notes `ios-app/x` is `tools/x`, `land/x` is `tools/land-x`, `packages/SENSORS-tools/x` is `tools/SENSORS-tools-x`. They still expect their old
folder (`~/sukrara-backups/ios-foundation`) for builds and results, and a device's id where it says so in capitals: make them run from here when you need them.
