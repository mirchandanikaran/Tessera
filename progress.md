# Tessera: progress

**Last updated:** 27 December 2026, 00:47 IST. All times below are IST on 26 December unless a date is given.

Tessera is a Lumia-style launcher for a OnePlus 13R (Android 17). It copies how Windows Phone looked and behaved, with its own name, icons and colours.

## Where things stand

- **On the phone:** Tessera 1.6 full, final build installed 22:18. It is the home screen, the phone app and, since 21:47, the SMS app.
- **New in 1.6:** a notification shade that works on this OnePlus, because it opens as an ordinary page, and a photos tile that scrolls like a Lumia's.
- **New in 1.5:** Word Flow (swipe typing) in English and Hinglish, and a fix so Tessera's shade can't cost the taskbar on OnePlus phones.
- **Taskbar in every app:** on again since 21:03 and not stopped by OnePlus since, also with Tessera's shade in use from 22:07. See "OnePlus blocks the shade".
- **Messages:** the tile opens Tessera's Lumia-style page. It shows 99 because many old texts in Android's store are unread.
- **GitHub:** 1.3 and 1.4 pushed to `main` at 19:42. 1.5 and 1.6 followed on 27 December 2026 at 00:47 (source code in `1b065e5`).
- **Still to try:** answering a real call, and sending and receiving real texts.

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
| 13:55 | Phone and SMS should imitate Windows Phone too | Built in 1.3, see 17:47 |
| 13:55 | Summarise progress in this file | Done 13:56 |
| 17:22 | "There are issues in the build": test everything by hand on the phone | Done, bugs found are fixed in 1.2. Gaps are under "Not checked yet" |
| 17:38 | Draw the original Windows icon | Not drawn, because it is Microsoft's trademark. The Start button picture setting works instead, and an original icon can be drawn on request |
| 17:45 | Save all progress here, with times | Done 17:46 |
| 17:47 | Build the Lumia-style Phone and Messages apps | Built and tested on an emulator. Real calls and texts still to be tried |
| During that work | Make the Lumia 520 firmware run on the phone | Not possible: it is a signed Windows Phone 8 image for the Lumia's own chip. Nothing from it was used |
| During that work | Push the code to GitHub, with the APKs and this file (side chat) | Done 17:48 and 17:59, for 1.2. 1.3 and 1.4 followed at 19:42 |
| 18:16 to 18:19 | New Start button mark, tiles leaning back (side chat) | Done, included in 1.3 |
| 18:42 | The real Windows logo on the Start button | Done on this phone at 18:45, with the picture setting. The logo is not in the app or its source code, because it is Microsoft's trademark |
| After 18:45 | Taskbar on screen all the time, in place of Android's, and adjustable | Built in 1.4. Works on the phone (19:45 to 19:49), then switched off by OnePlus because of the shade |
| After 18:45 | Notification shade and control panel | Built in 1.4. Works on an emulator. **Blocked by OnePlus on the phone** |
| About 19:12 | Times in 24-hour form | Done, everywhere in Tessera |
| About 19:14 | Save the current Start screen as JSON before testing, and say how to restore it | Done 19:15, before 1.4 touched the phone. See "Restoring the Start screen" |
| About 19:16 | README for GitHub, code documentation, commit details | Done: `README.md`, `docs/ARCHITECTURE.md`, `CHANGELOG.md`, and a comment on every main class |
| About 19:18 | Photos tile always from the camera folder | Done, checked on the emulator and the phone |
| About 19:18 | Study the Start layout and prepare samples | Done: three layouts in `start-layouts/`, also in the phone's Downloads |
| About 19:18 | Run and test 1.4 on the phone once installed | Done 19:26 to 19:35, except what needs the accessibility switch |
| About 19:41 | Turn on "Tessera buttons" and three-button navigation, test, and push to GitHub | Pushed. Both turned on and tested; OnePlus then turned "Tessera buttons" off |
| After 19:52 | Taskbar doesn't stay in other apps | Turned on again 21:03 with Tessera's shade off; the lasting fix is in 1.5 |
| After 19:52 | Word Flow keyboard, with Hinglish | Done in 1.5, tested on the emulator and the phone |
| After 19:52 | Messages still looks like Android's | Done 21:47: Tessera is the SMS app and the tile opens its own page |
| About 21:53 | The notification shade | Done in 1.6: opens as a page, tested on the phone |
| About 21:56 | Photos in the photos tile should scroll up, as on a Lumia | Done in 1.6, filmed on the phone |
| About 22:10 | The shade doesn't open | Fixed 22:10: on Start most pulls were ignored |
| About 22:12 | Make sure all the controls in the shade work; test everything | Done 22:13 to 22:22 on the phone. Five faults found and fixed |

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
| 17:47 | Phone and Messages started |
| 18:01 | First 1.3 build made, unit tests passed |
| 18:02 to 18:06 | Emulator: becoming the phone and SMS app; answering, mute, keypad, hold, calling out, call waiting |
| 18:07 to 18:10 | Emulator: swap, merge, text reply, missed calls, history, receiving and sending texts |
| 18:11 | Fixes: help for Android's "access denied" box, a line saying when Tessera isn't the default |
| 18:12 | Emulator: calls over the lock screen, which stayed locked |
| 18:13 | Fix: counts showed twice on the lock screen when a cloned profile had Tessera too |
| 18:17 | Fix: phone number links would have started asking which app to use, even with Google's dialler in charge |
| 18:20 | Rebuilt with the new Start button mark |
| 18:21 to 18:27 | Emulator: emergency number, drafts, deleting, blocking, speed dial |
| 18:28 | Tessera's own missed call notice added; both versions rebuilt |
| 18:30 | Final 1.3 files saved and their signing checked |
| 18:30 | Phone found to be on a call; install of 1.3 held back |
| 18:40 | 1.3 full installed at Karan's request while a call was active; the call stayed connected |
| 18:41 | Karan made Tessera the phone app. The call in progress stayed on Google's call screen |
| 18:42 | This file updated for the install |
| 18:43 | Real 2012 Windows logo fetched from Wikimedia Commons; white and blue pictures made from it |
| 18:45 | White logo set on the phone's Start button; Start tile positions checked, all the same as before 1.3 |
| 18:47 to 19:00 | Taskbar, shade and control panel built; first 1.4 test build |
| 19:00 to 19:13 | Emulator: opening and closing the shade at every speed, replying, clearing, each control, landscape, calls, gestures |
| 19:10 | Fixes: keyboard now shows above the shade, Enter sends a reply, Tessera's own notices are named Phone and Messages |
| 19:14 | 24-hour time |
| 19:15 | Start screen saved as JSON on the phone and the Mac |
| 19:19 | Photos tile limited to the camera folder |
| 19:20 | That JSON restored on the emulator with stand-ins for every app: all 23 tiles identical |
| 19:24 | All unit tests passed; 1.4 built |
| 19:26 | 1.4 full installed on the phone and its pages opened one by one |
| 19:30 | Three sample layouts made and loaded on the emulator |
| 19:33 | Fix: after restoring a backup with another city, the forecast stayed on the old one |
| 19:35 | Final 1.4 full installed; the file on the phone matches `Tessera-1.4-full.apk` |
| 19:42 | 1.3 and 1.4 pushed to GitHub `main` (`95ed256`) and checked there |
| 19:44 | Start screen saved again: the same 23 tiles |
| 19:45 | "Tessera buttons" and three-button navigation turned on |
| 19:46 to 19:49 | Taskbar tested in other apps on the phone, all passed |
| 19:49 | Shade opened over Calculator; OnePlus reported "Unauthorised device control blocked" and turned "Tessera buttons" off. Testing stopped |
| 21:03 | "Tessera buttons" turned on again with Tessera's shade off. The bar stayed |
| 21:36 | Word Flow's unit tests passed; first swipes on the emulator |
| 21:39 to 21:43 | Hinglish, other guesses, caps lock, password box, sideways and the off switch tested on the emulator |
| 21:45 | Start screen saved as JSON: now 25 tiles |
| 21:46 | 1.5 full installed on the phone |
| 21:47 | Tessera made the SMS app; the Messages tile opens Tessera's threads |
| 21:49 | Word Flow on the phone. "theek" came out as "thek" |
| 21:50 | Fix: the usual spelling now ranks above others that make the same swipe. 38 tests passed in both versions |
| 21:51 | Final 1.5 full installed; the file on the phone matches `Tessera-1.5-full.apk` |
| 21:56 to 22:04 | Shade as a page and the scrolling photos tile built and tested on the emulator |
| 22:06 | Start screen saved as JSON again (25 tiles), 1.6 full installed |
| 22:07 | Tessera's shade turned on and opened over Calculator. OnePlus did nothing |
| 22:08 | Found: pulls on Start mostly ignored, and white squares for app icons |
| 22:10 | Both fixed; final 1.6 full installed and the file checked against the Mac's |
| 22:11 to 22:12 | The owner's own pulls on Start all opened the shade |
| 22:13 to 22:17 | Every square and slider tried on the phone. Wrong: brightness, do not disturb, sound, NFC, hotspot |
| 22:18 | All five fixed; final 1.6 full installed |
| 22:19 to 22:22 | Those five, the screenshot, the links and the notices tested again, all right. Settings put back, test screenshot deleted |

