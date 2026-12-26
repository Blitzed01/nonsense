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
4. **Glass check**, once: about two minutes, then the app knows which glass your phone allows.
5. If you like: **Customization** for the look, **Extras** for the rest of the phone.
6. Before you remove the app: **Extras**, **Undo everything**.

If Android says "Restricted setting", open the app's info page, tap ⋮ and choose **Allow restricted settings**.

## New in 1.2

- **Customization**: colours, glass, movement, shape and size, with a live preview; own looks to keep, share and back up.
- **Extras**: a charging animation, a volume bar, an edge light, pop-up messages and glass behind the status bar, all in the look you use.
- Panel, tiles and cards move more like one piece, at the speed of the look. "Remove animations" in the phone's settings still switches all of it off.
- An update from 1.0 or 1.1 keeps everything you have set. The look "8T original" is the panel of version 1.0, "Glass" that of 1.1.

## Glass

With the switch **Glass** on the first page the cards are see-through: the screen behind them is blurred, their edges bend it and catch the light. Off, the panel is exactly that of version 1.0. The app takes the best way the phone allows:

| Way | When |
| --- | --- |
| The phone's live blur | One UI lets an app use it. The phone blurs the screen itself, so what moves behind the glass should go on moving; whether it does over a live wallpaper is one of the questions of the check. |
| A still picture | There is no live blur, Battery Saver or a Galaxy theme switches it off, or everything behind it stands still in it. The app takes a picture of the screen when the finger comes down and softens it itself; while something moves behind the panel, a newer one takes its place once a second, as soon as the check below has seen that the phone leaves the panel itself out of such a picture. |
| Solid cards | The phone's setting "Reduce transparency and blur" is on, or there is no live blur and the app may not look at the screen either. |

The pictures exist only in memory and are gone when the panel closes.

