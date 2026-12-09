# Contributing

Thanks for helping Synctra. This project is an offline Android app, so keep changes small and testable on the JVM where possible.

## Commit messages

A commit message describes the change and nothing else.

- Use a short summary line, then the body only when it adds context. Follow the existing style: `fix(parser): keep webvtt dialogue when cues have no blank separators`, `docs(readme): rewrite for clarity`.
- **Do not add a `Co-Authored-By` footer.** The repository owner does not want bot or co-author accounts listed as contributors.
- **Do not add any AI attribution.** This includes `Generated with ...` footers, tool names, and "written by" lines.
- Never add these footers when an assistant or automation creates a commit in this repository.

## Pull requests

- Run the CI command before you open a pull request: `./gradlew :app:testDebugUnitTest :app:compileReleaseKotlin :app:lintRelease`.
- Add a unit test when you change pure Kotlin logic. The analysis pipeline runs on the JVM without an emulator.
- Keep code comments in English. User-facing strings live in `AppStrings.kt` and need both Indonesian and English text.

## Bug reports

Include the diagnostics text from the app: run an analysis, then tap **Diagnostics** on the result card. It contains the codec, decoder, per-window offset, confidence, and decode packet counters.

## History

Do not rewrite pushed history and do not force push. Fix a bad commit message with a new commit.
