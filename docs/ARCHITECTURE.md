# How Tessera is put together

Tessera is one Android app module in Kotlin. It uses plain Android views, with no Compose and no dependency injection; the only libraries are `recyclerview` and `viewpager`. All code is in one package, `app.tessera.launcher`, under [`app/src/main/java`](../app/src/main/java/app/tessera/launcher).

Every class has a short comment saying what it is for. This page covers how they fit together.

## The two builds

One set of code makes two apps, through the `access` flavour in [`app/build.gradle.kts`](../app/build.gradle.kts):

- **standard** declares no notification, accessibility, call or SMS entries, so phones that block such apps still install it.
- **full** adds them in [`app/src/full/AndroidManifest.xml`](../app/src/full/AndroidManifest.xml).

The code for both sits in `src/main` and checks `BuildConfig.FULL`. **Never declare those services, receivers or permissions in the main manifest:** the standard build exists to be free of them. To check a build:

```bash
aapt2 dump permissions app/build/outputs/apk/standard/release/app-standard-release.apk
```

## How data moves

```
Android callbacks ─► AppRepo (apps)   ─┐
                     Live (tile data)  ├─► listeners ─► StartView / TileView / pages
settings pages ────► Prefs (settings) ─┘                KeyService (bar and shade)
```

- `AppRepo`, `Live`, `Prefs` and `Taskbar` are single objects that hold the state. Screens add themselves to a `listeners` set and redraw when told.
- `Prefs` raises `revision` on every visible change. `HomeActivity` compares it with the number it was built for and rebuilds when they differ.
- Slow work (icons, photos, contacts, texts, weather) runs on small thread pools and reports back on the main thread.
- What `Live` holds (notifications, music, events, photos) stays in memory and is never written to disk.

## Files

### Start and the app list

| File | What it holds |
|---|---|
| `HomeActivity.kt` | The home screen: Start and the app list side by side, menus, wallpaper |
| `StartView.kt` | Laying out, dragging, resizing and folding tiles |
| `TileView.kt` | One tile and its faces |
| `Grid.kt` | The layout rules, free of Android so they can be tested |
| `AppListView.kt` | The A to Z list, jump grid and search |
| `AppRepo.kt` | Every installed app, and which role each one plays |
| `IconStore.kt` | App icons turned into tile glyphs |
| `Widgets.kt` | Android widgets as tiles |

### Tile data

| File | What it holds |
|---|---|
| `Live.kt` | Counts, music, next event, photos, and `NotifService`, which reads notifications |
| `Weather.kt`, `WeatherActivity.kt` | Forecasts from Open-Meteo, the only network code |
| `People.kt`, `PeopleActivity.kt` | Contacts, favourites and a person's page |
| `PhotosActivity.kt` | The photos page and `Photos`, which finds pictures |

### Taskbar, shade and lock screen

| File | What it holds |
|---|---|
| `Taskbar.kt` | The buttons, their look and settings, and `KeyService`, which shows the bar over other apps |
| `Buttons.kt` | The same bar inside Tessera's own pages |
| `Shade.kt` | The notification shade and its settings page |
| `Controls.kt` | What each square and slider in the control panel does |
| `LockActivity.kt` | The cover over Android's lock screen |

### Phone and Messages

| File | What it holds |
|---|---|
| `PhoneActivity.kt` | History, speed dial, keypad, caller page |
| `Calls.kt`, `CallActivity.kt` | Calls in progress, the call screen and its notices |
| `History.kt`, `Sims.kt`, `Num.kt` | Call log, SIM cards, rules for phone numbers |
| `MessagesActivity.kt`, `Texts.kt` | Conversations, sending, receiving, notices |
| `Defaults.kt` | Whether Tessera is the phone or SMS app, and asking to be |

### Shared pieces

| File | What it holds |
|---|---|
| `Prefs.kt` | Settings, accent colours, the layout, backup and restore |
| `PageActivity.kt`, `PivotActivity.kt`, `Menus.kt` | The three page shapes, and `Stamp` for times and dates |
| `SettingsActivity.kt`, `SetupActivity.kt` | Settings and the first run |
| `Keyboard.kt`, `Typing.kt` | The keyboard, and its rules without Android |
| `Flow.kt` | `Lexicon`, the word lists, and `Flow`, which turns a swipe into a word |
| `TesseraApp.kt` | Start-up, and the crash notes a user can choose to copy |

## Decisions worth knowing

### The taskbar over other apps

`KeyService` is an accessibility service because that is the only kind of app window Android lets sit above its own navigation bar, and the only way to press Back or Home. Its [`keys.xml`](../app/src/full/res/xml/keys.xml) asks for no window content and no events.

