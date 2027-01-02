# Simple Mode — an "Assistive Access"-style Android launcher

A home screen with a few large apps that you choose. To leave, touch and hold the
lock 🔒 in the corner, choose for how long and enter the PIN. That takes you back to the regular phone.

The app is available in 11 languages (English, Portuguese, Spanish, French, German, Italian, Russian,
Japanese, Simplified Chinese, Hindi and Indonesian) and follows the device language. On Android 13 or
newer it can also be chosen just for this app, under **App languages** in the phone settings.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home-ocean.png" width="160"><br>Ocean · app colors · Delta icons</td>
    <td align="center"><img src="docs/screenshots/settings-ocean.png" width="160"><br>Settings in the Ocean colors</td>
    <td align="center"><img src="docs/screenshots/home-lavender.png" width="160"><br>Lavender · small, icon only · Lawnicons</td>
    <td align="center"><img src="docs/screenshots/settings-lavender.png" width="160"><br>Settings in the Lavender colors</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/home-dunes.png" width="160"><br>Dunes · large list, dark tiles · Arcticons</td>
    <td align="center"><img src="docs/screenshots/settings-dunes.png" width="160"><br>Settings in the Dunes colors</td>
    <td align="center"><img src="docs/screenshots/home-terracotta.png" width="160"><br>Terracotta · glass tiles · serif font</td>
    <td align="center"><img src="docs/screenshots/settings-terracotta.png" width="160"><br>Settings in the Terracotta colors</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/appearance-light.png" width="160"><br>Appearance with live preview (light theme)</td>
    <td align="center"><img src="docs/screenshots/appearance-dunes.png" width="160"><br>Theme, background, tiles and icon pack</td>
    <td align="center"><img src="docs/screenshots/apps.png" width="160"><br>Choosing the apps (Aurora colors)</td>
    <td align="center"><img src="docs/screenshots/pin.png" width="160"><br>PIN to leave simple mode</td>
  </tr>
</table>

