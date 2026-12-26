# Pebble watch faces that show glucose

Any Pebble watch face or app can show the glucose Sukrara for Android has, through Sukrara's plugin in the Pebble app. This page is for the
developer of such a face: what each reading is for, colours by range, what to do with an old value, and an example.

You need nothing of ours: `Pebble.subscribeToSource` is Pebble's own
([Using and Writing Plugins](https://developer.repebble.com/guides/plugins/preview/), Pebble app 2.0). The names below are the ones that
[CGM](https://apps.repebble.com/cgm_e73dea3f32ef40f8b7943c20), the glucose plugin that most faces read, has: **a face written for one shows the
other**. Its code is [`apps/pebble/plugin`](../apps/pebble/plugin).

## Nothing to do, if your face shows what the person prefers

A face that reads `preferences/complications` shows it already: the person picks *Health: glucose* in the Pebble app (Settings › Plugins ›
Complications). *Glucose with time* is the first in that list, as many faces keep the last value they got.

## The readings

Category `health`, item `glucose`, one instance (`me`). A text is short, plain ASCII, and never a dosing hint.

| Reading | Shapes | What | For |
|---|---|---|---|
| `glucose_with_time` | text | `112 14:35` | a face that can't tell how old a value is |
| `glucose` | text, number | `112`, `6.2`, `LO`, `HI`; long: `112 mg/dL`. The number is **always mg/dL**, 40 to 400, and says so in `unit`; `LO` and `HI` have none | the value; the number for a gauge |
| `summary` | text | `112 /`; long: `112 / +6 mg/dL` | the value and its trend in one place |
| `trend` | text, number, `icon`, `image` | `^^` `^` `/` `->` `\` `v` `vv`; long: *Rising slowly*; mg/dL per minute; the arrow as a picture | [below](#the-arrow) |
| `delta` | text, number | `+6`, `-0.3`: the change that the trend makes in 5 minutes; the number in mg/dL | |
| `level` | text, number | `very_low` −2, `low` −1, `in_range` 0, `high` 1, `very_high` 2, `extremely_high` 3 | colours |
| `time` | timestamp, text | when the sensor measured it | always beside the value |
| `status` | text | `OK`; `OLD`; `NO_DATA`; `NO_CONN` (Sukrara doesn't answer); `NO_APP` (not connected to it); `UPDATE` (Sukrara or the plugin needs its update) | what to say when there is no value |
| `history` | series, number | the last 3 h in mg/dL, a point every 5 minutes from `start` on, the last one now; 40 and 400 are the ends of the scale, `null` is a gap | a graph |
| `limits` | series, number and text | the person's own five limits in mg/dL, each with its name (`very_low` … `extremely_high`) | lines on that graph |
| `reading_time` | timestamp, text | the same as `time`, by its other name | faces written for another plugin |
| `name` | text | *Glucose* or *Glucosa* | a label |

Texts are in the person's unit and clock. `level` follows the limits they set in Sukrara: use it rather than numbers of your own.

## The arrow

**None of Pebble's own fonts has ↗.** They have → ⬆ ⬇ among the emoji and draw an empty box for the rest; the number fonts have not even
`\` or `^`. So `summary` and `trend` use signs that every text font has, the ones other glucose plugins use. Three ways to a real arrow:

- **Ask for a picture**: `iconPixelSize: { w: 28, h: 28 }` brings `trend.icon` (black on nothing, turn its two colours over on a dark face) and
  `trend.image` (in the colour of the level). They turn with the trend, by degrees; doubled when it is fast.
- **Your own font** with arrows in it: translate the seven signs.
- **Draw it**, from the seven signs or from `trend.numericValue`.

## Colours by level

What Sukrara's faces use behind the value:

| Level | Behind the value | The value |
|---|---|---|
| `very_low` | `GColorDarkCandyAppleRed` | white |
| `low` | `GColorSunsetOrange` | black |
| `in_range` | your face's own; ours is `GColorMintGreen` by day | black |
| `high` | `GColorYellow` | black |
| `very_high` | `GColorChromeYellow` | black |
| `extremely_high` | `GColorShockingPink` | black |

Never by colour alone: three of the seven watches have none, and one man in twelve can't tell some of these apart. Add a word, a shape or an
inverted band. Low and high are never the same but for their colour.

## An old value

A glucose from an hour ago that looks like now is worse than none. The person treats by it.

1. **Show `time` beside the value**, or use `glucose_with_time`.
2. **Send `validUntilMs` to the watch with the value, and check it there every minute.** It is the moment Sukrara would strike it through (5
   to 8 minutes after the measurement, by how often the sensor sends). When the phone is out of reach, nothing else tells you: the Pebble
   app keeps quiet about it.
3. **From then on** strike it through or take it away. After 20 minutes take it away.
4. **Don't show it after a restart** without that check.
5. **A reading that is missing has no value now**: take yours away, also when the update brings fewer readings than before.

The plugin never gives an old value: from that moment `glucose` says `---`, the arrow is an empty picture, `status` is `OLD`, and only `time`
and `limits` stay. It says `---` too when Sukrara is closed, rather than an error, so that a face without an `onError` doesn't keep its last number.

## Example

`package.json`, in `pebble`:

```json
"usesPermissions": [
  { "name": "ReadGlucose", "plugin": "44993526-5aa9-43bd-a0a3-060cafb80a91", "reason": "To show your glucose", "required": true }
],
"messageKeys": ["VALUE", "TREND", "TIME", "LEVEL", "VALID_UNTIL"]
```

The phone's side:

```js
// src/pkjs/index.js
Pebble.addEventListener('ready', function () {
  Pebble.subscribeToSource({
    category: 'health',
    item: 'glucose',
    properties: ['glucose', 'trend', 'time', 'level'],
    onData: function (update) {
      var p = update.instances[0] ? update.instances[0].properties : {};
      var current = !!p.level; // no level: there is no value now
      Pebble.sendAppMessage({
        VALUE: current ? p.glucose.shortText.text : '---',
        TREND: current && p.trend ? p.trend.shortText.text : '',
        TIME: p.time ? p.time.timestamp.value : 0,
        LEVEL: current ? p.level.numericValue.value : 0,
        VALID_UNTIL: current ? Math.floor(update.validUntilMs / 1000) : 0,
      });
    },
    onError: function (e) { console.log(e.code); }, // PERMISSION_DENIED until the person has allowed it
  });
});
```

The watch's side, at every minute and at every message, with what came kept in `s_value`, `s_time` and `s_valid_until`:

```c
static void show(void) {
  static char age[8];
  bool old = time(NULL) >= s_valid_until;
  text_layer_set_text(s_value_layer, old ? "---" : s_value);
  strftime(age, sizeof(age), clock_is_24h_style() ? "%H:%M" : "%I:%M", localtime(&s_time));
  text_layer_set_text(s_time_layer, s_time ? age : "");
}
```

## Limits

- **Pebble's own app only.** Gravel, its version without Google services, has no plugins.
- **It asks first**: a face that can send data off the phone has to be allowed by the person. One that can't gets the glucose unasked.
- **Not an alarm.** The Pebble app asks the plugin about once a minute, and only while something reads it. Leave the alarms to the phone.
- **No insulin, carbs or pump**: Sukrara's own watch faces and app show those.
- Not a medical device. Say so in your listing, and don't suggest a dose.

Something missing, or a name you'd like another way? [Open an issue](https://github.com/mauriciabad/sukrara/issues).
