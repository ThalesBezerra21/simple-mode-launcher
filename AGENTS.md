# Agents

Follow [CONTRIBUTING.md](CONTRIBUTING.md) for branches, versions, releases and checks. In short:

- Open PRs into `develop`. Only `develop` (release) and `hotfix/*` (emergency) go into `main`.
- Every merge into `main` publishes a release, so bump `versionName` and `versionCode`
  in `app/build.gradle.kts` in the release or hotfix PR (CI fails a PR into `main` without it).
- Every PR into `main` needs release notes in its description (`## O que mudou` and
  `## Resumo no app`; template in `.github/PULL_REQUEST_TEMPLATE/release.md`).
- Run `./gradlew assembleDebug assembleRelease` before opening a PR. New UI strings need a
  translation in every `values-xx/strings.xml`.
- Never commit the keystore (`release-key/`) or APKs.