## What has been built

- **Start:** resizable live tiles, folders, Android widgets, pinned contacts, four or six columns, 20 accent colours, photo background.
- **Live tiles:** clock, weather, photos, people, calendar. The full version adds message counts and music.
- **Pages:** weather forecast, people with favourites, photos with albums and favourites, app list with A-Z jump and search.
- **Taskbar:** back, Start and search on Tessera's own screens. The full version can show it in every app, with a choice of buttons, order, size and colour.
- **Lock screen:** a cover over Android's own lock, which still asks for the fingerprint or PIN.
- **Keyboard:** Word Flow swipe typing in English and Hinglish, flat square keys, pop-up letters, accents, symbols, emoji, spelling suggestions.
- **Extras:** first-run setup, hidden apps, pull down for notifications, layout backup and restore, on-phone crash report.
- **Phone (full version only):** history, speed dial, keypad with name suggestions, a page for each caller, blocking, call screen with mute, speaker, hold, swap and merge, text replies, missed call count on the tile.
- **Messages (full version only):** threads, speech-bubble chats, new message, drafts, replies from the notice, resend after a failure, unread count and preview on the tile.
- **Notification shade (full version only):** notifications by app, replies, swipe to clear, music, 13 control squares, brightness and volume.
- **Full version only:** double-tap to turn the screen off, hold Back for recent apps.

