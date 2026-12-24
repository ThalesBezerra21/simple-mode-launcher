# Agents

Follow [CONTRIBUTING.md](CONTRIBUTING.md) for branches, versions, releases and checks. In short:

- Open PRs into `develop`. Only `develop` (release) and `hotfix/*` (emergency) go into `main`.
- Every merge into `main` publishes a release, so bump `versionName` and `versionCode`
  in `app/build.gradle.kts` in the release or hotfix PR (CI fails a PR into `main` without it).
- Bumping the version needs `release-notes/X.Y.Z.md` in the same PR: `## What's new` in English
  (the GitHub release text) and `## In-app summary` with one `### xx` block per app language
  (template in `release-notes/README.md`). The build checks it.
- Run `./gradlew assembleDebug assembleRelease` before opening a PR. New UI strings need a
  translation in every `values-xx/strings.xml`.
- Never commit the keystore (`release-key/`) or APKs.
