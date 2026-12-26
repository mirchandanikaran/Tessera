# Changelog

All versions were built on 26 December 2026. Tests and timings are in [`progress.md`](progress.md).

## 1.6

**Added**
- "Open as a page" for the notification shade: an ordinary full-screen page instead of a window floating over other apps. It is the usual way on OnePlus, OPPO and realme phones, where the floating window makes the phone turn the taskbar off.

**Changed**
- The photos tile moves like the one on a Lumia. Each picture scrolls slowly from top to bottom, then the next rises in from below. Before, it slid to the next picture now and then and stood still in between.
- App icons in the shade keep their colours on phones that use full-colour notice icons. They were blank white squares.
- The brightness slider covers the whole range on OnePlus. It reached full brightness less than halfway along.
- Do not disturb can be switched off from the panel however it was switched on.
- The sound square shows the real setting during do not disturb, and no longer ends it.
- NFC opens Android's small pop-up switch, and hotspot opens its own page.

## 1.5

**Added**
- Word Flow: slide from letter to letter to write a word. Spaces and capitals are added, other guesses appear above the keys, and backspace removes the whole word just written.
- Hinglish words in Word Flow and in suggestions. On from the start on phones set to India.
- Suggestions now also finish the word being typed.

**Changed**
- On OnePlus, OPPO and realme phones Tessera's notification shade starts switched off and warns before it is turned on, because opening it makes the phone turn the taskbar off. While it is off its window doesn't exist at all.
- The taskbar page explains why the bar may have vanished.

## 1.4

**Added, full version only**
- Taskbar in every app, in place of Android's buttons, with a choice of buttons, order, size and colour. It can make way for full-screen apps.
- Notification shade: notifications by app, replies, swipe to clear, music, 13 control squares, brightness and volume.

**Changed**
- Times are always in 24-hour form.
- The live photos tile uses only the camera folder.
- Restoring a backup from before 1.4 leaves the taskbar and controls as they are.

**Fixed**
- After restoring a backup with another city, the forecast stayed on the old one.

## 1.3

**Added, full version only**
- Phone: history, speed dial, keypad, caller page, blocking and a call screen.
- Messages: SMS conversations, drafts, resending and replies from the notice.

**Changed**
- New Start button mark, and tiles lean back when pressed.

## 1.2

**Fixed**
- Settings, Weather, People and Photos tiles all opened whichever of those pages was used last.
- Text scrolled up behind the status bar and couldn't be tapped there.
- Some apps showed the wrong icon, and cloned apps looked the same as the originals.
- The A to Z grid was squashed while the keyboard was open.
- New folders opened partly off the screen.

## 1.1

**Added**
- Folders, weather, people and photos pages, widgets, lock screen, keyboard, hidden apps, first-run setup, and backup and restore.
- Two versions: standard, which asks for no special access, and full.

## 1.0

- First version: Start with live tiles, and the app list.

## Commits

| Commit | What it holds |
|---|---|
| `67c1a93` | Source code for 1.2, the first commit |
| `783f980` | APKs for 1.0 to 1.2, and the progress log |
| `4ece267` | Source code for 1.3 and 1.4 together. 1.3 was never committed on its own |
| `02d6808` | APKs for 1.3 and 1.4, and the updated progress log |
| `95ed256` | README, code guide and this changelog |
| `1b065e5` | Source code for 1.5 and 1.6 together. 1.5 was never committed on its own |
| `bf35870` | APKs for 1.5 and 1.6, and the updated progress log |
| The commit after that | README, code guide and changelog for 1.5 and 1.6 |