The button **Glass check** below the switch finds out which ways your phone really allows, for the dropdown and for the glass behind the status bar (see [Extras](#extras)). It takes about two minutes: the app measures by itself, asks what you see, and ends with a report to copy. The report holds numbers, your answers and the app's own log, no notification texts. What the check finds is used at once. Where the measurement and your eyes do not agree, it asks about that one box again, and your answer counts.

## Customization

The button **Customization** on the first page opens a page with a live preview: the panel's own code over a home screen, a dark app, a white app or a picture of yours, with made-up messages. It can be pulled with the finger like the real one. **On the real screen** opens the real panel over the same picture.

- **Looks**: 8T original, Glass, Clear glass, and up to 30 of your own.
- **Colours**: outline, switched on, icons and glass, from five ready sets or a colour field.
- **Glass**, **Movement**, **Shape and size**: a slider for each value, which parts are glass at all, and whether what lies behind it stands still, follows slowly or is live. A mark shows where the look started; a double tap on the name goes back to it.
- **Share and back up**: a look is one line of text to copy and paste; all of them go to a file and back.

Below the preview the page says when something could hardly be read over a white or a black app, and offers the nearest look in which it can. **Undo** goes back 20 steps, **Reset everything** to the look the app starts with. The look of version 1.0 is one tap away: "8T original".

## Extras

The page **Extras** has more of the phone in the same look. Each extra has its own switch, and all of them are off at first; **Switch all on** does it in one tap. They draw with the look in use and follow it at once when you change it: colours, glass, edge, corners and speed. With "8T original" they are solid, in the colours of version 1.0.

All but the pop-ups need a second accessibility service, "Cyber Dropdown extras". Once the setup has been done with Shizuku, the app switches it on by itself, otherwise the page leads you to the setting.

| Extra | What it does | How to set it up | Good to know |
| --- | --- | --- | --- |
| **Charging animation** | A picture in the style of the original when you plug in the phone, also on the lock screen. A tap ends it. | Switch it on. If you own the original firmware, **Choose OPSystemUIOemOverlay.apk** plays the original pictures instead of the drawn one: the file is only read, on your phone. | Also with the screen off, if you want: it switches the screen on for that. |
| **Volume bar** | The volume keys show a bar in this look instead of the phone's own. | Choose the edge of the screen and, if you like, apps that keep the keys for themselves. Cameras are chosen already. | When a headset, a watch or another app changes the volume, the phone's own bar may still appear. While it is on, the phone sends every key press and touch through one more step. |
| **Edge light** | Both long edges of the screen light up when a message arrives. | Choose strength, time and the shortest pause between two. **Show it** tries it. | With the screen off, only if you want that: at most every 30 seconds, not face down or in a pocket, and not under 15 % battery. The phone is locked afterwards. |
| **Pop-up messages** | New messages of the apps you choose come as a card of the dropdown. Pull it down to read all of it, swipe it up to leave it in the list, swipe it to the side to clear it. | Choose the apps. With Shizuku the app switches the phone's own pop-ups off for them. The page names each kind of message whose pop-up you have to switch off yourself: without Shizuku all of them, with it only a few, mostly of the phone's own parts. It also names the apps that keep the phone's own pop-up. | See below. |
| **Glass behind the status bar** | Softens the hard edge some apps draw below the clock. | Do the **Glass check** first: it finds out which way your phone can do it. Then switch this on and choose the apps. Strength and length are on the page **Customization**. | It may borrow the right "Appear on top" through Shizuku and puts it back when you switch it off. Without live blur, for example in battery saving, you may get a soft fade in the app's own colour. Leave out banking apps: some ignore taps while anything lies above them. |

**Pop-up messages** change something on your phone. New messages of the apps you choose come as a card of the dropdown, also during a call. For these apps the phone's own pop-up is switched off meanwhile; the Phone app and alarm clocks keep theirs. If a call comes in a kind of message whose pop-up is switched off, its page opens by itself. Before you remove Cyber Dropdown, tap **Undo everything**, or these pop-ups stay off. They can only be put back while Shizuku runs. If you switch off the whole dropdown without it, the first page says so, and the app stays ready in the background for calls until Shizuku has run once.

**Undo everything**, at the end of the page, switches all extras off and puts back whatever they changed on the phone; if something could not be put back, it says what and how to do it by hand.

Status bar, charging, volume and edge light run in a process of their own, so an error there cannot take the dropdown along. After two errors within two minutes only that one extra is switched off.

## How it works

| Part | Does |
| --- | --- |
| `DropService` | Accessibility service. Lays a thin invisible strip over the status bar that catches the finger, and draws the panel above everything else. |
| `PanelView`, `HeadView`, `QsCard`, `TileView`, `SliderView` | The panel: how far it is open, and its parts above the messages. |
| `Play`, `Glide`, `Spring`, `Feel` | Time for everything that moves, at the speed of the look, and vibration. |
| `Watcher` | Notices when the phone's own dropdown opens anyway, for example from the home screen, and puts ours in its place. Knows when the phone is locked. |
| `NoteService`, `NoteList`, `NoteCard`, `MediaCard` | Notifications and media controls. |
| `Tiles`, `Signals` | The switches and the state they show. |
| `Glass`, `SemBlur`, `Shot`, `Proof` | The glass: its edges, One UI's live blur, the pictures of the screen, and whether the blur is really there. |
| `GlassCheck`, `Trial`, `Findings` | The glass check: its page, its test windows, what it found out. |
| `Skin`, `Looks`, `Guard` | A whole look as one line of text, the one in use, and whether everything in it can be read. The extras draw with it. |
| `LookActivity`, `Colours`, `Shelf`, `Share`, `Sample` | The page "Customization": its cards, the own looks, clipboard and files, the preview. |
| `Extras`, `ExtrasPage`, `Faults`, `Told` | The switches of the extras, their page, their errors, and what the other process is told. |
| `ExtraService`, `Stage`, `Surface`, `Pane` | That other process: which extra may show when, and the floating pane they are made of. |
| `Charge`, `Volume`, `EdgeLight`, `Strip` | The extras in that process, each with its own classes. |
| `Pop`, `PopCard`, `PopRule`, `PopChannels` | The pop-ups, in the dropdown's process: the card of the list on a pane, what pops up, and the phone's own pop-ups that are switched off meanwhile and switched on again. |
| `StripRight` | The borrowed right "Appear on top": what it was before, and putting it back. |
| `Shell`, `ShellService` | What only the shell user may do, through Shizuku. |
| `Setup`, `MainActivity`, `EditActivity` | Setup, options and the tile editor. |
| `import_kit.py` | Turns the kit's icons and fonts into resources. |

`test/run.sh` tests `Skin` and `Guard` with nothing but a JDK.

All sizes are those of the OnePlus 8T (1080 × 2400), scaled to the width of the screen.

The app has no internet permission. Notification texts are only shown, never stored or logged.

## Code of others

`Glass.java`, shader `LENS`: the distance to a rounded box, the direction of its edge, the curve of the lens and the light along the edge come from [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant, Apache License 2.0 ([text](licences/AndroidLiquidGlass.txt), also inside the APK). Changed: one radius for all corners, light with a bright and a weaker side, an outline and a line inside it, gloss, neon light and a shadow around the pane, panes that flow into one another, a light that runs over them, and a film for the phone's live blur.

The classes that talk to Shizuku are the libraries `api`, `aidl`, `provider` and `shared` 13.1.5 of [Shizuku-API](https://github.com/RikkaApps/Shizuku-API), Copyright 2021 RikkaW, MIT License ([text](licences/Shizuku-API.txt), also inside the APK). Unchanged; the build downloads them.

## Limits

- On the lock screen the phone's own panel stays.
- While the screen is shared or recorded, viewers see the whole panel in black, because it can show messages and one-time codes.
- If the dropdown is missing in a screenshot, take it once more: while the app takes its own picture of what lies behind the glass, the phone leaves the panel out of every other picture too, for a moment.
- Shizuku stops when the phone restarts. The panel goes on working; airplane mode, mobile data, hotspot and a few more need it running again.
- `targetSdkVersion` is 28 on purpose: newer targets may no longer switch Wi-Fi and Bluetooth directly or close the phone's own dropdown.
- After two errors within two minutes, or one crash inside the phone's graphics code, the app switches the glass off and the dropdown goes on with solid cards. The first page says so; the switch **Glass** tries it again. If the app fails three times within two minutes without glass, it switches itself off, and the phone's own dropdown is back.