## Restoring the Start screen

The newest save, with 25 tiles, is `start-backup/tessera-start-2026-12-26-2206.json`, and has the same name in the phone's Downloads. The layout from before 1.4 is `start-backup/tessera-start-2026-12-26-1916.json`, in Downloads as `tessera-backup.json`.

1. Open Tessera settings and scroll to **backup**.
2. Tap **restore a backup** and pick the file.

It replaces the current tiles, folders and settings. Widgets and pictures, such as the logo on the Start button, aren't in the file. The sample layouts load the same way: `tessera-layout-1-one-screen.json`, `tessera-layout-2-classic-lumia.json` and `tessera-layout-3-live-first.json`.

## Turning on the taskbar and the shade

1. In Tessera settings, open **taskbar**, tap **in every app**, then turn on **Tessera buttons**.
2. If Android says "restricted setting", open App info, tap the three dots, then **Allow restricted settings**.
3. Switch Android's navigation to three buttons, so Tessera's bar covers that strip exactly. With gestures it covers the bottom edge of other apps.
4. For brightness and rotation, open **notification shade** in Tessera settings and turn on **brightness and rotation**.

Some banking apps won't open while any accessibility switch is on.

## OnePlus blocks the shade

The shade is a large window drawn over other apps by an accessibility service. Scam apps do the same, so OnePlus's fraud protection reacts: its log shows `notifyFraudFloatingWindow` as the shade opened, and the accessibility switch went off two seconds later. The taskbar, a thin strip, ran for over four minutes in eight apps without being stopped. That is a good sign, not proof that it never will be.