- In three-button mode the bar takes the exact size of Android's bar, so apps already leave room for it. In gesture mode it is 48dp high and covers the bottom of the app.
- It hides on the lock screen, so the emergency button and PIN pad stay reachable.
- The windows are stacked on purpose: bar in front, then the keyboard, then the shade. While the shade is in use its window is added first and kept, empty and hidden, so the keyboard can appear above it when replying.

### The notification shade

A thin unseen strip over the status bar catches the pull. After about 24dp Android's window manager takes the touch away and gives it to its own status bar. No app can prevent that. `Shade.takeOver()` therefore finishes opening by itself when the touch is cancelled, and `KeyService` closes Android's shade behind it.

The strip is removed while an app is full screen, so it never swallows a game's touches. `KeyService.place()` checks for that twice a second, and only while the shade or "make way for full screen" is on.

### Phones that block the shade

OnePlus, OPPO and realme phones watch for accessibility services that draw a large window over another app. The log line is `notifyFraudFloatingWindow`; two seconds later the service is off. The thin bar hasn't set it off. `Taskbar.guarded` names those makers. There the shade is off by default, and when it is turned on `Prefs.shadePage` makes it open in `PullActivity`, an ordinary translucent page. `Shade` draws the same sheet in both places. `KeyService.layer()` keeps the floating window from existing unless it is the one in use.

A page has costs. It comes up behind Android's shade, so `Shade.takeOver()` puts that away every tenth of a second until the page has the focus, and Android's is seen for about 0.3 seconds. It also can't follow the finger, so it opens after 24dp of pull, or sooner if Android takes the swipe away. Over Start on OnePlus, Android never does. And it pauses the app underneath.

### Word Flow

`KeysView` treats a touch that strays more than 0.85 of a key's width from a letter as a swipe. `Flow.read` then compares it with every word that starts and ends near the same keys:

1. Both paths are cut into 40 evenly spaced points, and the mean squared gap between them is taken.
2. The finger's nearest pass to each of the word's keys, in order, is taken as well.
3. Common words get a head start, and a path much longer or shorter than the word's loses a little.

The weights came from thousands of simulated swipes with shaky keys and rounded corners; `FlowTest` repeats them and fails if accuracy drops. Real fingers may do better or worse.

`assets/words.txt` comes from the English list in Android's open-source keyboard, and `assets/hinglish.txt` from [`tools/hinglish.txt`](../tools/hinglish.txt), written for Tessera. To change either, edit and run [`tools/make_words.py`](../tools/make_words.py). See [`NOTICE`](../NOTICE).

### Brightness

`Controls` counts from 4 to 255, as every app does. OnePlus counts to 4095 inside and converts what apps read and write by itself, so don't use the longer scale it states in system properties.

### Do not disturb and sound

Android lets an app end only the do not disturb it began. Setting the ringer to what it already is ends it whoever began it, so `Controls.tap` does that as well. For the same reason, changing the ringer has to switch do not disturb back on afterwards. During do not disturb Android reports the ringer as silent; the real value is in `Settings.Global.MODE_RINGER`.

### The photos tile

`TileView.roll()` moves it: 0.8 seconds for a picture to come in from below, then 6 seconds to scroll from its top to its bottom. It has its own animator, so it doesn't take turns with the other tiles, and it pauses while Start is out of sight. Microsoft never published the original's timing; these were chosen by eye.

It uses only pictures under `DCIM/Camera/`, whichever way the "favourites only" setting is. The photos page still shows every album.

### Backups

A backup is JSON with `"tessera": 1`. `Prefs.restore` reads and checks all of it before changing anything. Settings a file doesn't mention, such as the taskbar in files from before 1.4, stay as they are.

A tile has a key `k`, a position `x` and `y`, and a size `s` (`SMALL`, `MEDIUM`, `WIDE`, `LARGE`). A folder's key starts with `folder:`, and it also has a name `n` and its own tiles `c`. An app's key is `package/activity#profile`.

### Calls

If `CallService` ever fails, Android falls back to the phone's own call screen, and emergency calls always use it. Keep anything risky out of that class.

## Tests

Unit tests in [`app/src/test`](../app/src/test/java/app/tessera/launcher) cover the parts without Android: grid rules, typing, Word Flow, phone numbers, taskbar buttons, control squares, brightness and times. Everything else is tested by hand on an emulator and a phone, and recorded in [`progress.md`](../progress.md).

One trap when testing: `uiautomator dump` switches off other accessibility services while it runs, which makes the bar and shade vanish. Use screenshots for those.
