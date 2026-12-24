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
2. Open a PR into `develop`. CI must pass (see [Checks](#checks)).
3. Merge it. Squash merge is fine for feature branches.

### Releasing

1. Open a PR **from `develop` into `main`**.
2. In that PR, bump the version in `app/build.gradle.kts` (see [Versions](#versions)). Bump it in
   `develop` first and then open the PR.
3. Merge with a **merge commit** (not squash), so `main` and `develop` keep the same history.
4. The [Release workflow](.github/workflows/release.yml) then:
   - creates the tag `vX.Y.Z` from `versionName`, and fails if that tag already exists (you forgot
     to bump the version);
   - builds the release APK signed with the release key, and the debug APK;
   - publishes a GitHub Release `Simple Mode X.Y.Z` with `modo-simples-X.Y.Z.apk` and
     `modo-simples-X.Y.Z-debug.apk`, plus notes generated from the merged PRs. Edit the notes on
     the release page afterwards if you want to.

### Hotfix (emergency)

1. Branch off `main`: `git switch main && git pull && git switch -c hotfix/what-broke`.
2. Fix it and bump the **PATCH** version (e.g. 1.0.0 → 1.0.1).
3. Open a PR into `main`, then merge it with a merge commit. A release is published as above.
4. The release workflow opens a **`main` → `develop` PR** so the fix also lands in `develop`. Merge
   it with a merge commit. If the PR can't be opened automatically (see [Setup](#one-time-setup)),
   open it yourself. Don't skip this step, or the next release from `develop` will undo the fix.
   (After a normal release from `develop` there's nothing to bring back, so no PR is opened.)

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
  translations, hard-coded UI text, performance issues) and the `checkHardcodedUiText` task;
- the version check above;
- for PRs into `main`, a check that the PR comes from `develop` or `hotfix/*`, and a check that
  it bumps the version: `versionName` must be greater than the one on `main`, and its tag
  `vX.Y.Z` must not exist yet. A PR that forgets the bump can't be merged.

Run the same build locally before opening a PR:

```bash
./gradlew assembleDebug assembleRelease
```

UI strings go in `app/src/main/res/values/strings.xml` **and** in every `values-xx/` folder. The
build fails if a language is missing a string (see the Translations section of the README).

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
request before merging, and require the **Build** status check to pass.

**4. Default branch**: `develop`, so new PRs target it by default.

**5. Delete merged branches**: Settings → General → Pull Requests → enable *Automatically delete
head branches*.
