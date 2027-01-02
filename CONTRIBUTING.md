# Contributing

## Branches

| Branch | What it is | How changes get in |
|---|---|---|
| `develop` | Integration branch, the default branch of the repository | Pull requests from `feature/*`, `fix/*`, etc. |
| `main` | What was released. **Every merge into `main` becomes a release.** | Only PRs from `develop` (a normal release) or from `hotfix/*` (an emergency) |

CI rejects a PR into `main` from any other branch. Nobody pushes directly to `main` or `develop`.

When a PR is merged, GitHub deletes its source branch automatically (`feature/*`, `hotfix/*`, …).
`main` and `develop` are protected and are never deleted, including when `develop` is the source of
a release PR. Locally, `git fetch --prune` removes the deleted branches from `origin/*`.

### Regular work

1. Branch off `develop`: `git switch develop && git pull && git switch -c feature/my-change`.
2. Open a PR into `develop`, with a Conventional Commits title in English (see
   [Language and commits](#language-and-commits)), and fill in the
   [description template](.github/pull_request_template.md). CI must pass (see [Checks](#checks)).
3. Merge it. Squash merge is fine for feature branches: the PR title becomes the commit message.

### Releasing

1. In `develop`, bump the version in `app/build.gradle.kts` (see [Versions](#versions)) and add
   `release-notes/X.Y.Z.md` for that version in the same PR (see [Release notes](#release-notes)).
   The build fails without the notes file.
2. Open a PR **from `develop` into `main`**.
3. Merge with a **merge commit** (not squash), so `main` and `develop` keep the same history.
4. The [Release workflow](.github/workflows/release.yml) then:
   - creates the tag `vX.Y.Z` from `versionName`, and fails if that tag already exists (you forgot
     to bump the version);
   - builds the release APK signed with the release key, and the debug APK;
   - publishes a GitHub Release `Simple Mode X.Y.Z` with `modo-simples-X.Y.Z.apk` and
     `modo-simples-X.Y.Z-debug.apk`. Its text is the *What's new* section of
     `release-notes/X.Y.Z.md` (in English), followed by the notes GitHub generates from the merged
     PRs. The *In-app summary* is attached as `in-app-summary.json`.
5. Within a few hours, installed copies of the app show **New version available** at the top
   of their settings (see [In-app updates](#in-app-updates)).

### Hotfix (emergency)

1. Branch off `main`: `git switch main && git pull && git switch -c hotfix/what-broke`.
2. Fix it, bump the **PATCH** version (e.g. 1.0.0 → 1.0.1) and add `release-notes/1.0.1.md`.
3. Open a PR into `main`, then merge it with a merge commit. A release is published as above.
4. The release workflow opens a **`main` → `develop` PR** so the fix also lands in `develop`. Merge
   it with a merge commit. If the PR can't be opened automatically (see [Setup](#one-time-setup)),
   open it yourself. Don't skip this step, or the next release from `develop` will undo the fix.
   (After a normal release from `develop` there's nothing to bring back, so no PR is opened.)

## Release notes

Each version has its notes in [`release-notes/X.Y.Z.md`](release-notes/), written in the same PR
that bumps the version. They're reviewed like code, and the build checks them: the
`checkReleaseNotes` task runs before every build (like `checkHardcodedUiText`), so
`./gradlew assembleDebug` fails locally and in CI when

- `release-notes/<versionName>.md` doesn't exist for the current `versionName`;
- a file is missing `## What's new` or `## In-app summary`, or one of them is still the empty
  template;
- the current version's *In-app summary* is missing one of the app's languages or has a block
  for a language the app doesn't have (the list comes from the `values-xx/` folders, so adding a
  language to the app also makes it required here), or a block is over 700 characters;
- a file in `release-notes/` isn't named `X.Y.Z.md` (other than its README).

Older files are only checked for structure, so adding a language doesn't mean rewriting old
notes. The template, with comments explaining each part, is in
[`release-notes/README.md`](release-notes/README.md):

```markdown
## What's new

In English. Didactic explanation for someone who didn't follow development: what changed, why,
and what people will notice. Optional ### New features / ### Fixes / ### Other changes.

## In-app summary

### en
- Short, plain sentences for whoever looks after the phone. No technical terms.

### de
- One block for each app language: en, de, es, fr, hi, id, it, ja, pt, ru, zh-CN.
```

- **What's new** is the GitHub release text, so the release is entirely in English: this section
  followed by the list of PRs that GitHub generates.
- **In-app summary** is *not* in the release text. It's attached to the release as
  `in-app-summary.json` (`{"en": "...", "pt": "...", ...}`), which the app shows when someone taps
  *New version available*, in the device's language (else English).
- **Which summary the app shows** depends on the installed version. The build puts the summaries of
  the last five X.Y.0 versions and of the hotfixes of the current one in `in-app-summary.json`, so
  write in each file only what that version changes:
  - whoever is missing one or more X.Y.0 sees the news of each of them, and no hotfixes: from 2.1.1
    to 2.2.1, the notes of 2.2.0;
  - whoever already has the last X.Y.0 sees the hotfixes they're missing: from 2.2.0 to 2.2.1, the
    notes of 2.2.1.

  Apps up to 2.2.0 can't choose: they show the notes of the hotfix and of its X.Y.0 together.
- HTML comments (`<!-- -->`) are ignored.

To see what will be published:

```bash
./gradlew releaseNotes && cat app/build/release-notes.md app/build/in-app-summary.json
```

## In-app updates

The app checks `releases/latest` of this repository at most every 6 hours while the settings are
open, or right away when you tap **Version** in the settings. When the release is newer than the
installed app, the settings show a **New version available** card at the top. It opens a screen
with the summary from the `in-app-summary.json` asset and a button that downloads
`modo-simples-X.Y.Z.apk` from the release and installs it. That's why those two asset names must
not change (see `Updates.kt`).

- In simple mode, installing asks for the PIN.
- With full lock (device owner) the update installs silently. Otherwise Android asks for
  confirmation, and the first time it asks to allow Simple Mode to install apps.
- While it installs, the protection of simple mode lets Android's confirmation and the system apps that
  check installs open, for at most 10 minutes. Play Protect belongs to the Play Store, which is always
  allowed. The install can be canceled at any time, since Android doesn't always say how it ended.
- Android only accepts the update when it's signed with the same key as the installed app, so it
  works for copies installed from release APKs, not for debug builds.

## Language and commits

Everything written for contributors is in **English**: code comments, function, class and object
names, `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, the *What's new* part of release notes, commit
messages, and PR titles and descriptions. (UI text is the exception: it lives in
`values-xx/strings.xml`, one file per language.)

Commit messages and PR titles follow [Conventional Commits](https://www.conventionalcommits.org):

```text
<type>[(scope)][!]: <description>

[optional body]

[optional trailers]
```

- `type` is one of `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`,
  `chore`, `revert`. `!` marks a breaking change.
- The header is at most 72 characters, with a blank line before the body.
- Examples: `feat(appearance): add the Aurora background`, `fix(pin): keep the lockout after a
  reboot`, `chore(release): 1.2.0`, `ci: check commit messages`.
- Git's own `Merge …` and `Revert "…"` messages are accepted, and so are `fixup!`/`squash!`
  commits locally (squash them before the PR).

[`.github/scripts/conventions.py`](.github/scripts/conventions.py) checks all of this, with only
the Python 3 standard library. The English check is a heuristic tuned to catch Portuguese; if it
flags a line that is fine (a Portuguese name, say), add `lang-ignore` to that line.

**Locally**, the git hooks in [`.githooks/`](.githooks/) check each commit: `commit-msg` checks
the message and `pre-commit` checks the staged lines, both in well under a second. Git can't turn
on a repository's hooks by itself, so the first Gradle build of a clone does it (task
`installGitHooks`, run before every build): it sets `core.hooksPath` to `.githooks` when it isn't
set yet, leaves another value alone (with a warning), and does nothing in CI. To turn them on
without building:

```bash
git config core.hooksPath .githooks
```

The hooks need `python3`; without it they print a warning and let the commit through. They can be
skipped with `git commit --no-verify`, so CI checks everything again.

To run the checks by hand:

```bash
python3 .github/scripts/conventions.py lang --diff origin/develop
```

```bash
python3 .github/scripts/conventions.py commits origin/develop HEAD
```

`lang --all` checks every file, not only your changes. Code written before these rules still has
Portuguese comments, so it reports them; they are translated over time, and `--diff` only looks
at the lines you add.

**In CI**, the [Conventions workflow](.github/workflows/conventions.yml) runs on every PR into
`develop` or `main`, and again when the PR title or description is edited. It checks the title
and description, every commit of the PR, the lines the PR adds, that no section of the
[description template](.github/pull_request_template.md) is missing or empty (write "Nothing" when
it doesn't apply), and that a `feat` or `fix` adds to the app tests (see [Tests](#tests)). Release (`develop` → `main`)
and back-merge (`main` → `develop`) PRs only get the title and description checked, since their
commits and lines were checked in their own PRs. The workflow also runs on pushes to `main`, so
the `main` → `develop` PR opened by the release workflow (which triggers no workflows) gets a
**Conventions** check from its head commit, like it does for **Build**.

## Versions

Versions follow `MAJOR.MINOR.PATCH` (MINOR and PATCH go up to 99). In `app/build.gradle.kts`:

```kotlin
versionCode = 10100     // MAJOR*10000 + MINOR*100 + PATCH
versionName = "1.1.0"
```

Both must change together. [`.github/scripts/version.sh`](.github/scripts/version.sh) checks this
in CI, and you can run it locally too:

```bash
.github/scripts/version.sh
```

- **PATCH**: bug fixes, hotfixes.
- **MINOR**: new features that are compatible with existing settings.
- **MAJOR**: breaking changes, for example to settings or behaviour that users have to redo.

## Checks

The [CI workflow](.github/workflows/ci.yml) runs on every PR and on every push to `develop` and `main`:

- `./gradlew assembleDebug assembleRelease`, which also runs the fatal Lint rules (missing
  translations, hard-coded UI text, unused resources, performance issues, and the
  [project rules](#project-lint-rules)), the `checkHardcodedUiText` task and the
  [unused code check](#unused-code);
- `./gradlew :lint-checks:test`, the tests of the project lint rules;
- the [app tests](#tests), in two parallel jobs: **Tests (rules)** and **Tests (screens)**;
- the version check above;
- for PRs into `main`, a check that the PR comes from `develop` or `hotfix/*`, and a check that
  it bumps the version: `versionName` must be greater than the one on `main`, and its tag
  `vX.Y.Z` must not exist yet. A PR that forgets the bump can't be merged.

### Project lint rules

The [`lint-checks`](lint-checks) module adds five rules, fatal like the others:

| Rule | Fails when | Fix |
|---|---|---|
| `DirectClockRead` | The current time is read with `System.currentTimeMillis()`, `LocalDate.now()` (or any other `java.time` one) or `Date()` outside `Clock` | `Clock.now()`, `today()`, `time()` or `calendar()`, which the tests can set |
| `DirectIconLoad` | An app icon is read with `AppEntry.icon()` or `LauncherActivityInfo.getIcon/getBadgedIcon` outside `Icons`, `AppCache` and `IconPacks` | `Icons.get(ctx, apps)`: parallel, kept in memory and on disk |
| `SlowCallOnMainThread` | A function marked `@BackgroundThread` is called straight from a main-thread callback (`onCreate`, `onResume`, `onDraw`, `getView`, `onReceive`, a click, `post`...) | Call it from a background thread and bring the result back with `runOnUiThread` |
| `ScreenRecreate` | A screen calls `recreate()` outside `ThemedActivity`: closing and opening it again flickers | `reapplyTheme()`, and update the views that show the change; for the app font, open the screen again on top of itself (`AppearanceActivity.openAgain`) |
| `BlockedPermission` | The manifest declares a permission that makes Play Protect block the install outside the Play Store (accessibility service, notification listener, `READ_SMS`, `RECEIVE_SMS`) or banking apps refuse to open (accessibility, `SYSTEM_ALERT_WINDOW`, screen recording) | Find another way, such as usage access; if there is none, leave the feature out |

Mark with `@BackgroundThread` any new function that makes system calls, reads files or uses the
network without a cache. The rule only sees direct calls: a helper called from `onResume` that
calls the slow function isn't followed. The lint API version in `lint-checks/build.gradle.kts`
follows the Android Gradle Plugin (AGP X.Y.Z → lint (X+23).Y.Z): update both together.

### Unused code

Every build of the app fails on code that nothing uses:

- **Kotlin**: [detekt](https://detekt.dev) looks for unused imports, parameters and private
  functions, properties and classes, in the app, the lint rules and the tests. Only those rules
  are on ([`config/detekt/detekt.yml`](config/detekt/detekt.yml)). Run only it with
  `./gradlew :detekt`.
- **Resources**: the `UnusedResources` rule of Android Lint finds strings, colors, drawables and
  so on. Delete an unused string from every `values-xx/` folder.

Neither finds a public function that nothing calls: delete it when you remove its last use. The
weekly review below looks for them.

### Code upkeep

Every Monday the [Code upkeep workflow](.github/workflows/code-upkeep.yml) looks at `develop` for
repeated code and unused public functions, if any Kotlin code changed that week, and opens a draft PR
labeled `code-upkeep` with the fix of the one most worth fixing. jscpd and
[`upkeep.py`](.github/scripts/upkeep.py) list the candidates, and Claude decides and edits the code, without
a shell. The PR is only opened if the build, lint and all the tests pass; Claude gets one more try when they
don't, and after that the run fails.

- Review it like any other PR. **Ready for review** runs the CI, which GitHub doesn't do for PRs opened by a workflow.
- Close it without merging to never get that proposal again. There's no new PR while one is open.
- What is worth fixing, and what is accepted as it is, is in [`code-upkeep.md`](.github/prompts/code-upkeep.md).
- It needs the `CLAUDE_CODE_OAUTH_TOKEN` secret: run `claude setup-token` on your computer and save
  the result in *Settings → Secrets and variables → Actions*. Each run spends usage of that Claude plan.
- It also needs *Allow GitHub Actions to create and approve pull requests*, in *Settings → Actions → General*.
- To run it right away: *Actions → Code upkeep → Run workflow*.
- GitHub turns off scheduled workflows after 60 days without activity in the repository; turn it back
  on in the same place.

The separate [Conventions workflow](.github/workflows/conventions.yml) checks the language, the
commit messages (see [Language and commits](#language-and-commits)) and that the PR has [tests](#tests).

Run the same build and tests locally before opening a PR:

```bash
./gradlew :lint-checks:test :app:testDebugUnitTest assembleDebug assembleRelease
```

UI strings go in `app/src/main/res/values/strings.xml` **and** in every `values-xx/` folder. The
build fails if a language is missing a string (see the Translations section of the README).

## Tests

The app tests are in `app/src/test`, in two groups:

| Package | What it tests | Run only it |
|---|---|---|
| `rules` | What the app decides and saves, without opening screens: focus sessions and schedules, Do Not Disturb, usage time, looks, notifications | `./gradlew :app:testDebugUnitTest --tests '*.rules.*'` |
| `screens` | The screens, tapping them as the user does: what they show, open and save, and when they ask for the PIN | `./gradlew :app:testDebugUnitTest --tests '*.screens.*'` |

Both run on the computer, without a phone: [Robolectric](https://robolectric.org) simulates
Android (it downloads ~170 MB for each Android version the first time). The simulation isn't a
phone, so what depends on the real system (an alarm with the screen off, full lock, installing an
update, how a manufacturer changes Android) still has to be tried on one.

- A new test extends `AppTest`, which starts with a phone already set up and has the helpers to
  tap screens, answer the PIN and create lists. Prefer the `rules` group when no screen is needed:
  it's faster, and code that doesn't use Android at all needs no `AppTest` (see `FocusScheduleTest`).
- In the app, read the time from `Clock` (the `DirectClockRead` lint rule checks it; use
  `Clock.calendar()` for a calendar at the current time): the tests set it with `setTime` and
  `passTime`, instead of waiting.
- Find what to tap by its text or description from `strings.xml`, not by its position.
- To fix a bug, first write a test that fails because of it.
- Before opening the PR, break the rule you're testing on purpose and check that the test fails.

A `feat` or `fix` PR that changes the app's code without adding to `app/src/test` fails the
**Conventions** check. When no test makes sense (something only a real phone shows, say), explain
why in a line of the PR description:

```text
No tests: only visible on a real phone, checked on a Pixel 8
```

The check sees that there's a test, not that it's a good one: look at that in the review.

## Signing

The release APK is signed only when these environment variables are set (see
`signingConfigs` in `app/build.gradle.kts`):

| Variable | Value |
|---|---|
| `SIGNING_STORE_FILE` | Path to the `.jks` keystore |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |

Without them, `assembleRelease` builds an unsigned APK, which is what CI does for PRs. The keystore
is never committed (`release-key/`, `*.jks` and `*.keystore` are in `.gitignore`). Keep a backup:
if it's lost, no new release can update an installed copy of the app.

The debug APK on each release is signed with the CI runner's temporary debug key, so its
signature can change from one release to the next. Updating one debug build to a newer one
may need an uninstall first. The release APK always has the same signature.

## One-time setup

Done by a repository admin.

**1. Secrets** (Settings → Secrets and variables → Actions), from the machine that has the key:

```bash
base64 -w0 release-key/modo-simples-release.jks | gh secret set SIGNING_KEYSTORE_BASE64
```

```bash
gh secret set SIGNING_STORE_PASSWORD
```

```bash
gh secret set SIGNING_KEY_ALIAS
```

```bash
gh secret set SIGNING_KEY_PASSWORD
```

Each `gh secret set` without a value asks for it, so the password doesn't end up in the shell
history.

**2. Actions permission**: Settings → Actions → General → Workflow permissions → enable *Allow
GitHub Actions to create and approve pull requests*. This lets the release workflow open the
`main` → `develop` PR.

**3. Branch protection** for `main` and `develop` (Settings → Branches or Rules): require a pull
request before merging, and require the **Build**, **Tests (rules)**, **Tests (screens)** and
**Conventions** status checks to pass.

**4. Default branch**: `develop`, so new PRs target it by default.

**5. Delete merged branches**: Settings → General → Pull Requests → enable *Automatically delete
head branches*.

**6. Squash commit message**: Settings → General → Pull Requests → *Allow squash merging* →
default message *Pull request title and description*, so the squash commit is the checked PR
title.
