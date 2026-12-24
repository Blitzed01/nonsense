# Cyber Dropdown

An Android app that puts a dropdown in the style of the OnePlus 8T Cyberpunk 2077 Edition in place of the phone's own: quick settings, brightness and notifications. Made for a Galaxy S24 Ultra on One UI 9 (Android 17); needs Android 14 or newer, no root.

A private fan project, not connected with OnePlus, CD PROJEKT RED or Samsung. **The icons and fonts are OnePlus's and are not in this repository.** The build takes them from two "design kit" ZIPs that you make from your own firmware file with the [OPS extractor](../ops-extractor/index.html).

## Build

Needs Python 3.11, Java 17, `aapt2`, `zipalign` and `apksigner` (Ubuntu: `apt install aapt zipalign apksigner`). Everything else is downloaded once and checked.

```
python3 build.py dropdown-design-1-of-2.zip dropdown-design-2-of-2.zip -o cyberdrop.apk --key key.p12
```

The key is made on first use. Keep it: Android accepts an update only if it is signed with the same key. Do not publish the APK or the key.

## Set up

1. Install the APK and open the app. If the phone refuses it:
   - Samsung's **Auto Blocker** (Settings > Security and privacy) stops every APK, later updates and `adb` over the cable. Switch it off first.
   - **Play Protect** may block an APK that came through a browser, messenger or file manager, because the app asks for accessibility and notification access. Play Store > your picture > Play Protect > gear: switch "Scan apps with Play Protect" off, install, switch it on again. Or install from a computer: `adb install -r cyberdrop.apk`.
   - "Built for an older version of Android": tap **More details**, then **Install anyway**. The old target is on purpose, see [Limits](#limits).
2. With [Shizuku](https://shizuku.rikka.app) running: **Allow Shizuku**, then **Set everything up**. Without it, tap the first four lines one by one; some switches then open their settings page instead of switching.
3. Swipe down from the top. The second swipe, or two fingers, shows all switches.

If Android says "Restricted setting", open the app's info page, tap ⋮ and choose **Allow restricted settings**.

## Glass

With the switch **Glass** on the first page the cards are see-through: the screen behind them is blurred, their edges bend it and catch the light. Off, the panel is exactly that of version 1.0. The app takes the best way the phone allows:

| Way | When |
| --- | --- |
| The phone's live blur | One UI lets an app use it. The phone blurs the screen itself, so what moves behind the glass should go on moving; whether it does over a live wallpaper is one of the questions of the check. |
| A still picture | There is no live blur, battery saver or a Galaxy theme switches it off, or everything behind it stands still in it. The app takes a picture of the screen when the finger comes down and softens it itself; while something moves behind the panel, a newer one takes its place once a second, as soon as the check below has seen that the phone leaves the panel itself out of such a picture. |
| Solid cards | The phone's setting "Reduce transparency and blur" is on, or there is no live blur and the app may not look at the screen either. |

The pictures exist only in memory and are gone when the panel closes.

The button **Glass check** below the switch finds out which ways your phone really allows, for the dropdown and for a glass strip over the status bar that is still to come. It takes about two minutes: the app measures by itself, asks what you see, and ends with a report to copy. The report holds numbers, your answers and the app's own log, no notification texts. What the check finds is used at once. Where the measurement and your eyes do not agree, it asks about that one box again, and your answer counts.

## How it works

| Part | Does |
| --- | --- |
| `DropService` | Accessibility service. Lays a thin invisible strip over the status bar that catches the finger, and draws the panel above everything else. |
| `Watcher` | Notices when the phone's own dropdown opens anyway, for example from the home screen, and puts ours in its place. Knows when the phone is locked. |
| `NoteService`, `NoteList`, `NoteCard`, `MediaCard` | Notifications and media controls. |
| `Tiles`, `Signals` | The switches and the state they show. |
| `Glass`, `SemBlur`, `Shot`, `Proof` | The glass: its edges, One UI's live blur, the pictures of the screen, and whether the blur is really there. |
| `GlassCheck`, `Trial`, `Findings` | The glass check: its page, its test windows, what it found out. |
| `Shell`, `ShellService` | What only the shell user may do, through Shizuku. |
| `Setup`, `MainActivity`, `EditActivity` | Setup, options and the tile editor. |
| `import_kit.py` | Turns the kit's icons and fonts into resources. |

All sizes are those of the OnePlus 8T (1080 × 2400), scaled to the width of the screen.

The app has no internet permission. Notification texts are only shown, never stored or logged.

## Code of others

`Glass.java`, shader `LENS`: the distance to a rounded box, the direction of its edge, the curve of the lens and the light along the edge come from [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant, Apache License 2.0 ([text](licences/AndroidLiquidGlass.txt), also inside the APK). Changed: one radius for all corners, light with a bright and a weaker side, an outline and a line inside it, gloss, neon light and a shadow around the pane, panes that flow into one another, a light that runs over them, and a film for the phone's live blur.

## Limits

- On the lock screen the phone's own panel stays.
- While the screen is shared or recorded, viewers see the whole panel in black, because it can show messages and one-time codes.
- If the dropdown is missing in a screenshot, take it once more: while the app takes its own picture of what lies behind the glass, the phone leaves the panel out of every other picture too, for a moment.
- Shizuku stops when the phone restarts. The panel goes on working; airplane mode, mobile data, hotspot and a few more need it running again.
- `targetSdkVersion` is 28 on purpose: newer targets may no longer switch Wi-Fi and Bluetooth directly or close the phone's own dropdown.
- After two errors within two minutes, or one crash inside the phone's graphics code, the app switches the glass off and the dropdown goes on with solid cards. The first page says so; the switch **Glass** tries it again. If the app fails three times within two minutes without glass, it switches itself off, and the phone's own dropdown is back.
