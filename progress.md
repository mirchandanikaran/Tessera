# Tessera: progress

**Last updated:** 26 December 2026, 17:46 IST. All times below are IST on the same day.

Tessera is a Lumia-style launcher for a OnePlus 13R (Android 17). It copies how Windows Phone looked and behaved, with its own name, icons and colours.

## Where things stand

- **On the phone:** Tessera 1.2 full, installed 17:39:10, set as the home screen. No Tessera crashes in the phone's crash log at 17:46.
- **Hands-on test of 1.1:** 17:24 to 17:34. The bugs it found are listed under "Fixed in 1.2".
- **Retest of 1.2:** 17:36 to 17:41. What it did not cover is under "Not checked yet".
- **Not started:** Lumia-style Phone and Messages.

## Requests

| Time | Request | Status |
|---|---|---|
| 12:07 | Lumia-style launcher for the OnePlus 13R | Done, on the phone |
| 12:50 | Lock screen, tile folders, weather tile | Done. The lock screen hands over to Android's lock on the phone (17:41) |
| 12:53 | Photos tile, favourites, contacts, as detailed as possible | Done |
| 12:54 | Full-scale launcher | Done: setup, widgets, hidden apps, gestures, backup |
| 12:54 | Lumia animations | Done |
| 12:54 | Fix the APK that failed on the phone | 1.1 works on the phone. Why 1.0 failed is not proven |
| 13:11 | Back, Windows logo and search buttons | Done, with Tessera's own four-tile mark in the middle |
| 13:22 | Lumia-style lock screen and keyboard | Done, tested on the phone |
| 13:38 | Install and test directly on the phone | Done over wireless debugging |
| 13:54 | Authentic Windows icon on the Start button | A "choose your own picture" setting works on the phone (tested 17:40). Microsoft's logo is not included, because it is their trademark |
| 13:55 | Phone and SMS should imitate Windows Phone too | **Not started** |
| 13:55 | Summarise progress in this file | Done 13:56 |
| 17:22 | "There are issues in the build": test everything by hand on the phone | Done, bugs found are fixed in 1.2. Gaps are under "Not checked yet" |
| 17:38 | Draw the original Windows icon | Not drawn, because it is Microsoft's trademark. The Start button picture setting works instead, and an original icon can be drawn on request |
| 17:45 | Save all progress here, with times | Done 17:46 |

## Timeline

| Time | What happened |
|---|---|
| 12:07 | First request |
| 12:12 | Android build tools approved and installed |
| 12:42 | Tessera 1.0 built and sent (sent again 12:49) |
| 12:54 | 1.0 reported as failing on the phone |
| 12:57 | Android 16 test image approved |
| 13:03 | 1.0 ran on an Android 16 emulator without crashing |
| 13:06 | First 1.1 build: folders, weather, people, photos |
| 13:14 | Split into standard and full versions; added button bar, widgets, setup, backup |
| 13:25 | Keyboard built |
| 13:28 | Updating 1.0 to both 1.1 versions kept the layout (emulator) |
| 13:35 | 1.1 standard and 1.1 full sent |
| 13:42 | Phone paired; found to be on Android 17 |
| 13:43 | 1.1 standard installed on the phone |
| 13:44 | Setup finished on the phone; Tessera became the home screen |
| 13:45 | 1.1 full installed over it; tiles kept |
| 13:49 | Keyboard test on the phone found two problems |
| 13:52 | Both keyboard problems fixed, reinstalled and retested |
| 13:54 | Lock screen appeared over the phone's real lock |
| 13:55 | "Choose your own Start button picture" built; work stopped |
| 13:56 | This file first written |
| 17:22 | Hands-on phone test requested |
| 17:23 | Phone reconnected over wireless debugging |
| 17:25 | Main bug found: the Settings tile opened People, three times out of three |
| 17:26 | Same bug on the Weather and Photos tiles; Start layout backed up |
| 17:26 to 17:28 | App list, search, pinning, resizing and folders tested |
| 17:29 to 17:31 | Weather, photos, people, widgets and notification shade tested |
| 17:31 to 17:32 | Tessera keyboard tested, then Gboard restored |
| 17:32 to 17:34 | Light theme, four columns, lock screen preview and memory use tested |
| 17:34 | Fixes written |
| 17:35 | First 1.2 build made, unit tests passed |
| 17:36 | First 1.2 build installed; layout restored |
| 17:37 | Page tiles retested: seven out of seven opened the right page |
| 17:38 | Wrong Snapchat and Truecaller icons found and fixed; final 1.2 build made |
| 17:39 | Final 1.2 full installed |
| 17:40 | Start button picture tested and reset; Start layout restored |
| 17:41 | 1.2 files saved and their signing checked; real lock test passed |
| 17:42 | This file updated for 1.2 |
| 17:46 | This file checked against the logs and completed |

