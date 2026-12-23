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

## How it works

| Part | Does |
| --- | --- |
| `DropService` | Accessibility service. Lays a thin invisible strip over the status bar that catches the finger, and draws the panel above everything else. |
| `Watcher` | Notices when the phone's own dropdown opens anyway, for example from the home screen, and puts ours in its place. Knows when the phone is locked. |
| `NoteService`, `NoteList`, `NoteCard`, `MediaCard` | Notifications and media controls. |
| `Tiles`, `Signals` | The switches and the state they show. |
| `Shell`, `ShellService` | What only the shell user may do, through Shizuku. |
| `Setup`, `MainActivity`, `EditActivity` | Setup, options and the tile editor. |
| `import_kit.py` | Turns the kit's icons and fonts into resources. |

All sizes are those of the OnePlus 8T (1080 × 2400), scaled to the width of the screen.

The app has no internet permission. Notification texts are only shown, never stored or logged.

## Limits

- On the lock screen the phone's own panel stays.
- While the screen is shared or recorded, viewers see the whole panel in black, because it can show messages and one-time codes.
- Shizuku stops when the phone restarts. The panel goes on working; airplane mode, mobile data, hotspot and a few more need it running again.
- `targetSdkVersion` is 28 on purpose: newer targets may no longer switch Wi-Fi and Bluetooth directly or close the phone's own dropdown.
- If the app fails three times within two minutes it switches itself off, and the phone's own dropdown is back.
