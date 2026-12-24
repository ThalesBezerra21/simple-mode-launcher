# Release notes

One file per version: `X.Y.Z.md`, named after `versionName` in `app/build.gradle.kts`. Whoever
bumps the version writes the file in the same PR. The build (`./gradlew assembleDebug`, task
`checkReleaseNotes`) fails if the file for the current version is missing or doesn't follow the
format. See *Release notes* in [CONTRIBUTING](../CONTRIBUTING.md).

Copy this template:

```markdown
## What's new

<!-- In English. Didactic explanation for someone who didn't follow development: what changed,
     why, and what people will notice ("before… now…"). Delete the subsections you don't use.
     This is the text of the GitHub release. -->

### New features

- 

### Fixes

- 

### Other changes

- 

## In-app summary

<!-- Short, plain sentences, no technical terms: shown in the app when someone taps "New version
     available". One block per app language (the build lists any that are missing). Not part of
     the GitHub release text: it's published as the in-app-summary.json release asset. -->

### en

- 

### de

- 

### es

- 

### fr

- 

### hi

- 

### id

- 

### it

- 

### ja

- 

### pt

- 

### ru

- 

### zh-CN

- 
```

- **What's new** (English) is the GitHub release text, followed by the list of PRs that GitHub
  generates.
- **In-app summary** has one `### xx` block per language the app has (one per
  `app/src/main/res/values-xx/` folder; `values` is `en`, `values-in` is `id`, `values-zh-rCN` is
  `zh-CN`), up to 700 characters each. The app shows the device's language, else English.
- HTML comments (`<!-- -->`) are ignored.