## What has been built

- **Start:** resizable live tiles, folders, Android widgets, pinned contacts, four or six columns, 20 accent colours, photo background.
- **Live tiles:** clock, weather, photos, people, calendar. The full version adds message counts and music.
- **Pages:** weather forecast, people with favourites, photos with albums and favourites, app list with A-Z jump and search.
- **Button bar:** back, Start and search on Tessera's own screens.
- **Lock screen:** a cover over Android's own lock, which still asks for the fingerprint or PIN.
- **Keyboard:** flat square keys, pop-up letters, accents, symbols, emoji, spelling suggestions.
- **Extras:** first-run setup, hidden apps, pull down for notifications, layout backup and restore, on-phone crash report.
- **Full version only:** double-tap to turn the screen off, hold Back for recent apps.

## Fixed in 1.2

1. Settings, Weather, People and Photos tiles all opened whichever of those pages was used last. They shared one Android task; each now has its own `taskAffinity`.
2. Text on Tessera's pages scrolled up behind the status bar icons and couldn't be tapped there.
3. Snapchat and Truecaller showed generic camera and phone icons.
4. Cloned apps looked identical to the originals; they now say "(clone)".
5. The A-Z jump grid was squashed when opened with the keyboard showing.
6. A new folder opened partly off the screen, and typing its name added to "folder" instead of replacing it.
7. The People tile's label sat on top of initials, and the weather tile's number touched its icon.
8. Hourly forecast text and icons didn't line up; the keyboard covered city search results; "call custom" is now "call"; text cursors use the accent colour.

**Files changed for 1.2**
- 17:34: `build.gradle.kts` (version 1.2, code 3), `AndroidManifest.xml`, and in `app/src/main/java/app/tessera/launcher/`: `HomeActivity`, `PageActivity`, `AppListView`, `StartView`, `TileView`, `PivotActivity`, `WeatherActivity`, `PeopleActivity`.
- 17:35: `People`.
- 17:38: `AppRepo`.

## Test results

**1.2 on the phone, 17:36 to 17:41**
- Page tiles: seven out of seven opened the right page, in mixed order. This ran on the first 1.2 build; the final one differs only in the app icon rule.
- Fixed and seen working: status bar, clone labels, A-Z grid with the keyboard open, new folders, folder renaming, tile labels, weather page, city search, contact labels.
- Final build: Snapchat and Truecaller icons are right. A test picture showed on the Start button in Settings and on Start, then reset properly.
- Final build: restoring the backup put all 20 tiles back. Opening an app from the list and returning home works.
- Real lock: after 9 seconds dark, the Tessera cover appeared, and swiping up left the phone locked behind Android's own lock. The screenshot showed the fingerprint icon but not the PIN pad.
- The phone waits 5 seconds after the screen turns off before it locks, so a quicker wake opens without a PIN. That is the phone's setting, not Tessera's.
- Unit tests at 17:38: 7 of 7 passed for each version, 14 in total.