With the **Background** theme, the settings screens take their colors from the chosen background. The screenshots were taken on the Android emulator, with the open-source icon packs [Delta](https://github.com/Delta-Icons/android), [Lawnicons](https://github.com/LawnchairLauncher/lawnicons) and [Arcticons](https://github.com/Arcticons-Team/Arcticons).

## Prebuilt APK

Download the APK from the [Releases](https://github.com/ThalesBezerra21/simple-mode-launcher/releases)
page. Each release has:

- `modo-simples-<version>.apk`: production build, signed with the release key (use this one).
- `modo-simples-<version>-debug.apk`: debug build.

Install with `adb install -r modo-simples-<version>.apk`, or copy it to the phone and open it
(you need to allow "install unknown apps"). The two builds have different signatures:
to switch from one to the other, uninstall the previous one first.

Versions follow `MAJOR.MINOR.PATCH`; the Android `versionCode` is `MAJOR×10000 + MINOR×100 + PATCH`
(1.0.0 → 10000), and each release is tagged `vMAJOR.MINOR.PATCH`. Releases are built and published
automatically when changes are merged into `main`; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Build and install

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On first launch the app asks for a PIN and shows the settings. Then:

1. **Simple mode apps**: check the apps that will appear.
2. **Normal mode launcher**: choose the original launcher (e.g. Pixel Launcher, One UI Home).
3. **Set as default launcher**: choose "Simple Mode" as the home app.
4. **Turn on simple mode now**.

Under **Appearance** you choose the background (built-in backgrounds or a photo), the icon size
(small with 3 per row, medium with 2, or large in a list), the tile style (app colors, glass,
dark, or none — just the icon without the square), an icon pack, whether app names are shown,
and the app order. A preview shows the result instantly. The photo can be chosen even while
simple mode and full lock are on.

Icon packs installed on the phone show up in the list. Three free, open-source packs can also be
downloaded right there, without installing anything: [Lawnicons](https://github.com/LawnchairLauncher/lawnicons)
(19 MB, Apache 2.0), [Delta](https://github.com/Delta-Icons/android) (62 MB, CC BY-NC-ND 4.0) and
[Arcticons](https://github.com/Arcticons-Team/Arcticons) (74 MB, CC BY-SA 4.0). The file comes from
the project's official release page, is accepted only if its SHA-256 matches the one in the code,
and stays in the app's private storage, where the icons are read directly from it. This works even
in simple mode and with full lock on, where the app store can't open. Downloaded packs can be
deleted with the trash button. This is the only thing the app uses the internet for.

Apps are laid out in pages: when they don't fit on the screen, swipe sideways (the dots at the
bottom show the page). Touching and holding an app opens a menu with **Open**, **App info**,
**Uninstall** (only for apps that didn't come preinstalled) and **Remove from simple screen**; in
simple mode, the options marked with 🔒 ask for the PIN.

The gear ⚙ on the simple screen opens the settings. While simple mode is on, the appearance can
be changed freely; important changes (apps shown, normal mode launcher, PIN, automatic return,
leaving simple mode) ask for the PIN and are marked with 🔒.

At the top of the settings is today's summary: how many times simple mode was turned off and
the usage time in each mode, counting only while the screen is on and unlocked. This time comes
from Android's usage events (the same ones Digital Wellbeing uses), so you need to allow
"usage access" once through the button shown in the summary (Android 9 or newer). Tapping the
summary shows that time by day, by hour and by app: tap a day of the week at the top to see it, an
hour to see only its apps, or an app to see only that app in both charts. The arrows go back up to
four weeks. Android itself forgets these events after a few days, so the app saves the totals of
each day, only on the phone.

The summary highlights the total and splits it between simple mode, normal mode and each focus list
that was on. The use with a focus list on counts only for that list. The screen by day shows the same
split for the chosen day; days saved before the version that added it don't have it.

During focus mode the summary is about the list in use: how long it has been on today, in each of
the last seven days and in all of them, and how long the phone was used today while it was on. Only
the last one needs usage access. The app counts these times since the version that added them.

In normal mode a permanent notification shows the time left, if there's an end, and has a button to
go back to simple mode (tapping the notification does the same). The app also returns to simple mode
on its own when the screen turns off (this can be turned off in the settings).
Leaving simple mode asks for how long, with the same options as focus mode: when the time is up,
simple mode comes back by itself, even in the middle of an app. Until then, turning the screen off
doesn't end normal mode; the setting above applies only to "Until I turn it off".
If no launcher is chosen for normal mode, the app shows a list of all apps with a search bar at
the top (accent-insensitive; "Go" on the keyboard opens the first result).
The "Simple Mode" icon in the app drawer opens the settings.

> **Note when updating:** reinstalling or updating the app makes Android go back to the previous
> launcher. Without full lock, set Simple Mode as the default launcher again after updating.
> With full lock on, the app does this by itself.

## Focus mode

Focus mode allows only the apps of one list, for some time or until you turn it off. Tap the
target button on the home screen (or **Settings → Focus lists**) to create, edit and delete lists,
each one with its own name and apps, and tap a list to start it: 15 minutes to 4 hours, until a time
you pick, or until you turn it off.

A list can also start and end by itself: while editing it, **Add time** sets a start and an end for
one date or for some days of the week, repeating every week. A list can have several times.

While it's on, the home screen shows only the apps of that list, and a permanent notification shows
the time left and an **End focus mode** button. The ✕ on the home screen ends it too, in case
notifications are turned off for the app.

- The first time the screen opens, a popup explains it with an animation; the ⓘ button opens it again.
- Two lists come ready, made from the apps the phone has: **Work and study** (email, calendar,
  browser, calculator, productivity apps) and **Essentials** (phone, messages, contacts, camera, maps,
  clock). They can be edited or deleted.
- Each list can have its own look, under **Appearance** while editing it: background (a built-in one or
  a photo), theme, icon size, tile style, icon pack, app names, font and app order. Whatever isn't changed
  follows the app's **Appearance** screen, and **Use default** undoes a change. It shows only while
  focus mode is on; the lock screen doesn't change. The theme (popups and settings screens) takes the
  colors of the list's background by default, whatever the app's theme is.
- Each list turns on Android's **Do Not Disturb** while it's in use, and turns it off at the end (unless
  it was already on). It's on by default and can be turned off while editing the list. The exceptions
  chosen in Android (calls, alarms...) still apply. The first time, it asks for Do Not Disturb access;
  **Start without it** turns the option off for that list.
- When the times of two lists overlap, the app warns while the time is being added, and the schedule
  created last is the one used; the other one takes over again if it lasts longer. A session started
  by hand comes first: scheduled ones wait for it to end.
- Ending a scheduled session early needs the PIN, and skips it until its next time. While it's running,
  the PIN is also needed for what would get around it: starting another list, changing or deleting
  lists, and the protected options in Settings. Ending a session started by hand doesn't need it, but a
  list scheduled for that time takes over.
- Times that go past midnight end on the next day, and a time with a date is removed from the list after
  it's over.
- The start uses an exact alarm, a permission Android grants by itself. After the phone restarts, the
  schedules work again once the home screen shows up.
- It works from normal mode and from simple mode, and goes back to the same mode when it ends. If
  "Re-enable simple mode on screen off" is on and the screen turns off meanwhile, it ends in simple mode.
- From simple mode, it asks for the PIN only to start a list with apps outside simple mode (marked
  with 🔒), to add such apps to a list or to schedule a list that has them. Opening the screen, using the apps already allowed and
  ending a session started by hand don't ask.
- Other apps are blocked the same way as in simple mode, so it needs full lock or
  [usage access](#protection-without-full-lock), and Simple Mode as the default launcher. With full
  lock, the notification shade can be opened during focus mode, to reach the button.
- Calls, permission prompts and the other system functions listed below keep working.

## Full lock (recommended)

Without it, the notification shade and the recent apps stay available, and the
[protection below](#protection-without-full-lock) closes any app opened through them that isn't on
the simple screen.
With the app as *Device Owner*, it uses Android's Lock Task Mode: the notification shade,
recents and launcher switching are blocked, and only the chosen apps (and the dialer,
the Play Store and the Google app) open.

```bash
adb shell dpm set-device-owner com.modosimples.launcher/.AdminReceiver
```

First remove the accounts from the device (Settings → Accounts) and add them back afterwards.
Android only accepts this command when the device has no accounts.
To uninstall the app later, use **Turn off full lock** in the settings.

## Protection without full lock

When full lock isn't possible, Simple Mode keeps the simple screen in front by itself. It needs
**usage access** (Settings → Apps → Special access → Usage data access): while it's missing, the
simple screen shows a popup with an animation of the switch to turn on, and **Turn on** opens
that setting directly. Every fraction of a second while the screen is on, the app checks which
app was opened last; if it isn't on the simple screen, it goes back home and shows a popup saying
the app isn't on the simple screen.

Allowed without being on the simple screen: the status bar, the dialer, the keyboard, permission
prompts, the screensaver and **system functions**: system apps with no icon in the app list,
which other apps call, such as the share sheet, the app/photo/file pickers, Quick Share, printing
and the system recents screen. An app that isn't on the simple screen and is picked from recents
is closed right away. Settings, Camera, Gallery etc. have an icon and stay blocked.

The **Play Store** and the **Google app** are also allowed, because other apps open them for purchases,
updates, reviews or voice and image search. Android doesn't tell which app opened them, so they also
open from recents or a notification.

Why not an accessibility service: banking apps (Nubank, Inter, BB…) refuse to open while an
unknown accessibility service is on, because Pix scams use accessibility to control the phone.
Play Protect also blocks apps from outside the Play Store that declare one, or that ask to read
notifications or SMS, so Simple Mode uses none of these.

On Android 8 usage access lacks the needed events: there, only full lock blocks other apps.

## Translations

Strings live in `app/src/main/res/values*/strings.xml`:

| Folder | Language |
|---|---|
| `values/` | English (default) |
| `values-pt/` | Portuguese |
| `values-es/` | Spanish |
| `values-fr/` | French |
| `values-de/` | German |
| `values-it/` | Italian |
| `values-ru/` | Russian |
| `values-ja/` | Japanese |
| `values-zh-rCN/` | Chinese (Simplified) |
| `values-hi/` | Hindi |
| `values-in/` | Indonesian |

To add a language, copy `values/strings.xml` to `values-<code>/strings.xml` and translate it. The
list of languages shown in Android's app language setting is generated from these folders
(`generateLocaleConfig`), and the build fails if any string is missing in a language.

## Project structure

| File | Purpose |
|---|---|
| `HomeActivity.kt` | Home screen: simple grid or hand-off to normal mode |
| `PinActivity.kt` | PIN keypad (create/verify). After 5 failures, waits get longer each time |
| `AdminActivity.kt` | Settings |
| `AppPickerActivity.kt` | Choosing the apps (simple mode or a focus list) |
| `AppearanceActivity.kt` | Background, size and style, with preview (default look or a focus list) |
| `OrderActivity.kt` | App order |
| `Focus.kt` | Focus mode: lists, the current session and the scheduled ones |
| `FocusHistory.kt` | When each focus list was on, for four weeks |
| `FocusSchedule.kt` | One scheduled time of a focus list |
| `FocusReceiver.kt` | Alarm that starts and ends the scheduled focus times, and ends normal mode when its time is up |
| `FocusListActivity.kt` | Creating and editing a focus list |
| `FocusScheduleDialog.kt` | Popup to add or change a scheduled time |
| `Dnd.kt` | Do Not Disturb during focus mode |
| `FocusActivity.kt` | Focus lists and starting focus mode |
| `DurationDialog.kt` | Popup that asks for how long focus mode or normal mode stays on |
| `FocusDemoView.kt` | Animation in the popup that explains focus mode |
| `SimpleScreenView.kt` | The simple screen (used on the home screen and in the preview) |
| `Pager.kt` | Horizontal home screen pages (swipe sideways) |
| `ScreenLook.kt` | What makes up the look of the simple screen: the default one and the changes of each focus list |
| `Look.kt` | Backgrounds, per-app color and tile drawing |
| `WallpaperSwatch.kt` | Thumbnail of a background, in the pickers |
| `ArtWallpaper.kt` | Backgrounds drawn in code (gradients, boho, dunes) |
| `IconPacks.kt` | Icon pack support (ADW/Nova/Apex/GO format) |
| `IconPackDownloads.kt` | Downloadable open-source icon packs (download, SHA-256 check, storage) |
| `Kiosk.kt` | Lock Task Mode (full lock) |
| `Guard.kt` | Which apps and system screens may stay open in simple mode |
| `UsageGuardService.kt` | Protection through usage access: closes apps that aren't on the simple screen |
| `UsageAccessDemoView.kt` | Animation in the popup that asks for usage access |
| `NormalModeService.kt` | Normal mode notification and automatic return to simple mode when the screen turns off or the chosen time is up; focus mode notification and timer |
| `Stats.kt` | Daily stats (exits, time in each mode and time in each app) |
| `UsageHistory.kt` | Saves the usage time of each finished day, for four weeks |
| `ModeChart.kt` | Bar and legend of the usage time in each mode and focus list |
| `UsageActivity.kt` | Usage by day, by hour and by app, opened from the summary in the settings |
| `ChartColumn.kt`, `ChartPlot.kt` | One column of the usage charts, and the scale around them |
| `UpdateReceiver.kt` | After an app update, restores the home screen (with full lock) |
| `Updates.kt` | Checks the latest GitHub release, downloads the APK and installs it (PackageInstaller) |
| `UpdateActivity.kt` | New version screen: summary from the release notes and the download button |
| `Prefs.kt` | Preferences; PIN stored as a salted PBKDF2 hash |

## License

Source-available, **all rights reserved**. You may read the code, install the official APKs from
Releases and build it for your own personal use. Redistributing it, publishing it (or a modified
version) in any app store, and any commercial use are not allowed without written permission.
See [LICENSE](LICENSE).
