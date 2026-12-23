# Project Architecture

[English](ARCHITECTURE.md) · [简体中文](ARCHITECTURE.zh-CN.md)

The Kotlin app (`jp.neco222.dynamiclyrics`) uses JNI to call the [Rust core](../lyrics-core/) (`dynamiclyrics_lyrics`) for lyrics lookup, parsing, and matching.

For Android build and verification commands, see the [contributor guide](CONTRIBUTING.md#before-submitting-a-pr).

## Android responsibilities

| Package | Responsibility |
| --- | --- |
| `app` | Dependency wiring, lifecycle, ViewModels and user operations |
| `ui` | Pages, components and UI-facing interfaces |
| `media` | Media sessions, player selection and playback state |
| `lyrics` | Lyrics lookup, import, parsing and storage |
| `floating` | Foreground service, overlay controls and rendering |
| `settings` / `displayscope` | Persistent settings / app-based visibility rules |
| `core` / `design` / `feedback` / `i18n` | Shared models, design tokens, feedback contracts and localization |

## Runtime flow

```text
Music app → media → Main UI / FloatingLyricsService
                      → LyricsRepository → Local storage / JNI → Rust providers
                      → FloatingLyricsRenderer → Overlay
                      → BluetoothLyricsRelay → BluetoothLyricsSession → Android media metadata
```

The main UI handles user actions. The floating service follows the selected player. DynamicLyrics drops
stale media snapshots and lookup results, and gives an active manual search priority over automatic
lookups.

After an import, edit, or deletion, `LyricsChangedBroadcast` tells the UI and floating service to
refresh. Dedicated broadcast and command objects define the actions and extras used across components.

### Bluetooth lyrics

The floating service owns `BluetoothLyricsRelay`. It follows local playback in the official Apple Music
app and uses the renderer’s current timed line, including the effective offset, from any active lyrics
source. The relay checks that exactly one selected A2DP device is connected and playing, rejects
competing local players, and verifies the route of a silent `AudioTrack` before activating its media
session. Android decides which session appears on each display. Apple Music continues to play the audio.

`BluetoothArtworkLoader` uses the current player's bitmap or a readable local URI, with the display
icon as a fallback. It creates an in-memory thumbnail of at most 200 pixels on the longer side.
If the URI fails and no usable icon is available, it retries the URI once after one second. A song
or output change clears the thumbnail and cancels pending work.

### App updates

The updater in `app/update/` checks stable [DynamicLyrics releases](https://github.com/neco222/DynamicLyrics/releases) tagged `v<version>`. It verifies the matching `DynamicLyrics-v<version>-arm64-v8a.apk` before passing it to Android’s installer. The About screen uses `AppUpdateUi`.

## Package boundaries

`scripts/architecture/policy.json` defines the allowed dependencies in this generated table:

<!-- architecture-policy:start -->
```text
core         -> (none)
design       -> core.model
displayscope -> (none)
feedback     -> (none)
settings     -> core.model, core.prefs, core.color
lyrics       -> core, apple
i18n         -> core.model, core.prefs
i18n.lyrics  -> lyrics.LyricsLookupErrorType, lyrics.LyricsLookupException, lyrics.storage.LyricsStorage
media        -> core.model, core.prefs, i18n.LocalizedServiceContext
ui           -> core.model, core.color, core.text, design, feedback.AirFeedback, i18n, apple
floating     -> core, design, displayscope, feedback, i18n, i18n.lyrics, lyrics, media, settings
discord      -> (none)
app          -> discord, core, design, displayscope, feedback, i18n, i18n.lyrics, lyrics, media, settings, floating, ui, apple
apple        -> (none)
```
<!-- architecture-policy:end -->

The app layer connects features through interfaces defined for the UI.

With JDK 17 and Python 3.10+, run `./scripts/check_architecture_boundaries.sh` to check source, JVM
dependencies, and policy. Use `--source-only` to check source. When you add a package or allow a
dependency, record the reason in the policy and run the script with `--update-docs` to regenerate
both tables. Review reflection, native code, and external library internals separately.

## State and storage

- `MainActivity` creates `MainGraph` to wire dependencies and handle UI effects. `MainViewModel` owns
  UI state, and `SavedStateHandle` preserves operations that can be restored.
- `LyricsStorage` manages lyrics and indexes in app storage or a directory selected through SAF. It
  serializes writes, updates word timing and generated plain LRC together, and attempts rollback if
  a write fails.
- DynamicLyrics stores the overlay setting separately from current visibility. A pause, locked screen,
  or display scope rule can hide an enabled overlay.
- `settings/store/` reads and writes settings. Android string resources supply UI text, and
  `assets/` holds longer help text and changelogs.

## Lyrics source limits and matching

### Spicy Lyrics

Spicy Lyrics is opt-in and supports line-timed, word-by-word, and plain text lyrics. DynamicLyrics
keeps the lyrics and edits in app storage for up to 30 days after acquisition and excludes them from
export, file sharing, and backup. DynamicLyrics displays source and contributor credits. The service rate-limits requests. [Spicy API terms](https://developers.spicylyrics.org/terms)

To enable Spicy Lyrics in a build, set `dynamiclyrics.spicy.clientKey` in an untracked `local.properties`
or user Gradle properties file, or set `DYNAMICLYRICS_SPICY_CLIENT_KEY`. The build accepts a publishable
`sl_pk_` key with client access enabled. Keep real keys out of the repository.

### Manual word-by-word search

NetEase Cloud Music, Kugou, and QQ Music offer a paginated catalogue for manual word-by-word search.
DynamicLyrics writes the selection only when the user applies it. [Catalogue protocol](../lyrics-core/MANUAL_WORD_LYRICS.md)

### Lyrics matching

Manual imports take priority over cached and online lyrics. Provider priority, scoring and timed and untimed fallbacks are defined in the [matching reference](lyrics-matching.md).