**1.1 on the phone, 17:24 to 17:34: what already worked**
- Search, hold menu, pinning, resizing, making and ungrouping folders.
- Adding, resizing and removing a widget; pulling down for notifications.
- Typing and city search with the Tessera keyboard; handing a number to the dialler (no call was made).
- Light theme, four columns, lock screen preview, layout backup and restore.
- Memory did not grow after scrolling through all the contacts.

**1.1 on the phone, 13:43 to 13:55 (Android 17)**
- Working: install, setup, setting as home, Start, app list, weather, photos and people tiles.
- Working: typing, capitals, suggestions, symbols, emoji, caps lock, delete, switching keyboards.
- Working: the lock screen shows on wake with notification counts, and was gone once the phone was unlocked.
- Smoothness: 1.5% of 1,479 frames late on standard, 1.8% of 1,266 on full.

**On emulators (Android 15 and 16)**
- Working: folders, widgets, backup and restore (including a bad file), wrong and right PIN, music controls, gestures, and updating from 1.0.
- Seven of seven unit tests passed at 13:55.

**Problems the 13:49 phone test found, fixed 13:52**
- OnePlus's own keyboard icons overlapped the bottom row of keys.
- Suggestions stayed empty, because the phone's spell checker needs the whole sentence.

**Not checked yet**
- Music on tiles and the lock screen, on the phone.
- Double-tap to turn the screen off and hold Back for recent apps, on the phone. Both need Tessera's accessibility switch, which is off.
- Choosing a Start background or lock screen photo, web search, and a calendar event on its tile, on the phone.
- Fast two-thumb typing.
- 1.2 standard on the phone. It builds and passes its unit tests; only 1.2 full was installed.

## Why 1.0 failed

Not proven. It was not on the phone and left no crash record, which fits the install being blocked. The best guess is Google Play Protect, which in some countries blocks downloaded apps that ask to read notifications. 1.0 asked for that; 1.1 standard does not. Installing over wireless debugging may skip that block, so the phone test does not settle it.

## Files

| File | Built | Notes |
|---|---|---|
| `Tessera-1.0.apk` | 12:42 | First version |
| `Tessera-1.2.apk` | 17:38 | Newest standard |
| `Tessera-1.2-full.apk` | 17:38 | Newest full, the one on the phone |
| `Tessera-1.1.apk` | 13:34 | Standard. **Older than the keyboard fixes** |
| `Tessera-1.1-full.apk` | 13:34 | Full. **Older than the keyboard fixes** |
| `tessera-launcher/app/build/outputs/apk/standard/release/app-standard-release.apk` | 17:38 | Same as `Tessera-1.2.apk` |
| `tessera-launcher/app/build/outputs/apk/full/release/app-full-release.apk` | 17:38 | Same as `Tessera-1.2-full.apk` |
| `tessera-launcher/` | | Source code, 24 Kotlin files |
| `tessera-launcher/tessera-release.jks` and `keystore.properties` | | Signing key and its password. **Keep both private and safe:** without them, updates can't install over the current app |

## Phone settings after testing

- Keyboard switched back to Gboard. The Tessera keyboard is still turned on and can be chosen at any time.
- Tessera lock screen left on, as it was before the test.
- The Start layout was restored from a backup at 17:40, with all 20 tiles in their original places.
- The test backup and test picture were deleted from the phone.
- Amazon Pay was opened by a stray tap at 17:31 and closed at its loading screen. Nothing was done in it.
- Wireless debugging was still on at 17:46. Turn it off when testing is over.

## Next steps

1. Build Lumia-style Phone and Messages.
   - To replace the phone's own apps fully, Tessera would have to become the default phone and SMS app and be allowed to read messages and calls.
   - SMS access is another thing Play Protect's block looks for, so this belongs in the full version only.

## Known limits

- Opening a photo asks which gallery app to use until one is set as the default. Android shows that, not Tessera.
- The keyboard has no autocorrect or swipe typing.
- Android's own PIN and fingerprint screen can't be replaced.
- Inside other apps, the phone's normal buttons or gestures still apply.
- Tessera goes online only for weather, from Open-Meteo. Web searches open in the browser.
