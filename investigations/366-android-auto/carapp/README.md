# Sukrara Car

Private Android Auto investigation for #420 and #419. **At home and parked only.** This project updates the Android Auto lab package. It does not update Sukrara, change its alerts, or ship in its releases. The published music-cover feature is documented in [Android Auto](../../../docs/58-android-auto.md).

## Check at home first

1. In Sukrara, open **Settings › Share with apps › xDrip+ server**. If you choose to enable it, check that it says *Listening*. While it runs, every app on the phone can read the last 24 hours of glucose. The local protocol has no authentication. The companion checks for Sukrara and its response format, but another app can claim the same name.
2. In **Sukrara Car**, tap **Preview on this phone**. Check the value, unit, reading time, trend and a new reading against Sukrara. Try both layouts. The preview stays on the phone until you explicitly enable sharing.
3. **Disconnect from Sukrara** clears the preview and ends sharing. To stop the server, use its own switch in Sukrara. Other clients may depend on it.

The companion uses mg/dL, the default ranges and the shared Android graph renderer. The feed carries neither the phone’s customised settings nor its sensor state. Its history is sampled about every five minutes and covers at most a day, so the whole card uses a one-day ring. The trend uses the server’s rate and direction. The reading time stays visible. As a reading ages, the shared renderer strikes the number after five minutes, drops its arrow and removes the number after twenty minutes.

## Parked trial

Keep the car parked. Check Sukrara’s test alerts with Android Auto connected before testing the display. Stop if either is inaudible, a real alert sounds, or guidance or music is lost.

- **Show in Android Auto** requires a recent phone preview. It allows display for up to 20 minutes in this process, including any car connected during that period. It begins off after a cold start.
- **Sukrara** is the centre-screen entry. The drop button switches between the six-hour card and the large number with a three-hour graph. **Sukrara wheel** uses that same centre display and may replace Maps. Any secondary display gets test letters only. Open Maps to restore it.
- Switch sharing off while connected. Check that the number clears. With test letters on the second display, time how long a letter remains after disconnection. A frozen connection can leave the last frame on the head unit, beyond the phone’s control.

When previewing or sharing with a visible surface, one reader asks the loopback server again 15 seconds after each response, with a five-second call limit. A failed, empty or invalid response clears the card. Closing the last relevant view cancels the request and discards the data. A later view waits for a new answer.

## Build and verification

Run from the repository root with JDK 21 and Android SDK 37. Use the shared build queue on the project Mac.

```sh
apps/android/gradlew -p investigations/366-android-auto/carapp :spotlessCheck :testLiveUnitTest :testDebugUnitTest :lintLive :assembleLive
```

The live APK is locally signed with the lab’s development key and is not debuggable. The debug build contains the demo generator and test commands. Both use the same package, so installing one replaces the other. Keep both out of releases. Tests compile Sukrara’s local server and serializer directly from the Android tree and use synthetic readings on loopback. Add `-Dpictures=/absolute/output/folder` for screenshots. No sensor or connected device is needed.
