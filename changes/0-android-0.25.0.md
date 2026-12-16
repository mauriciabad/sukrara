---
apps: [android]
kind: feature
---
- **Update now if you have 0.24.0, above all with an insulin pump.** 0.24.0 could crash at every start, and while it
  does no alert rings. One saved pump entry with a wrong date (a pump or a service whose clock was off) was enough, and
  restarting didn't help. Sukrara now leaves such an entry out.
- **Your alerts ring with the phone's storage full or damaged**: Sukrara crashed at every start then too. Now it goes on
  with your live glucose, says *Your phone's storage is full* on home with a way to free space, and saves what waited
  once there's room. After damage, what can still be read comes back by itself.
- **Alerts on time while the phone sleeps**: with LibreLinkUp or Nightscout as the source, a sleeping phone could get
  new glucose 10 minutes to hours late, and a low rang that late. Sukrara now asks every 5 minutes, and every 2 near a
  low. A sensor's dropped Bluetooth connection comes back within seconds, and a follower's lost connection within
  minutes instead of hours.
- **MiniMed through CareLink: below 40 and above 400 mg/dL are read.** Sukrara took them for no reading, so with CareLink
  alone a very low alert stopped after 15 minutes. The card now shows *LO* or *HI*, and the alerts ring and repeat as
  with any sensor.
- **MiniMed: readings and boluses at their right time, each one once.** With the pump's clock a few minutes ahead of the
  phone's, nothing came from CareLink; with it behind, everything came late, and a reading could show twice. And when the
  pump reconnects and a low follows an old value, the alert rings at once.
- **MiniMed: active insulin and the pump's state on time.** They could be 20 minutes old while the glucose was 2 minutes
  old. Sukrara now asks CareLink every 5 minutes with the phone asleep too, and active insulin comes from MiniMed Mobile
  without internet.
- **One person's data no longer shows as another's.** A Medtrum pump could show its active insulin beside someone else's
  glucose: a pump now shows only beside its own person's, and Medtrum's isn't shown for now, because an EasyView account
  can't say whose it is. After you change whose glucose you see, or the Nightscout site, Sukrara asks whose the account or
  site is before it reads it, and the earlier person's data is deleted.
- **Import history no longer doubles a bolus or a meal, or drops one.** Importing from CareLink, LibreView or
  Nightscout could store them twice, minutes or hours apart. **If your history has doubles, open Import history and
  download from CareLink once more**: it corrects them and says how many.
- **An old treatment keeps its day when you change its time.** It moved to today or yesterday before: check the day of
  older treatments whose time you changed. A treatment the phone couldn't save is offered again instead of disappearing.
- **A Nightscout site's sensor error no longer rings as a very low**, and LibreLinkUp's low and high marks are read as *LO*
  and *HI*.
- **Sukrara says when it isn't monitoring**: what your readings, alerts and followers need starts again by itself after a
  failure, and *Alerts may not ring* says so if it keeps failing. Opening Sukrara starts a stopped monitoring at once.
- **New: Omnipod 5 on the same phone.** Turn it on in Settings › Insulin pump › *Omnipod 5*: its mode, active insulin and
  alarms come from the Omnipod 5 app's notifications, without internet. Nobody has tried it with a real Omnipod 5 yet:
  the Omnipod 5 app is the one to trust.
- **New: Import history brings your MiniMed's own history from CareLink**: set and reservoir changes, suspensions, alarms
  and automatic doses. CareLink keeps no past active insulin, so that only comes live.
- **New: when the sensor ends, a button opens the app that starts the next one**: MiniMed Mobile, the Libre app or Juggluco.
- **Easier to read**: active insulin and its rate ("0.57/h") fill their shape, the *Number of arrows* style has bigger
  arrows, and the active-insulin graph shows its first number after a gap.
- **Widgets**: they have names that say what they show (*Glucose and graph*, *Glucose only*, *Graph only*), and the widget list
  shows how each one looks. No more white circle over one after an update, and a tap on a blank one opens Sukrara.
- **The Live Update keeps its look**: it could turn into a plain notification until the next reading.
- **Your history is there right after a restart**: home could show only the last hours for up to an hour.
- **Buttons and boxes do what they say**: *Open Health Connect* no longer crashes Sukrara on Android 17, and a tap in *Sets I
  use* changes the set you touch.
- **Garmin**: your watch no longer shows as *No watch* while Garmin Connect is slow, and the page says when Garmin Connect
  can't use Bluetooth.
- **Password managers** fill in more sign-ins: your followers' recovery code, LibreView, LibreLinkUp, and CareLink once
  Chrome allows it (Sukrara shows you where).
