# Simple Mode — an "Assistive Access"-style Android launcher

A home screen with a few large apps that you choose. To leave, touch and hold the
lock 🔒 in the corner and enter the PIN. That takes you back to the regular phone.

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

The [`apk/`](apk/) folder has two prebuilt APKs:

- [`modo-simples-release.apk`](apk/modo-simples-release.apk): production build, signed with the release key (use this one).
- [`modo-simples-debug.apk`](apk/modo-simples-debug.apk): debug build.

Install with `adb install -r apk/modo-simples-release.apk`, or copy it to the phone and open it
(you need to allow "install unknown apps"). The two builds have different signatures:
to switch from one to the other, uninstall the previous one first.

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
"usage access" once through the button shown in the summary (Android 9 or newer).

In normal mode there is a "Tap to return to simple mode" notification, and the app also returns
to simple mode on its own when the screen turns off (this can be turned off in the settings).
If no launcher is chosen for normal mode, the app shows a list of all apps with a search bar at
the top (accent-insensitive; "Go" on the keyboard opens the first result).
The "Simple Mode" icon in the app drawer opens the settings.

> **Note when updating:** reinstalling or updating the app makes Android go back to the previous
> launcher. Without full lock, set Simple Mode as the default launcher again after updating.
> With full lock on, the app does this by itself.

## Full lock (recommended)

Without it, someone can leave simple mode through the notification shade or the recent apps.
With the app as *Device Owner*, it uses Android's Lock Task Mode: the notification shade,
recents and launcher switching are blocked, and only the chosen apps (and the dialer) open.

```bash
adb shell dpm set-device-owner com.modosimples.launcher/.AdminReceiver
```

First remove the accounts from the device (Settings → Accounts) and add them back afterwards.
Android only accepts this command when the device has no accounts.
To uninstall the app later, use **Turn off full lock** in the settings.

## Recent apps protection (without full lock)

The recent apps screen is drawn by the system launcher (Pixel Launcher, One UI…), not by this
app. That's why it shows the system wallpaper and lets you open recently used apps. A regular
launcher can't replace that screen.

When full lock isn't possible, turn on the **Simple Mode: protection** service in
**Settings → Accessibility** (there's a button for it in the app's settings). While simple mode
is on, it instantly closes the recents screen and any app that isn't on the simple screen,
going back home. The status bar, the dialer, the keyboard, permission prompts and system screens
opened by the app itself (photo picker, uninstall, app info) stay allowed.
The service doesn't read the screen content, only the name of the app that appeared. On
Android 13 or newer, if the option is greyed out, open **App info → ⋮ → Allow restricted settings**.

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
| `AppPickerActivity.kt` | Choosing the apps |
| `AppearanceActivity.kt` | Background, size and style, with preview |
| `OrderActivity.kt` | App order |
| `SimpleScreenView.kt` | The simple screen (used on the home screen and in the preview) |
| `Pager.kt` | Horizontal home screen pages (swipe sideways) |
| `Look.kt` | Backgrounds, per-app color and tile drawing |
| `ArtWallpaper.kt` | Backgrounds drawn in code (gradients, boho, dunes) |
| `IconPacks.kt` | Icon pack support (ADW/Nova/Apex/GO format) |
| `IconPackDownloads.kt` | Downloadable open-source icon packs (download, SHA-256 check, storage) |
| `Kiosk.kt` | Lock Task Mode (full lock) |
| `GuardService.kt` | Accessibility protection: closes recents and disallowed apps in simple mode |
| `NormalModeService.kt` | Notification and automatic return to simple mode when the screen turns off |
| `Stats.kt` | Daily stats (exits and time in each mode) |
| `UpdateReceiver.kt` | After an app update, restores the home screen (with full lock) |
| `Prefs.kt` | Preferences; PIN stored as a salted PBKDF2 hash |
