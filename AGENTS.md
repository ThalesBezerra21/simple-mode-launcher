# Agents

Follow [CONTRIBUTING.md](CONTRIBUTING.md) for branches, versions, releases and checks. In short:

- Open PRs into `develop`. Only `develop` (release) and `hotfix/*` (emergency) go into `main`.
- Every merge into `main` publishes a release, so bump `versionName` and `versionCode`
  in `app/build.gradle.kts` in the release or hotfix PR (CI fails a PR into `main` without it).
- Bumping the version needs `release-notes/X.Y.Z.md` in the same PR: `## What's new` in English
  (the GitHub release text) and `## In-app summary` with one `### xx` block per app language
  (template in `release-notes/README.md`). The build checks it.
- Run `./gradlew :lint-checks:test :app:testDebugUnitTest assembleDebug assembleRelease` before opening a PR.
  New behaviour needs a test in `app/src/test` (`rules` without screens, `screens` with them; see
  *Tests* in CONTRIBUTING.md): CI fails a `feat` or `fix` PR without one, unless its description has
  a line `No tests: <reason>`. Don't use that line only to get past the check.
- Fill in `.github/pull_request_template.md` as the PR description (CI fails if a section is
  missing or empty). Only check its box, or say that
  something was tried on a phone, if it was really done.
- To fix a bug, first write a test that fails because of it. Before opening the PR, break each new
  rule on purpose and check that its test fails, then undo it.
- The app reads the time from `Clock` (lint checks it). New UI strings need a
  translation in every `values-xx/strings.xml`.
- Write comments, function/class names, docs, commit messages and PR titles/descriptions in
  English. Commit messages and PR titles follow Conventional Commits (`feat(scope): …`, `fix: …`).
  Check with `python3 .github/scripts/conventions.py lang --diff origin/develop` (see
  *Language and commits* in CONTRIBUTING.md); the Conventions workflow fails the PR otherwise.
  The git hooks in `.githooks/` run the same checks on each commit (the Gradle build turns them on).
- Never commit the keystore (`release-key/`) or APKs.
