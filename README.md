# Synctra

<p align="left">
  <img src="assets/logo.svg" width="72" height="72" alt="Synctra logo" />
</p>

An Android app that measures the timing offset between a video file and an external subtitle file, so you can type the correct delay into your player instead of guessing it.

The app runs fully offline. It has no network permission, no account, no telemetry, and reads files only through the system document picker.

<p align="left">
  <a href="https://github.com/ridhozahrann/Synctra/actions/workflows/ci.yml"><img src="https://github.com/ridhozahrann/Synctra/actions/workflows/ci.yml/badge.svg" alt="CI status" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue.svg" alt="License: GPL-3.0" /></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-green.svg" alt="Minimum Android 7.0 (API 24)" />
</p>

## The problem

External subtitles rarely match a specific release. A delay of 2.4 seconds is common, and a wrong guess means re-opening the player, nudging the value, and checking again. Synctra samples the movie's audio, matches spoken dialogue against the subtitle timeline, and reports the offset in seconds and milliseconds.

## What it does

- Parses `.srt`, `.ass`/`.ssa`, and `.vtt`, with automatic charset detection and a manual encoding override.
- Detects the offset by comparing subtitle dialogue density with speech activity in the audio track.
- Samples several checkpoints across the movie and warns when they disagree, which points to drift or a different release cut.
- Lets you pick which audio track to analyze when a file has more than one.
- Plays a short audio clip at the matched position so you can hear the result before trusting it.
- Writes a shifted `.srt` file, after listing website ads, translator credits, and SDH lines so you can keep or drop each one.
- Re-checks the written file against the sampled audio, and produces a plain-text diagnostics report for bug reports.

## Offset sign convention

```
offset = audio_time - subtitle_time
```

- **Positive (`+2.40 s`)**: subtitles appear too early. Add `+2.40 s` delay in your player.
- **Negative (`-1.35 s`)**: subtitles appear too late. Set `-1.35 s` in your player.

## Install

Download the latest APK from [Releases](https://github.com/ridhozahrann/Synctra/releases/latest). Releases are signed with the same key, so newer versions update in place.

Use the `arm64-v8a` build for modern 64-bit devices; the `universal` build works on every supported architecture. APK sizes are listed on each release.

## How it works

1. **Subtitle cleanup.** The parser strips styling, ASS vector drawings, WebVTT `NOTE` blocks, and flags ad or credit lines. Only dialogue cues take part in matching.
2. **Audio sampling.** The extractor reads only the selected audio track and skips video frames entirely. For a feature-length file it seeks to three 90-second windows near 20%, 50%, and 75% of the duration, and adds up to two more windows when the first results do not agree.
3. **Correlation.** Frames are classified as speech or silence with a 300–3400 Hz band-pass filter on 20 ms frames, with center-channel weighting for 5.1 and 7.1 tracks. The subtitle cue pattern is then cross-correlated against that envelope over ±60 seconds, expanding to ±120 seconds when no cluster of windows agrees.
4. **Aggregation.** Windows are combined by confidence-weighted voting. Drift is estimated from the spread of the per-window offsets, and the result carries a confidence level instead of a single bare number.

## Supported formats

| Kind | Support |
|---|---|
| Containers | `.mp4`, `.mkv`, `.avi`, `.webm`, `.mov`, `.ts` (Media3 extractors) |
| Audio (platform) | AAC, MP3, Opus, Vorbis, FLAC, LPCM (8/16/24/32-bit LE/BE, 32-bit float) via `MediaCodec` |
| Audio (software fallback) | AC-3, E-AC-3, DTS, TrueHD, ALAC via the FFmpeg decoder |
| Subtitles | `.srt`, `.ass`, `.ssa`, `.vtt` |
| Languages | English and Indonesian, following the system locale |

## Build from source

Requirements: JDK 21 and the Android SDK with API 35.

```bash
# Unit tests (JVM only, no device required)
./gradlew :app:testDebugUnitTest

# Debug APK
./gradlew :app:assembleDebug

# Minified release APK
./gradlew :app:assembleRelease

# Per-ABI splits plus a universal APK
./gradlew :app:assembleRelease -PabiSplits=true
```

CI runs on every push and pull request:

```bash
./gradlew :app:testDebugUnitTest :app:compileReleaseKotlin :app:lintRelease
```

Note that the build needs JDK 21. Newer JDKs are not supported by the Gradle version pinned in this repository.

### Release signing

The release workflow signs APKs from repository secrets, so updates install over older versions:

| Secret | Contents |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | Base64-encoded `.jks` keystore |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias |
| `KEY_PASSWORD` | Key password |

A push of a `v*` tag builds and publishes the release. Without these secrets the workflow still builds an unsigned APK.

## Project layout

```
app/src/main/java/com/synctra/app/
├── data/          # Document reader, audio extractor and decoder, preview player
├── domain/        # Subtitle parsing and cleaning, sync analysis, SRT export
└── ui/            # Compose screens, components, strings (ID/EN)
app/src/test/      # JVM unit tests for the domain layer
```

The analysis pipeline is plain Kotlin, so it is tested on the JVM without an emulator. Only file access and audio decoding depend on the Android framework.

## Contributing

Bug reports are most useful with the diagnostics text from the app: run an analysis, then tap **Diagnostics** on the result card and paste the output into the issue template. It contains codec, decoder, per-window offset, confidence, and decode packet counters, without file names being required.

Keep changes small and covered by a unit test where the logic is pure Kotlin. Run the CI command above before opening a pull request. See [CONTRIBUTING.md](CONTRIBUTING.md) for the commit message rules: no `Co-Authored-By` footer and no AI attribution.

## License

[GNU General Public License v3.0](LICENSE).

Synctra bundles [`org.jellyfin.media3:media3-ffmpeg-decoder`](https://github.com/jellyfin/jellyfin-androidx-media) for software audio decoding, which is also licensed under GPL-3.0.
