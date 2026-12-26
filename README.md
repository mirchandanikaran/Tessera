# Tessera

A home screen for Android phones that looks and moves like Windows Phone on a Lumia: live tiles, big light type, and nothing you don't need. It has its own name, icons and colours.

| Start | Notifications and controls | Taskbar in every app | Calls | Weather |
|---|---|---|---|---|
| ![Start screen with live tiles](docs/images/start.png) | ![Notification shade with the control panel open](docs/images/shade.png) | ![Tessera's taskbar under Android's settings](docs/images/taskbar.png) | ![Incoming call screen](docs/images/call.png) | ![Weather forecast page](docs/images/weather.png) |

*Pictures are from an emulator. The people and messages in them are made up.*

**Current version:** 1.6 · **Needs:** Android 12 or newer · **Written in:** Kotlin, with plain Android views

## What it does

- **Start:** live tiles in four or six columns, four sizes, folders, pinned contacts, Android widgets, 20 accent colours, and your own photo behind it all.
- **Live tiles:** clock, weather, calendar, people, and photos from your camera folder. The full version adds message counts and music.
- **App list:** A to Z with a jump grid, search, hidden apps and cloned apps.
- **Pages of its own:** weather, people, photos, settings.
- **Lock screen:** a Lumia-style cover. Android's own fingerprint or PIN check still follows.
- **Keyboard with Word Flow:** slide from letter to letter to write a word, in English and Hinglish. Square keys, suggestions, symbols and emoji.
- **Backup:** the whole layout and its settings in one JSON file.

Only in the full version:

- **Taskbar in every app:** back, Start and search in place of Android's buttons. Choose the buttons, their order, size and colour.
- **Notification shade and control panel:** pull down from the top for notifications, replies, music, torch, brightness, volume and more.
- **Phone and Messages:** call history, keypad, call screen, and SMS conversations.

Times are always shown in 24-hour form.

## Which version to install

The builds are in [`apk/`](apk). Both use the same app id and signing key, so either one installs over the other and keeps your layout.

| | Standard (`Tessera-1.6.apk`) | Full (`Tessera-1.6-full.apk`) |
|---|---|---|
| Start, app list, lock screen, keyboard, weather | Yes | Yes |
| Taskbar in every app, notification shade | No | Yes |
| Message counts and music on tiles | No | Yes |
| Phone and Messages | No | Yes |
| Special access it can ask for | None | Notifications, accessibility, calls, SMS, system settings |

Some phones block downloaded apps that ask for notification, accessibility or SMS access. The standard version leaves all of that out.

## Setting up the full version

Each of these is optional, and Tessera's settings link to every one.

1. **Taskbar and notification shade:** in Tessera settings, open **taskbar**, tap **in every app**, then turn on **Tessera buttons** in the list Android shows.
2. **If Android says "restricted setting":** open App info for Tessera, tap the three dots, then **Allow restricted settings**. Android asks this of apps that didn't come from a store.
3. **Three-button navigation** suits the taskbar best: apps then leave a strip free, and Tessera's bar covers it exactly. With gestures the bar still works, but it covers the bottom edge of other apps.
4. **Notifications:** allow notification access to see them in the shade and on tiles.
5. **Brightness and rotation:** allow "modify system settings".
6. **Phone and Messages:** choose Tessera as the phone or SMS app from inside those pages.

## Back up and restore

In Tessera settings, scroll to **backup**. **Save a backup** writes a JSON file, and **restore a backup** loads one. Restoring replaces the current tiles, folders and settings. Widgets and your own pictures aren't in the file and need adding again.

## Privacy

- Tessera goes online only for weather. It sends the city you search for, or the coordinates of the one you pick, to [Open-Meteo](https://open-meteo.com).
- Contacts, photos, calendar, calls, texts and notifications are read on the phone and never sent anywhere.
- The accessibility service can't read the screen. It asks for no window content and listens to no events; it only shows the bar and the shade and presses Back, Home and similar.

## Limits

- **OnePlus phones can block the notification shade.** On a OnePlus 13R with Android 17, the phone's fraud protection turned "Tessera buttons" off seconds after the shade opened over another app, which stops the taskbar in other apps too. So on OnePlus, OPPO and realme phones Tessera's shade starts switched off. If you turn it on there, it opens as an ordinary page with nothing floating over the app: Android's own shade shows for a moment first, and the app underneath pauses. On the same OnePlus 13R that has worked so far, with the taskbar left alone.
- Android always takes a swipe from the very top of the screen for itself. Tessera opens its own shade and closes Android's behind it. On the lock screen and in full-screen apps you get Android's.
- Android doesn't let apps switch Wi-Fi, Bluetooth, mobile data, flight mode, location, hotspot, NFC or battery saver. Those squares show whether each is on and open Android's own switch.
- Some banking apps refuse to open while any accessibility service is on.
- Word Flow knows about 60,000 English words and 1,700 Hinglish ones. It doesn't learn new words or predict the next one, and it is off in password, email and web address boxes.
- Messages handles plain SMS. Picture messages show a notice instead, and RCS chats stay in Google Messages.
- Emergency calls use the phone's built-in call screen.

## Build it

You need JDK 17, Gradle 8.13 and the Android SDK, platform 35.

```bash
gradle assembleStandardRelease assembleFullRelease
```

```bash
gradle testStandardReleaseUnitTest testFullReleaseUnitTest
```

The APKs land in `app/build/outputs/apk/`. Release builds are signed if a `keystore.properties` file sits in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. That file and the key are ignored by git and must never be committed. Without them the release build is unsigned; use `assembleFullDebug` to try things out.

## Find your way around

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): how the code is organised, what each file does, and why the harder parts work the way they do.
- [`CHANGELOG.md`](CHANGELOG.md): what changed in each version, and which commits hold it.
- [`progress.md`](progress.md): the dated working log, with requests, tests and what hasn't been checked.

## Names and licence

Tessera isn't connected to Microsoft or Nokia. Windows, Windows Phone and Lumia are their owners' trademarks, and no logo or code of theirs is in this project.

No licence has been chosen yet, so all rights stay with the author.
