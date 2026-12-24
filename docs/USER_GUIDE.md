# User Guide

[日本語のクイックガイド](../README.md) · [English](USER_GUIDE.md) · [简体中文](USER_GUIDE.zh-CN.md)

## Table of contents

1. [First launch](#first-launch)
2. [Automatic player detection](#automatic-player-detection)
3. [Floating lyrics](#use-floating-lyrics)
4. [Bluetooth lyrics for Apple Music](#bluetooth-lyrics-for-apple-music)
5. [Discord activity](#discord-activity)
6. [Lyrics and local files](#lyrics-and-local-files)
7. [App updates](#app-updates)
8. [Troubleshooting](#troubleshooting)

## First launch

Install the ARM64 APK from [DynamicLyrics releases](https://github.com/neco222/DynamicLyrics/releases)
on Android 8.0 or later. The package ID is `jp.neco222.dynamiclyrics`. Settings and saved lyrics
are separate from those of other apps. To switch to Japanese, choose **Settings > System > Language > 日本語**.

1. In **Settings > System**, grant **Notification access** so DynamicLyrics can read playback information.
2. Play music in your usual app. Open **Media** to see the cover, playback position and synced lyrics, including the previous and next lines when available.
3. To show lyrics over other apps, grant **Overlay** in **Settings > System**. Bluetooth and Discord work without this permission.

On a fresh install, player detection, the floating window and Bluetooth lyrics are on. Discord sharing
is off. **The default Bluetooth filter allows all audio devices.** To limit who can see your lyrics,
choose [Allowlist](#bluetooth-lyrics-for-apple-music) before granting **Nearby devices** access.
Then check only the devices you want to use.

## Automatic player detection

**Media > Enable system** controls automatic player detection. DynamicLyrics follows the app that
is playing music and switches when playback moves to another app. There is no manual player picker.
If you see the wrong song, pause the other players and resume the one you want to use.

Turn **Enable system** off to stop detection, lyric sync, Bluetooth lyrics and Discord sharing together.
Your individual settings are kept for the next time you turn the system on. Hiding the floating window
alone leaves the other features running.

## Use floating lyrics

The window starts at the top left with left-aligned text, 3 dp of padding on each side and no vertical
padding. Open **Floating** to change its appearance. Use **Hide** or **Show** to control the window.

- When **Click-through** is on, tap **Adjustment mode** in the DynamicLyrics notification to drag or
  interact with the window.
- Turn on **Auto-hide > When playback is paused** to hide the window on pause. The window reappears
  when you resume playback. There may be a short delay.
- On Android 10 or later, open **Display scope** to show lyrics only over selected apps. If prompted,
  tap **Grant usage access**. Tap **Choose apps**, select the apps, and tap **Enable**. Apps in split
  screen, freeform windows, and picture-in-picture count as visible.
- Use **Lyrics offset** to adjust timing for the current song or player. The source file is unchanged.
- Set **Window layout > Rotation angle** to tilt the window. Drag a slider to preview the change
  or tap its value to enter a number.
- Tap **Preset > New** to save the current style. Touch and hold a custom preset to delete it.
- In **Content**, choose one of the two **Both** layouts to put the translation above or below the original.
- In **Word-by-word lyrics**, choose a style or turn on **Hide unsung words**.
- Under **Interlude animation**, set **Lyrics gap** to show dots between lines that are far enough apart.
- In **Highlight effects**, adjust the highlight color and the strength and spread of the glow.
- In **Font**, import, preview, and manage custom fonts, including TTC collections.
- On supported devices, use **Blur amount** to adjust the window's background blur.

## Bluetooth lyrics for Apple Music

Bluetooth lyrics work only with local playback in the official Apple Music app on your phone.

1. Pair your receiver with the phone. Find **Show lyrics on Bluetooth** in **Settings > System** or **Floating**.
   On Android 12 or later, allow **Nearby devices** so DynamicLyrics can check the connected audio devices.
2. Choose **Blocklist** to exclude checked devices. The list starts empty, so all devices are allowed.
   Choose **Allowlist** to allow only checked devices. An empty allowlist blocks everyone.
3. Play a song in Apple Music and use your Bluetooth receiver for media audio.
   Check the lyrics in **Media**. The floating window can stay hidden.

**One disallowed A2DP device stops lyrics for every connected device.** Disconnect that device or
change the filter. The two lists retain their selections independently. Android distributes media
information system-wide, so DynamicLyrics cannot send different titles to different receivers.

Any timed lyrics used by DynamicLyrics work here. See [Online lyrics sources](#online-lyrics-sources)
to get lyrics from Apple Music itself. Playback stays in the official player.

| Receiver field | What DynamicLyrics sends |
| --- | --- |
| Title | One timed line. When both languages are visible, the original takes priority. |
| Artist | Song title and artist separated by `・`. |
| Cover | A thumbnail when the player supplies readable local artwork. |

The title is empty before the first timestamp, on a timed blank line, or when no synced lyrics are
available. Long gaps alone do not clear a line. Pausing holds the line while the same route remains
active, and seeking updates it. To stop sharing, turn off Bluetooth lyrics or **Enable system**.

Android chooses which media session to show. The lock screen, a watch or another app with notification
access may also receive the lyrics. Receivers can cache titles, substitute text for blank lines, or
omit cover art. **This feature has not been verified in a Tesla vehicle.**

If the title does not update, check **Enable system**, notification access, the device filter and media
audio output. Try one receiver with other players paused and separate app audio routing turned off.
DynamicLyrics stops publishing when it cannot verify the audio route or playback is remote.

## Discord activity

Sharing is **off by default** and works independently of the floating window. The app uses
[LRCHub](https://lrchub.coreone.work) for this integration. It does not need a Discord password.

1. Open **Settings > Discord > Open my LRCHub page**. On [your LRCHub page](https://lrchub.coreone.work/mypage),
   choose **Discordに連携する** and grant the additional authorization. You can edit the display
   template there. Enable activity sharing in Discord as well.
2. Enter your LRCHub recovery spell (**復活の呪文**) and tap **Save**. The app encrypts it locally
   and checks the connection with LRCHub. Saving leaves sharing off. Use **Check connection** to
   check again after granting authorization.
3. Read the sharing notice and turn on **Share on Discord**. If **Media > Enable system** is off,
   sharing waits until you turn the system on. **Sent** means LRCHub accepted an update. **Discord
   activity updated** means LRCHub confirmed the update. Changes can take four seconds or more to appear.
4. Turn sharing off before saving a different spell or tapping **Delete**. Confirm deletion to remove
   the credential from this device. Manage the Discord authorization separately on LRCHub.

While sharing, DynamicLyrics sends the title, artist, album, playback state, duration, position and the
current lyric line to LRCHub. Each update identifies the sender as `DynamicLyrics` in the `source_app` field.
Lyrics marked as non-exportable are omitted. Readable player artwork is uploaded
as a thumbnail. **Anyone with its public URL can view it for 24 hours** unless it is deleted sooner.

If playback is already paused when sharing starts, DynamicLyrics waits until you press play before
sending song information. During playback, the app sends changes by `POST` and refreshes the data
about every 30 seconds.

**Pausing playback** keeps updates running for up to 3 minutes. Changing tracks or seeking while
paused does not reset the timer. When the timer expires, the app stops updating without sending
`DELETE`. Sharing resumes automatically when you play music again.

The activity may remain visible for up to about 3 minutes after the last update LRCHub accepted.
If updates stop or the connection drops, LRCHub stops advancing the position after 90 seconds and
discards playback data after 180 seconds, both measured from that last update. Connection checks
(`GET`) do not extend those deadlines. The artwork URL has its own expiry.

**Stopping playback**, turning off Discord sharing or turning off **Enable system** sends a `DELETE`
request to clear the activity and uploaded artwork. See the [privacy policy](../PRIVACY.md) for details.

## Lyrics and local files

Manage lyrics in **Settings > Lyrics**. DynamicLyrics checks imported lyrics first, then the local
cache. If automatic search is on, it checks online sources next.

### Import and store lyrics

In **Settings > Lyrics > Current song lyrics**, tap **Import lyrics for current song**. Choose the
lyric type, then select the file.

Import LRC or TTML files for timed lyrics, including word-by-word lyrics. You can import TXT files
to save, read, and edit plain text lyrics in the app. The floating window requires timed lyrics.
For examples, see [Lyrics Format](LYRICS_FORMAT.md).

Uninstalling DynamicLyrics deletes its default lyrics folder. To change folders, tap
**Local lyrics folder > Choose lyrics save folder**. If you already have saved lyrics, choose an
empty folder. DynamicLyrics copies the lyrics and keeps your song matches. The originals stay in the
previous folder.

### Edit saved lyrics

Open a saved lyric. Use **Edit all** to edit the full text of a synced lyric, or **Timeline** to
edit it line by line. Word-by-word lyrics support line and word timing, translations, and background
vocals.

In **Full line**, put a `<mm:ss.SSS>` timestamp before each word and an end timestamp after the
last word. Tap **Update words**, then save.

### Manage saved lyrics in batches

In **Settings > Lyrics**, open **Recent local lyrics > View all**. In **Saved lyrics**, touch and
hold a song, then drag across other songs to select them. You can also tap **Select multiple**.

- Tap **Export** to save a ZIP with LRC files for timed lyrics and TXT files for plain text lyrics.
  Export skips Spicy Lyrics entries and files DynamicLyrics cannot read.
- Extract the ZIP before editing the files. Keep the LRC matching tags intact. DynamicLyrics
  writes `dynamiclyrics-key` and also recognizes matching tags in older exports.
- Tap **Import and replace**, review the matches, and confirm to replace the saved lyrics and their types.
- Tap **Delete** to remove the selected lyrics, including line-timed, word-by-word, and plain text
  lyrics.

DynamicLyrics matches each imported file to a selected song.

1. DynamicLyrics checks the `dynamiclyrics-key` tag first, then the legacy matching tag.
2. If you select one song and import one file without either tag, the file matches that song.
3. For other files, DynamicLyrics uses the LRC title and artist tags. If a file has no title tag, use a
   filename such as `Title - Artist.lrc` or `Title - Artist.txt`.

DynamicLyrics skips unmatched and ambiguous files. If multiple files match the same song, it skips
those files too.

### Online lyrics sources

In **Settings > Lyrics**, choose which sources DynamicLyrics searches automatically and in what order.
DynamicLyrics prefers synced lyrics. For some sources, it broadens the search if the first match has
no timing. LRCLIB and Spicy Lyrics may return plain text. If the result is for the wrong version of the
song, check the artist and track length, then try adjusting your search.

To get lyrics from Apple Music, use an active subscription and sign in under **Settings > Lyrics >
Apple Music account**. Select Apple Music as a source for automatic or manual search. Other sources
and local files work without signing in to Apple Music in DynamicLyrics. Word timing and translations depend on the song and the
account's storefront. You can sign out from the same settings page.

### Manual lyrics search

1. In **Settings > Lyrics > Current song lyrics**, tap **Search lyrics**.
2. Edit the title or artist. To edit the album, open **More conditions**. Use the reset icon beside
   an edited field to restore its original value.
3. Choose the sources and search. Swipe between sources and open a result to preview it. Use the
   copy buttons to copy the lyrics or translation.
4. Tap **Apply to current song** to use the result for the song shown at the top of the screen.
   If asked to replace existing lyrics, review the prompt before tapping **Apply lyrics**.

On the NetEase source page, tap **Try word-synced search** to search NetEase Cloud Music, Kugou,
and QQ Music. Choose a recording, then a lyric version to preview and apply. Album and duration are
optional. Enter the duration as `min:sec`. Tap **Try to fetch more results** to load more recordings.

Unison, LRCLIB, Musixmatch, Spicy Lyrics, and Apple Music can return word-by-word lyrics when
available. On the Spicy source page, tap **Search by Spotify ID** and paste a Spotify track link
or a 22-character track ID. DynamicLyrics can use the current track ID when Spotify provides it.

## App updates

In builds with in-app updates, DynamicLyrics checks [GitHub Releases](https://github.com/neco222/DynamicLyrics/releases)
when you open the app or return to it, once per local calendar day. Keeping the app open overnight
does not trigger a check. If a newer release is found, its notes and **Update** button appear in
the foreground once that day.

1. Tap **Update** to start downloading the ARM64 APK. The automatic check only fetches release information.
2. After verification, tap **Install** and confirm in Android. If asked, allow DynamicLyrics to install apps.

For a manual check, tap the version number in **Settings > About**. If **Update available** appears,
open it. You can check manually even if the automatic check already ran or failed today. You can
also download the matching APK from GitHub and install it over an earlier DynamicLyrics release.

## Troubleshooting

### The floating window does not appear

Check **Media > Enable system**. In **Settings > System**, check **Notification access** and **Overlay**.
Confirm the current song and synced lines appear in **Media**, then use **Show** if the window is hidden.

### The notification says "Display blocked"

DynamicLyrics shows this status when floating lyrics are enabled and the window is hidden.

- If **Display scope** is on, open an app you selected. To remove the app restriction, open
  **Display scope** and tap **Disable**.
- If **Auto-hide > When playback is paused** is on, resume playback.
- Turn on the screen and unlock your device.
- Check **Overlay** in **Settings > System**. If you use **Display scope**, check **Usage access** too.

If **Display scope** still behaves inconsistently, set DynamicLyrics battery usage to **Unrestricted**
in Android settings.

For other known issues, search [GitHub Issues](https://github.com/neco222/DynamicLyrics/issues).
