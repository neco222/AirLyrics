# Contributing

[English](CONTRIBUTING.md) · [简体中文](CONTRIBUTING.zh-CN.md)

DynamicLyrics is an independent project based on [AirLyrics](https://github.com/AirLyrics/AirLyrics) by AndSi-327 and contributors. Please report problems with this build in the DynamicLyrics repository.

## Share feedback

Bug reports and suggestions are welcome on [GitHub Issues](https://github.com/neco222/DynamicLyrics/issues).
If an issue already covers your case, you can add any new details there.

- When reporting a bug or compatibility issue, include your DynamicLyrics version, device model, Android
  version, steps to reproduce, and the expected and actual behavior. Add the music app, lyrics source,
  a screenshot, or a short recording when relevant.
- For Bluetooth lyrics, list the receiver model, the number of connected audio outputs, and what
  appeared in the title, artist and artwork fields. Redact personal details, addresses and credentials.
- When suggesting an improvement, describe your use case and what you want to achieve.
- When reporting a translation or documentation problem, include the language, the screen or document,
  and the text that needs correction.

## Localization contributors

Thanks to the original AirLyrics localization contributors. DynamicLyrics carries their work forward.

| Language | Contributor |
| --- | --- |
| Traditional Chinese (Taiwan, `zh-TW`) | [bingxyz](https://github.com/bingxyz) |
| Spanish (`es`) | [NokiaXP](https://github.com/NokiaXP) |

## Build from source

Install JDK 17, Android SDK Platform 37, Android NDK `26.3.11579264`, and stable Rust with
`rustup`. Configure the SDK and NDK paths in your environment. Use the following from a shell
with Git and Cargo available.

```bash
git clone https://github.com/neco222/DynamicLyrics.git
cd DynamicLyrics
rustup target add aarch64-linux-android
cargo install cargo-ndk --locked
./gradlew :app:assembleDebug
```

Gradle builds the `dynamiclyrics_lyrics` Rust library for ARM64 and writes the APK to
`app/build/outputs/apk/debug/`. For an x86_64 emulator, add the `x86_64-linux-android`
Rust target and pass `-Pdynamiclyrics.buildX86_64=true`. Use `gradlew.bat` on Windows.
The [distributed APK](https://github.com/neco222/DynamicLyrics/releases) targets ARM64.

<a name="before-submitting-a-pr"></a>

## Maintenance checks

Before submitting a PR, review the entire diff yourself and verify that the changes work as intended.
This includes any AI-generated code. See Simon Willison's [Anti-patterns](https://simonwillison.net/guides/agentic-engineering-patterns/anti-patterns/).

Android lint uses the project script.

```bash
bash scripts/check_android_lint.sh
```

Use JDK 17 for the Gradle checks.

```bash
./gradlew :app:testDebugUnitTest -Pdynamiclyrics.skipRustBuild=true
./scripts/check_localization.sh
./scripts/check_architecture_boundaries.sh
```

Use this shortcut only if a matching Rust JNI library has already been built. A fresh checkout needs the full build above.

```bash
./gradlew :app:assembleDebug -Pdynamiclyrics.skipRustBuild=true
```

The Rust lyrics core has its own formatting, lint, and test checks.

```bash
cd lyrics-core
cargo fmt --check
cargo clippy --all-targets -- -D warnings
cargo test
```

For verification involving lyrics parsing, storage, imports, permissions, or SAF behavior, use the
`--fast` device suite. Use a test device whose DynamicLyrics installation and data can be replaced.
[Instrumentation test suites](instrumentation-tests.md)