Since 1.6 the shade can open as an ordinary page, so nothing large floats over other apps. That is how it works on this phone since 22:07, and OnePlus has not reacted. The price: Android's own shade flashes past for about 0.3 seconds, and the app underneath pauses.

Tessera's shade starts switched off on OnePlus, OPPO and realme phones, and the floating way asks before it is turned on. Android's own shade opens as usual.

Nothing else changed at 19:49: home app, phone app, notification access, keyboard and permissions are as before.

## Turning on Phone and Messages

1. Open **Phone** or **Messages** in Tessera and tap **set as phone app** or **set as SMS app**.
2. If Android says access was denied, tap the help line Tessera then shows. In App info, tap the three dots, then **Allow restricted settings**, and try again. Android asks this of apps that didn't come from a store.
3. To go back, choose another app in Tessera settings, under "phone and messages".

What to know first:
- **Plain texts only.** Tessera can't receive or send picture messages. If one arrives while it is the SMS app, it shows a notice instead of the picture.
- **RCS chats stay in Google Messages.** Tessera can't show them.
- **Call recording and spam warnings** belong to Google's dialler and aren't in Tessera.
- **Emergency calls** use the phone's built-in call screen. Android does that itself.
- After Tessera becomes the phone app, tapping a phone number in another app may ask once which app to use.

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

**1.4 on the phone with "Tessera buttons" on, 19:45 to 19:49**
- The bar sits exactly on the strip apps leave free in Calculator, Clock, Play Store, Maps and Files, and also showed in Settings, Chrome and Photos.
- Back, hold Back for recent apps, Start and Search work. The keyboard sits above the bar. Sideways, the bar moves to the side.
- "Make way for full screen" hides the bar, and it is back within half a second. An extra button, large size and accent colour worked; all put back to normal.
- The shade opened once, from the left, and showed real notifications. OnePlus then blocked it. Nothing after that could be tested.
- No Tessera crashes.

**1.4 on the phone, 19:26 to 19:35**
- Start, app list, weather, photos, people, phone, messages, taskbar and notification settings all open. No crashes or freezes.
- All Start tiles are where they were. Notification access and the default apps are unchanged.
- Times show in 24-hour form on the clock tile, call history and forecast.
- The Photos tile shows a camera picture although 25 newer pictures sit in other folders.
- A real incoming call rang for 30 seconds with Tessera's call screen up.

**1.4 on an Android 16 emulator, 19:00 to 19:34**
- Taskbar: in every app, upright and sideways, hidden while locked, every button, changing order, size and colour, making way for full screen, switching off and on.
- Shade: opens at every pull speed tried, from Start and other apps, sideways and with gestures; reply, open, swipe away, clear all; closes with Back, a swipe up, Home, a call or locking.
- Controls checked against Android's real settings: rotation, do not disturb, sound, brightness, automatic brightness, volume, screenshot, music buttons. Wi-Fi and Bluetooth open Android's own switch.
- Backup and restore, including the phone's real file and all three sample layouts.
- Unit tests: 26 of 26 passed for each version, 52 in total.
- The standard version still asks for no call, SMS, notification or accessibility access.

**1.3 on an Android 16 emulator, 18:01 to 18:30 (pretend calls and texts)**
- Calls: in, out, waiting, swap, merge, hold, mute, in-call keypad, ignore, ignore with a text, missed, answered over a locked screen. Hanging up on a locked phone left it locked.
- Phone page: history, caller page, speed dial, name suggestions while typing, blocking a number, missed call notice and "call back", which fills in the keypad without dialling.
- Messages: receiving, sending, long texts, failure with no signal and resending, reply from the notice, drafts, deleting a thread, links from other apps, picture message notice.
- Without being the default: history and texts can still be read, and Google's or the phone's own apps keep opening all call and text links.
- Handing the job back to the old apps works.
- Unit tests: 15 of 15 passed for each version, 30 in total.
- No Tessera crashes.
- The standard version still asks for no call, SMS, notification or accessibility access.

