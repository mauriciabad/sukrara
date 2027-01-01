# Android Auto production review

## What the reviewer should see

The Android Auto app has one IoT service for a connected glucose sensor. With monitoring active, open Sukrara from the launcher's app list. No music, notification access or root is needed for this view. The optional music cover is separate.

- In **Settings → Android Auto**, check **Compact** on Play. The GitHub build also offers **Full area**. Full area is the default in builds that include it, unless a choice was already saved. In Full area, tap the card if the drop is hidden. The drop switches the graph and large number layouts. This changes presentation only.
- The display is read-only. Check the unit, trend and reading time against the phone, then check a new reading. Disable the display and check that the reading clears. With no current data, a message replaces the number. Phone alerts are independent.
- In the emulator, freeze a synthetic source and check expiry. Never put demo readings in the release app or provide a review account linked to a real person. For a reviewer without a sensor, explain the empty state and supply labelled synthetic demonstration footage separately.
- A disconnected or frozen host can retain its last picture. The phone cannot erase that picture until communication resumes. A visible icon does not establish that the host will accept the layout.

## Testing without a physical sensor

Use an isolated test device with Android Auto installed. Never use a personal monitoring profile. The phone’s settings previews work without pairing. The car shows its missing-reading message until a source sends readings.

For an end-to-end simulation, follow the [local Nightscout simulator](../tools/nightscout-fake/fake.py) instructions. Keep the server on the computer’s loopback interface and forward its port with `adb -s <test-serial> reverse tcp:8773 tcp:8773`. On a fresh install choose **Start → Yours → No** for the pump, then **Nightscout** and **Later** for alert setup. Enter `http://127.0.0.1:8773` and the simulator’s public read-only test token. Leaving the token blank fails. Choose **Connect → Continue**, scroll and use **Later** for the remaining steps. Launch Sukrara from Android Auto. Verify that a new simulated reading arrives after about five minutes. Remove the reverse mapping, stop the simulator and discard the test profile afterward.

## Policy and evidence

[IT-1](https://developer.android.com/develop/adaptive-apps/quality-guidelines/car-app-quality) permits viewing the current state of a connected device. Google does not explicitly classify glucose monitoring or historical graphs under that rule. The current [template table](https://developer.android.com/training/cars/apps/library/draw-maps) restricts `NavigationTemplate` to navigation. The GitHub build uses its surface to display the sensor card, declares IoT only and provides no directions. Request a supported surface for connected-device status or an explicit exception. Never claim a different category.

The alternative [standard pane](https://developers.google.com/cars/design/create-apps/apps-for-drivers/templates/pane-template) lets the host choose whether and how to display a picture. Preserve the native text, reading time and fallback in either case. An image slot alone does not establish that a specific image meets IU-1. Assess the optional music cover separately.

For a reproducible comparison, follow [Q40](QA.md#q40-android-auto-in-a-real-car) with the same frozen, current synthetic reading and the same host pane. On the 1920 × 1080 Desktop Head Unit with Android Auto 18.2, the Play development build drew the digits of the same reading at **112 px** in Compact’s picture, **193 px** in Full area and **301 px** in Large number in the daytime captures. The pane was 1155 × 954 px. Use the digit-height measurement in `tools/check/car_display.py`. The graph coverage thresholds only apply to Full area. Keep full, uncropped comparison images private until reviewed for sharing.

These are pixel measurements. They do not measure gaze time, accuracy, distraction or safety. A stronger case would compare time to read, mistakes and missed stale states in counterbalanced simulator tasks with different screen sizes and lighting. Include tests with other navigation and call UI present. Do not ask drivers to run experiments on the road.

## Submission and recovery

1. Check Play Console and the upload result separately. Play review requires access to a working source. The 0.33.0 upload was blocked before review because the service does not provide navigation. Keep the IoT declaration and exclude both surface permissions from Play unless Google explicitly supports this use.
2. Keep the candidate separate from time-sensitive phone fixes. Follow [the release checks](DEVELOPMENT.md) with a fresh version code, the normal signed AAB and owner-reviewed Q40 captures. Verify no GitHub updater or external module ships in the Play build. Read the actual app bundle and the production-only track plan before submission. The [car review can block the whole production update](https://developer.android.com/training/cars/distribute#app-review).
3. Use [Play Console Help](https://support.google.com/googleplay/android-developer/gethelp) for eligibility guidance. Request a supported API through [Car App Library feedback](https://developer.android.com/jetpack/androidx/releases/car-app#feedback). A feature request does not replace an appeal.
4. If Google rejects a release, save the notice privately and address its specific rule and version in Policy status. Appeal a factual misunderstanding with evidence. For an explicit category restriction, ask for a policy change or exception separately. Avoid repeatedly submitting an unchanged rejected build. See [Google Play enforcement](https://support.google.com/googleplay/android-developer/answer/9899234).
5. To return to Compact-only distribution, switch the Play `fullArea` entry in [editions.json](../contracts/apps/android/editions.json) off and restore the two surface permission exclusions under `play_permissions.remove` in [allow.json](../tools/check/allow.json). Retain the launcher and keep the GitHub renderer. Adjust the edition and About expectations, release notes and availability copy. Verify the Play dependency selects `compact`, the APK lacks both permissions and the saved preference survives. Use a new version code. Never instruct someone to uninstall their monitoring app to downgrade.