**1.3 on the phone, 18:40 to 18:45 (a call was active, so only light checks)**
- Version 1.3 confirmed, notification access kept, no crashes or freezes recorded since the install.
- The call that was active before the install was still connected after it.
- Tessera took over as phone app: Android gave it the call access it needs, and phone number links now open Tessera's keypad.
- Start tile positions are the same as before the update (compared 18:45). Messages has not been opened by the tester on the phone.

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

**1.5, Word Flow**
- Unit tests: 38 of 38 pass in each version. Made-up shaky swipes give the right word first in 94% of ordinary English, 81% when careless and 89% in Hinglish; the word is offered above the keys in 97% or more. These are simulations, not a real finger.
- Emulator: spaces and capitals, full stop, whole-word backspace, choosing another guess, tapping after a swipe, neighbouring keys, caps lock, sideways, Word Flow off, Hinglish. No swiping in a password box. No crashes.
- Phone, in the settings search box: "hello how are you", "yaar kya kar rahe ho", "bahut acha theek nahi saath" all right. "kal milte hain" gave "mile", a similar path; "milte" was the first other guess on the emulator.
- Phone: installing the update kept the taskbar switch, phone app, SMS app and keyboard. In Calculator only the bar's window exists, and OnePlus logged nothing.

**1.6, shade and photos tile**
- Unit tests: 38 of 38 pass in each version.
- Emulator, shade as a page: quick and slow pulls, right-hand side for all controls, Back, Start, Home, swiping it away, locking with it open, sideways, a typed reply, opening a message, and switching to floating and back. No crashes.
- Phone: opened over Calculator, Settings and Start, about a dozen times. The switch stayed on and `notifyFraudFloatingWindow` never appeared. Notices, icons and all 13 squares show.
- Phone: the photos tile filmed for 17 seconds. Each picture scrolls up, then the next comes in from below.
- Phone, controls that work right in the panel: torch, rotation, do not disturb, sound and vibrate, screenshot, brightness (4 steps from dim to full), automatic brightness, volume.
- Phone, controls that open Android's own switch: Wi-Fi, Bluetooth, internet, flight mode, location, battery saver, hotspot, NFC. Each opens the right page. The switches on them weren't pressed, because Wi-Fi carries the test connection.
- Phone, notices: opening one, expanding, swiping away, all settings, more and less controls, Android's own panel.
- Found while testing: `uiautomator dump` switches Tessera's service off for some seconds, so a pull then opens Android's shade. Don't use it while the owner is trying things.

**Not checked yet**
- The final 1.6 over apps other than Start with a real finger, replying from the shade, "clear all" and the music buttons on the phone, and whether OnePlus leaves it alone for days.
- What the moving photos tile costs in battery. It rests while Start is out of sight.
- Word Flow with a real finger, and in email and web address boxes, where it should be off.
- 1.5 and 1.6 standard on any phone. They build and pass their unit tests.
- On the phone: the bar on the lock screen.
- Answering a real call and sending real texts on the phone, including sound, Bluetooth, the screen turning off at the ear, and choosing between two SIMs.
- What a busy or failed call says on the call screen. The emulator couldn't make one.
- Voicemail and special codes such as `*#06#`.
- Music on tiles and the lock screen, on the phone.
- Double-tap to turn the screen off and hold Back for recent apps, on the phone. Both need Tessera's accessibility switch, which is off.
- Choosing a Start background or lock screen photo, web search, and a calendar event on its tile, on the phone.
- Fast two-thumb typing.
- 1.2, 1.3 and 1.4 standard on the phone. They build and pass their unit tests; only the full versions were installed.

## Why 1.0 failed

Not proven. It was not on the phone and left no crash record, which fits the install being blocked. The best guess is Google Play Protect, which in some countries blocks downloaded apps that ask to read notifications. 1.0 asked for that; 1.1 standard does not. Installing over wireless debugging may skip that block, so the phone test does not settle it.

## Files

| File | Built | Notes |
|---|---|---|
| `Tessera-1.0.apk` | 12:42 | First version |
| `Tessera-1.6-full.apk` | 22:18 | Newest full. On the phone |
| `Tessera-1.6.apk` | 22:23 | Newest standard |
| `Tessera-1.5-full.apk` | 21:50 | Full |
| `Tessera-1.5.apk` | 21:50 | Standard |
| `Tessera-1.4-full.apk` | 19:34 | Full |
| `Tessera-1.4.apk` | 19:34 | Standard |
| `start-backup/` | 19:15 to 22:06 | Four saves of the Start screen |
| `start-layouts/` | 19:30 | Three sample layouts with pictures, and `compare.png` |
| `Tessera-1.3-full.apk` | 18:30 | Full |
| `Tessera-1.3.apk` | 18:30 | Standard |
| `Tessera-1.2.apk` | 17:38 | Standard |
| `Tessera-1.2-full.apk` | 17:38 | Full |
| `Tessera-1.1.apk` | 13:34 | Standard. **Older than the keyboard fixes** |
| `Tessera-1.1-full.apk` | 13:34 | Full. **Older than the keyboard fixes** |
| `tessera-launcher/app/build/outputs/apk/standard/release/app-standard-release.apk` | 22:23 | Same as `Tessera-1.6.apk` |
| `tessera-launcher/app/build/outputs/apk/full/release/app-full-release.apk` | 22:23 | Same as `Tessera-1.6-full.apk` |
| `start-logo/windows-start-white.png` | 18:44 | Windows logo, white on clear, 1024 px. In use on the phone, copy in its Pictures folder |
| `start-logo/windows-start-blue.png` | 18:44 | Same logo in its original blue |
| `start-logo/windows-logo-2012.svg` | 18:43 | The original drawing, as downloaded |
| `tessera-launcher/` | | Source code, 38 Kotlin files. On GitHub up to 1.6 |
| `tessera-launcher/tessera-release.jks` and `keystore.properties` | | Signing key and its password. **Keep both private and safe:** without them, updates can't install over the current app |

## Phone settings after testing

- Keyboard set to Tessera's at 21:49. It was Gboard before. To swap, hold the space bar, or tap **Tessera keyboard** in Tessera settings.
- Hinglish words turned on at 21:49. Tessera's notification shade turned on at 22:07.
- SMS app changed from Google Messages to Tessera at 21:47.
- Tessera lock screen left on, as it was before the test.
- The Start layout was restored from a backup at 17:40, with all 20 tiles in their original places.
- The test backup and test picture were deleted from the phone.
- Amazon Pay was opened by a stray tap at 17:31 and closed at its loading screen. Nothing was done in it.
- Wireless debugging was still on at 17:46. Turn it off when testing is over.

## Next steps

1. Send a text and get one back in Tessera, and answer a real call.
2. Perhaps add "mark all as read" to Messages, so the tile's count means something.

## Known limits

- Opening a photo asks which gallery app to use until one is set as the default. Android shows that, not Tessera.
- The keyboard has no autocorrect. Word Flow doesn't learn new words or predict the next one.
- Android's own PIN and fingerprint screen can't be replaced.
- Inside other apps, the phone's normal buttons or gestures still apply until "Tessera buttons" is turned on.
- On the lock screen and in full-screen apps, a swipe from the top opens Android's shade.
- Wi-Fi, Bluetooth, internet, flight mode, location, hotspot, NFC and battery saver open Android's own switch, because apps aren't allowed to change them.
- Phone and Messages exist only in the full version. SMS access is another thing Play Protect's block looks for, so the standard version leaves it out.
- Tessera goes online only for weather, from Open-Meteo. Web searches open in the browser.
