<p align="center">
  <img src="art/antenna-icon.svg" width="150" alt="Antenna's icon: a frosted-glass TV with two antennas and skip chevrons on its screen">
</p>

<h1 align="center">Antenna</h1>

<p align="center">
  An Android YouTube app with no ads that skips sponsor segments for you.
</p>

<p align="center">
  <strong>No ads: YouTube's player is never loaded.</strong><br>
  <strong>Sponsors skipped automatically, with SponsorBlock.</strong><br>
  <strong>No Google account, no tracking: everything stays on your phone.</strong>
</p>

<p align="center">
  <a href="https://github.com/amreshh/antenna/actions/workflows/ci.yaml"><img alt="CI" src="https://github.com/amreshh/antenna/actions/workflows/ci.yaml/badge.svg?branch=main"></a>
  <a href="https://github.com/amreshh/antenna/actions/workflows/codeql.yaml"><img alt="CodeQL" src="https://github.com/amreshh/antenna/actions/workflows/codeql.yaml/badge.svg?branch=main"></a>
  <a href="https://github.com/amreshh/antenna/releases"><img alt="Release" src="https://img.shields.io/github/v/release/amreshh/antenna?label=release&color=e85d3f"></a>
  <img alt="Kotlin + Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?logo=kotlin&logoColor=white">
  <img alt="Android 17+" src="https://img.shields.io/badge/Android-17%2B-38a39d?logo=android&logoColor=white">
  <a href="LICENSE"><img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue"></a>
</p>

<p align="center">
  Phones and tablets · subscriptions without an account · watch history and resume · a For you tab
</p>

<p align="center">
  <img src="docs/screenshots/tablet-player.png" alt="The player on a tablet, paused: its controls over the video, with the SponsorBlock segments marked in green on the seek bar; under it the title, channel, Subscribe and Watch later buttons and description; Up next on the right">
</p>

## Contents

- [Features](#features)
- [Install](#install)
- [Build it yourself](#build-it-yourself)
- [How "For you" works](#how-for-you-works)
- [Importing your YouTube subscriptions](#importing-your-youtube-subscriptions)
- [When it stops working](#when-it-stops-working)
- [Releases](#releases)
- [Project layout](#project-layout)
- [Ideas for next steps](#ideas-for-next-steps)
- [License and legal](#license-and-legal)

## Features

### Watching

- **No ads:** videos play straight from YouTube's stream URLs (pulled out with
  [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)) in ExoPlayer,
  so YouTube's ad-serving player is never loaded.
- **Sponsor skipping:** segment times come from [SponsorBlock](https://sponsor.ajay.app).
  The lookup uses the privacy-preserving hash-prefix endpoint, so SponsorBlock never learns
  exactly which video you're watching. Choose which categories to skip in Settings, and tap a
  segment in the list to watch it instead. The segments show on the seek bar, in green. If
  SponsorBlock can't be reached, the app tries again for about two minutes; if it still can't,
  the list says so (rather than that there's nothing to skip), with Try again. Counting
  your skips in SponsorBlock's public stats is opt-in (Settings), because that report does name
  the video.
- **The player:** title, channel with Subscribe and Watch later icons next to it (filled in with
  the theme's colour once you're subscribed, or the video's saved), and the description (views, date,
  tap for the full text). Timestamps in the description jump to that point, links to other
  videos open in Antenna (at the link's time, if it has one), and other links in your browser. On phones the video goes
  fullscreen when you turn sideways. On tablets the video, with rounded corners, and its
  details sit next to Up next, and fullscreen is a button on the player, like YouTube. A video never plays the
  next one on its own, and it pauses for calls and when you unplug your headphones. While the
  controls are hidden, a thin line along the bottom of the video shows how far in you are,
  with the sponsor segments in green.
- **Made with AI:** when YouTube labels a video "Made with AI" (the creator said so, or YouTube
  did), the label shows under its title, with what it means in YouTube's words ("Sounds or
  visuals were altered or fully generated"). It's read from the page data that comes with the
  video's details anyway, so it costs no extra request. Creators only have to label realistic
  videos, so many AI-made ones don't have it, and YouTube's lists don't say, so it shows once
  a video is opened.
- **Videos that can't play** show their thumbnail, dimmed, with why on it, instead of a black
  box, and Try again only when that might help. **Members-only** videos (only the channel's
  paying members can watch them, and Antenna has no account) have a "Members only" badge on
  their thumbnail in search results, on channel pages, in Up next and For you. Channels' RSS
  feeds, which the Subscriptions feed is made from, leave them out; the ones from a picked
  channel's Videos tab have the badge.
- **Mini player, like YouTube:** swipe the video down (or press Back) and it shrinks into a
  bar above the tabs and keeps playing while you search and browse. Tap it or swipe it up to
  bring it back; it has play/pause and close buttons. Leaving the app pauses it. On tablets it's
  a floating video, in the bottom corner until you move it: drag it anywhere above the tabs, and
  pinch it or drag one of its bottom corners to resize it (a mouse gets a resize arrow there).
  It stays where you left it, at that size, next time; tap it to bring the player back.
- **The controls, like YouTube's:** no dark bar along the bottom of the video, but the time in a
  pill on the left, and ⚙ and fullscreen in one on the right, under the seek bar. **⚙** opens a
  menu of frosted glass over the video, with **Quality**, where Auto plays the best quality up to the max set in Settings and shows which
  one is playing, or pick any of the video's qualities the device can play, for that video (it
  carries on from the same spot); and **Playback speed**, from 0.25× to 2×, which stays for the next videos
  (live streams always play at normal speed).
  ⟲ and ⟳ go back and forward 10 seconds.
- **Chapters:** when a video's creator split it into chapters, the seek bar has a small gap
  where each one starts, and the time pill names the one playing (`4:36 / 18:40 · Introducing
  layers ›`), following the handle while you drag it. Tap the pill for the list of chapters, on
  the same glass as ⚙'s menu, each with its picture and start time, the one playing
  highlighted; tap one to jump there. They come with the video's details, so they cost no extra
  request.
- **Double-tap to skip, like YouTube:** double-tap the right half of the video to go forward 10
  seconds, the left half to go back; each tap more, while it's still showing, goes 10 seconds
  further ("30 seconds"). A single tap still shows or hides the controls.
- **Resume where you left off.**
- **Keeps playing through YouTube's hiccups:** a video server that's briefly busy (HTTP 503) or
  a dropped connection is retried for about 20 seconds; a refused or expired link (YouTube's
  expire after some hours) gets fresh ones and carries on from the same spot. If it still
  can't play, the error says why, with Try again. When the connection's gone (the video stops,
  or its page won't load), it also tries again by itself as soon as the phone is back online,
  while the app is on screen.
- **Light on data:** on mobile data the app plays at most 480p (Settings → Max video quality on
  mobile data). Of a quality's files (AV1, VP9, H.264) it plays the smallest that a hardware
  decoder on the phone says it can play at that size and frame rate (one that tops out at 1080p
  doesn't count for 2160p): YouTube says how big each is, and the newer codecs aren't always
  smaller. It
  buffers 15–30 seconds ahead rather than 50, so less is wasted when you leave a video early,
  and starts playing once 1 second is buffered. Back through Up next reuses the details it
  already has. The Subscriptions feed isn't loaded again within 15 minutes, and a channel whose
  feed and page both failed isn't sent to its (much bigger) page again for a day. The feed has
  no video lengths, so they're fetched from each channel's Videos tab (about 45 KB) only for
  videos on screen, once per channel, and kept with the feed.
- **Watch later:** save any video from its ⋮ menu, or with the bookmark next to Subscribe on the one you're
  watching. The Watch later tab lists them, newest first; the 🗑 button at the top clears the
  ones you've finished, once you've confirmed it.
- Share a YouTube link to Antenna, or open youtube.com / youtu.be video links with it, to play it
  (from the time in the link, if it has one: `t=754`, `t=1h2m3s`).
- **Nothing leaves the phone:** history and subscriptions aren't included in Google Drive
  backups (moving to a new phone with Android's device-to-device transfer still brings them).
- **Back up and restore** (Settings → Backup): everything the app keeps about you in one file,
  saved wherever you pick: your subscriptions, watch history, the watch log Analytics counts,
  Watch later, For you's feedback, the categories you moved channels to, and the settings.
  Restore it on this phone or another one: Antenna says what's in it first (when it was made,
  and how many subscriptions, watched videos and Watch later videos it has), then replaces
  what's on the phone with it and starts again. A file that isn't an Antenna backup, or is from
  a newer version of the app, is refused without changing anything.

### Finding videos

- **Search** from the box in the middle of the top bar, on every tab, with YouTube's suggestions
  under it as you type, and infinite scroll. Videos come newest first, with channels and
  playlists among them where YouTube put them, each marked as one: a channel by its round
  picture and "Channel · 21M subscribers" over a line of its description, a playlist by the
  stack behind its thumbnail, its length on it, and "Playlist · its channel". Tap a channel, or
  a video's channel avatar, to open the channel: its subscriber count, a line of its
  description (tap it for all of it), a Subscribe button, and its Videos, Shorts, Live and
  Playlists, those it has (pull down for its newest). The row of tabs stays under the top bar as
  the page scrolls, and each tab keeps its place. A playlist opens on its own page: its videos,
  its channel (tap it) and its description. The tabs stay along the bottom, under the mini
  player, like YouTube's, and the search box is at the top of a channel's or playlist's page
  too (Back from search returns to it).
- **Subscriptions with no account:** tap Subscribe on any video. The Subscriptions tab shows the
  newest uploads from all your channels (pull down to refresh). It opens straight away with the
  feed as it last loaded, while the fresh one loads. Videos show their length, like everywhere
  else. Shorts and live streams are kept apart: the feed shows the
  other videos, and the pill above them switches to the Shorts, in a grid of tall
  thumbnails, or to Live, with each stream's length and when it was on ("Streamed 5 days
  ago"). Your channels are listed beside them on tablets, and in a row above them on
  phones, by new activity, A–Z or category; tap one to see only its videos, as far
  back as you scroll: the feed has each channel's last 15 uploads, Shorts among them, so the
  rest come from the channel's Videos and Live tabs, 30 at a time, the first as you pick it. A blue
  dot, like YouTube's, marks a channel with an upload from the last week that wasn't there yet
  when you last opened it in that list, and that you haven't watched; when it's a Short or a
  stream, the pill has a dot there too. In the New activity order the channels with a dot come
  first; the one you open stays where it is until you pick another, then goes down with the ones
  you've seen. Among those, the channels you've watched the most videos of come first. In the
  Categories order, the categories you watch the most come first (by watch time, as Analytics
  counts it; Other, the channels it can't place, last), and in each, the channels you watch the
  most. A category's heading stays at the top of the list while its channels scroll under it;
  tap it to fold them away (it gets the blue dot when one of them would have it). The order you
  pick and the categories you fold stay as you left them. A channel in the wrong category? Hold
  it to move it to another (or back to Automatic, the guess): it stays there, and Analytics
  counts its videos in that category too. Above a
  picked channel's videos are its picture and name (tap them for its page), its subscriber
  count and a line of its description (tap it for all of it), and Subscribed, which
  unsubscribes. Unsubscribing asks first,
  wherever it's a tap away. Import your existing YouTube
  subscriptions from Google Takeout ([below](#importing-your-youtube-subscriptions)), and export
  them as the same kind of file.
- **Subscriptions cleanup** (Subscriptions → ✏️ → ⋮ → Clean up): checks every channel, then
  lists the ones that don't exist anymore and the ones with no upload in a period you choose (3
  months to 5 years), each with its reason, before removing anything. Untick a channel to keep
  it; channels that couldn't be checked are always kept. Once YouTube starts limiting requests,
  the rest aren't asked (they count as not checked).
- **Analytics** tab: what your watch history says, worked out on the device, in three parts:
  Habits, Content and Discovery (it opens on the one you looked at last). At the top, a range
  (7 days, 30 days or all time) that every card follows, and what the numbers cover. These, and
  what you've picked, stay under the top bar as the cards scroll (unless the window is short).
  **Habits**: your watch time, with its sittings, the daily average, the change on the days
  before (once the history goes back that far), the busiest day and the hour you usually watch;
  under it one chart, by day from the first day watched in the range, with a dashed line at the
  daily average. Pinch to zoom in to the hours of a few days or out to weeks, drag to go back,
  and hold a bar for its time. Every other card follows the stretch the chart shows, and Show
  all goes back to the whole range. Then tiles for videos (with how many you finished),
  channels, your day streak and sittings; how much you finish (a square for each video, live
  streams aside), video length (watch time, and how much you finish, by length), how new videos were when you watched
  them, sittings (videos per sitting, rewatched, what was actually played), and when you watch:
  the hours of the week, brighter for more. **Content**: your top channels as tiles as big as
  their watch time (tap one for its channel; See all lists them), YouTube's categories, your
  subscriptions' share of your watch time, the channels you came back to without subscribing
  (Subscribe), once the history goes back 3 months the subscriptions you haven't watched
  (Unsubscribe), and what you hid from For you (Show again). **Discovery**: where you open
  videos (For you, Subscriptions, Up next, search, playlists…), with the time each, and what SponsorBlock
  skipped for you.
  **Tap any row with a ›, a bar of the chart or an hour of the week** to narrow the whole tab
  to its videos: a day, an hour, a channel (hold its tile), a category, a kind of skipped
  segment… Picks in different cards combine. The bar at the top lists them (with Open channel
  for a channel); × or Back takes one off.
- **The watch log:** besides the history (how far into each video you got, and when you last
  watched it), the app records each stretch of watching: which part of the video played, when,
  and where you opened it from. A pause, a seek, a SponsorBlock skip or another video ends a
  stretch. It's what Sittings and Where you open videos come from, so they count from when it
  started being recorded, and the watch time of live streams, which have no "how far into it": each
  stretch counts on the day it was watched. It stays on the phone (a file in the app's storage,
  out of cloud backups, kept 400 days); removing a video from the history, or clearing it, removes its
  stretches too, and nothing more is recorded of one that's still playing until you open it again.
- **Up next** under every video (Back returns to the previous one), and a **For you** home tab
  built from YouTube's suggestions for what you've watched ([below](#how-for-you-works)), and
  until there are any, from what's popular on YouTube, with each video's channel picture (tap
  it for the channel). The logo at the top goes back to it.
- **History, like YouTube:** a red progress bar under every thumbnail you've started, "WATCHED"
  near the end, and a History tab, with each video's channel picture (tap it for the channel). Watched videos can be hidden from the Subscriptions feed.
- **Tablets and foldables:** the lists become a grid of large thumbnails, with more columns
  the wider the window. Tapping the tab you're on again takes its list back to the top, on any
  screen.
- **Frosted glass:** the tabs float at the bottom in a glass dock, and the top bar turns to
  glass once a list scrolls under it; both blur what's behind them, as do the search
  suggestions, the dialogs, the menus and the app's messages (Saved to Watch later and the
  like), and the Analytics cards and the player's boxes are glass too. Behind it all are soft
  colours, different on each tab, light or dark with the device's setting. Android's
  navigation bar stays solid.

| | | |
|---|---|---|
| ![The player on a phone: the video, then its title, channel, Subscribe and Watch later buttons, description, the SponsorBlock segments it will skip, and Up next](docs/screenshots/player.png) | ![Search results for kurzgesagt planets on a phone, with the tabs in a glass dock along the bottom](docs/screenshots/search.png) | ![The History tab, with progress bars and two watched videos](docs/screenshots/history.png) |

![Search results as a grid of large thumbnails on a tablet, scrolled under the glass top bar, with the tabs in a glass dock along the bottom](docs/screenshots/tablet-grid.png)

## Install

Antenna needs Android 17 or newer. Download the APK from the
[latest release](https://github.com/amreshh/antenna/releases/latest) and open it on your phone. You'll need to allow "Install unknown apps" for the app you open it
with (your browser or file manager). New releases install as updates over the old one.

Each release also has the APK's SHA-256, to check the download: `sha256sum -c antenna-v*.apk.sha256`.

## Build it yourself

1. Install [Android Studio](https://developer.android.com/studio) (current stable version).
2. **File → Open** and pick this folder. Any Gradle JDK from 17 to 25 works, including the one
   that comes with Android Studio. Wait for the Gradle sync to finish (it downloads Gradle, the
   Android SDK pieces and the libraries).
3. On your phone, turn on **Developer options → USB debugging**, plug it in, and press **Run ▶**.
   No phone? Pick an emulator in the device list (Tools → Device Manager makes one).

From the command line: `./gradlew assembleDebug` (needs `ANDROID_HOME` set, or a
`local.properties` file with `sdk.dir=...`). The APK ends up in `app/build/outputs/apk/debug/`.

Your own builds are signed with Android Studio's debug key, and the releases with the release
key. Android won't install one over the other, so uninstall first when you switch.

Release builds ship a **Baseline Profile** (`app/src/release/generated/baselineProfiles/`): the
code Android compiles ahead of time when the app is installed, rather than as it runs, so it
starts sooner, and its lists and the player run smoothly from the first time. Make it again
after big changes, with an emulator or a phone with Android 13 or later connected:
`./gradlew :app:generateBaselineProfile`. It installs the release build without R8's minifying,
starts the app, goes through its tabs and watches a video (`baselineprofile/`), then writes what
ran there. With several connected it does this on each, and keeps what ran on any: a phone and a
tablet cover both of the player's layouts.

## How "For you" works

YouTube's personalized home feed is tied to a signed-in Google account, and NewPipeExtractor
doesn't support signing in. Signing in would also defeat the privacy point and could get the
account flagged. So Antenna builds its own version from YouTube's recommendations:

1. Each time you open a video, YouTube's "Up next" list for it is saved with your history.
2. The For you tab combines those lists from your last 100 videos. A video gets ranked higher when:
   it's suggested after several things you watched, it comes from recent or fully watched videos,
   YouTube put it near the top of its list, or it's from a channel you watch a lot or subscribe to.
   New uploads from the channels you watch most but don't subscribe to are mixed in.
3. What you don't want counts too, like on YouTube:
   - A video you leave in its first 30 seconds doesn't count: its Up next list is ignored, it
     isn't suggested again, and its channel ranks a little lower. What was actually played comes
     from the watch log (videos from before it go by how far in the history says you got).
   - Each day a video was shown and you passed it over, it ranks lower, so the list changes from
     one visit to the next. It loads afresh when the app starts, when you pull down, and when you
     come back to the tab after half an hour; never while you scroll.
   - **⋮ → Not interested** removes a video (its channel ranks a little lower), and **⋮ → Don't
     recommend channel** removes a channel's videos, both with Undo. The Analytics tab lists them
     (Not interested), to show them again.
4. Videos you've finished are left out, and no channel gets more than 3 spots near the top.
5. Scrolled to the end, it keeps going a page at a time, like YouTube's home page: first with
   the suggestions that didn't make the first 150, then, once fewer than a page are left, with
   the Up next lists of its top videos you haven't opened, 3 a page (YouTube's own "more like
   this"; opening one of those is then quick). Each page is ranked from what isn't in the list
   yet, so what's above it doesn't move.

Until it has anything of its own (nothing watched yet, or nothing to suggest from what was), For
you shows what's popular on YouTube: its lists of trending gaming videos, podcast episodes and
live streams for your country, mixed into one, a little differently each time it loads. What
you've opened or hidden is left out, and no channel gets more than 2 spots near the top. The
country is the mobile network's, else the SIM card's, else your language setting's region; it
goes to YouTube only with those lists' 3 requests, which are made only while For you is empty
(again when you pull it down, once half an hour has passed).

All of it stays on the device. The only requests are the RSS feeds of the channels you watch
most but don't subscribe to, one small request each, the Up next lists fetched for further
pages, and the popular lists while For you is empty.
To tune it, change the weights in `Recommender.kt`.

## Importing your YouTube subscriptions

1. Go to [takeout.google.com](https://takeout.google.com) and click **Deselect all**.
2. Tick **YouTube and YouTube Music**. Under **All YouTube data included**, keep only **subscriptions**.
3. Export, download the zip, and unzip it. Inside is `YouTube and YouTube Music/subscriptions/subscriptions.csv`.
4. Put that file on your phone. In Antenna, go to **Subscriptions → ✏️ → Import** and choose it.

Takeout's file has no channel pictures, so Antenna fetches each imported channel's once, a few
at a time, after the feed has loaded. **⋮ → Export as CSV** on the same screen saves your
subscriptions in Takeout's format, for importing elsewhere (or back here).

The Categories order guesses each channel's YouTube category from what's already on the
phone: the category of the videos you watched from it, its name, and its recent titles. When
it guesses wrong, hold the channel in that list to put it in the right one.

## When it stops working

YouTube changes its internals often, and third-party clients break when it does. Usually:

1. **Search or "could not get stream" errors** → bump the `NewPipeExtractor` version in
   `app/build.gradle.kts` to the latest
   [release](https://github.com/TeamNewPipe/NewPipeExtractor/releases) and rebuild.
2. **Playback fails with HTTP 403** → YouTube changed how stream bytes have to be requested.
   Compare `player/YoutubeDataSource.kt` with NewPipe's
   [YoutubeHttpDataSource](https://github.com/TeamNewPipe/NewPipe/blob/dev/app/src/main/java/org/schabi/newpipe/player/datasource/YoutubeHttpDataSource.java)
   and port over whatever changed.
3. **ReCaptchaException** → YouTube is rate-limiting your IP. Wait, or switch networks.

## Releases

Like [wirepulse](https://github.com/amreshh/wirepulse), a pull request builds and checks
everything, and merging it releases exactly what it built and tested
(`.github/workflows/ci.yaml`):

- **Pull requests** run these side by side:
  - **Unit tests** (`app/src/test`): For you's recommendations, the Analytics numbers and
    picks, the watch time chart's bars, scale, labels and zooming, the treemap, waffle and
    heatmap behind the other charts, links and the Takeout
    import, the Subscriptions feed's blue dots and video lengths, counts, durations, speeds
    and error messages, which stream plays, the seek bar's segment markers, and timing tests
    that build For you and Analytics from a full history.
  - **Code coverage** of those tests (JaCoCo, `./gradlew createDebugUnitTestCoverageReport`
    locally): how much of the app's code they run, in all and by package, whether that went
    up or down from the base branch (whose code is measured too), and how much of what the
    pull request adds or changes they run, with the files where they don't
    (`.github/scripts/coverage-summary.py`). The whole report, down to each line, is the
    run's `coverage-report` artifact.
  - **Android lint**, and the **workflow checks** (actionlint, zizmor).
  - **Dependency vulnerabilities**: every library in the release APK, at the version
    Gradle resolves, checked against [osv.dev](https://osv.dev)
    (`.github/scripts/osv-deps.py`). A known vulnerability fails it, unless
    `.github/osv-ignore.txt` says why it doesn't apply. It also runs on `main` every week
    (`dependency-scan.yaml`), since advisories appear for libraries nobody changed.
  - **The release APK**: shrunk with R8, with the version merging would release, then
    checked (`.github/scripts/apk-security.py`). It must not be debuggable, must use HTTPS
    only and stay out of cloud backups, may only export the main screen and request the
    expected permissions, must be signed with scheme v2 or newer, and must stay under 8 MB.
  - **The smoke test** (`.github/scripts/smoke-test.sh`): that APK on an Android 17
    emulator, the oldest Android it runs on. It has to install, start, show the home screen, load a video in the player,
    minimize it, find videos with search and open a result's channel, without crashing. It
    also measures cold start (median of 5, budget 4 s) and memory with a video loaded
    (budget 400 MB), and reports how long the video took to start playing (fetching its
    details and links, then buffering; no budget, as that depends on YouTube's servers).

  One comment on the pull request sums it all up and is updated on every run: each check's
  result and its table, the version merging releases, and a link to download the APK. A
  pull request that changes only Markdown files and `docs/` gets the workflow checks alone,
  since merging it releases nothing.
- **Merging into `main`** releases that APK: no checks run again and nothing is rebuilt. It
  gets signed with the release key (the only thing that changes), tagged `vX.Y.Z`, and
  published as a GitHub Release with its SHA-256 and release notes that list what changed
  where in the app (For you, Subscriptions, Watch later, History, Analytics, the player, the
  other screens and the look, as in `.github/labeler.yaml`, which labels pull requests the
  same way): each pull request once, by its title, under the part most of it changed, with
  those of its commits that say more than the title. `main` only
  builds (and smoke-tests) an APK itself when there's no tested one to take: a pull request
  from a fork, one that wasn't up to date with `main`, or one whose run failed or whose APK
  expired (after 30 days, the most the repository's settings keep artifacts).
- **Version:** each release bumps the patch. Put `#minor` or `#major` in the pull request's
  title or in a commit message to bump that instead; the pull request comment shows which
  version merging releases. The first release is the `versionName` in
  `app/build.gradle.kts`. Changes to only Markdown files, `docs/` and `.github/` release
  nothing, as the app would be the same; those to `.github/` are in the next release's notes.
- **Updates install over each other:** the APK's versionCode is derived from the version,
  and every release is signed with the same key.
- **Security:** CodeQL scans the Kotlin code and the workflows (`codeql.yaml`), and
  Dependabot proposes dependency and action updates weekly (`.github/dependabot.yaml`).
  NewPipeExtractor comes from JitPack, which builds it on request, so the build checks its
  checksums. Updating it needs the new ones: `gradle/verification-metadata.xml` says how.
  The signing key is only used by a job that builds nothing (it signs the tested APK with
  `apksigner`), and only runs on `main` and tags.
- **Small and fast:** release builds are shrunk with R8, which leaves out the code the app
  doesn't use and makes Compose run faster. The APK is about 7 MB: its code is stored
  uncompressed, as Android recommends, so the phone runs it straight from the APK instead of
  keeping an unpacked copy. `app/proguard-rules.pro` keeps NewPipeExtractor and its JavaScript
  engine whole; if the smoke test fails where a debug build works, look there first.

### One-time setup

1. **Make the release key** (keep the file and passwords somewhere safe: if you lose
   them, installed copies can't be updated, only uninstalled and reinstalled):

   ```sh
   keytool -genkeypair -keystore antenna-release.keystore -alias antenna \
     -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Antenna"
   base64 -w0 antenna-release.keystore    # the value for ANDROID_KEYSTORE_BASE64
   ```

   `keytool` comes with any JDK, including Android Studio's (`<Android Studio>/jbr/bin`).
   `*.keystore` is in `.gitignore`. Never commit it.
2. **Add the secrets** to a `release` environment, so only release builds can read them:
   Settings → Environments → **New environment** `release`. Under *Deployment branches and
   tags*, choose *Selected branches and tags* and add the branch `main` and the tag pattern
   `v*`. Then add the environment secrets `ANDROID_KEYSTORE_BASE64`,
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` (`antenna`) and `ANDROID_KEY_PASSWORD`
   (the same as the keystore's password unless you chose another). Repository secrets with
   these names work too, but any workflow run on any branch can read those.
3. **Settings → Actions → General → Workflow permissions:** keep "Read repository
   contents" (each job asks for what it needs).
4. **Settings → Advanced Security:** turn on Dependabot alerts and security updates, and
   leave CodeQL's *default* setup off (the workflow is the advanced setup).
5. **A branch rule on `main`** (Settings → Rules → Rulesets, or Branches): require a pull
   request, require the status checks `checks`, `Analyze (java-kotlin)` and `Analyze (actions)`
   (CodeQL: the code, and the workflows), and require branches to be up to date before
   merging. Then nothing unchecked can be merged, and every merge releases exactly the APK
   its pull request tested.
6. **Settings → General → Releases:** turn on *Enable release immutability*, so a published
   release's tag and APK can't be changed afterwards (GitHub also attests it:
   `gh release verify vX.Y.Z`). The release job attaches the APK as it publishes, which
   this allows.
7. **After merging `dev` into `main`** with a squash merge, reset `dev` to `main`
   (`git switch dev && git reset --hard origin/main && git push --force-with-lease`), so the
   next pull request only shows new changes.

## Project layout

```
app/src/main/java/com/antenna/
├── App.kt                        sets up the shared OkHttp client + NewPipe.init
├── net/OkHttpDownloader.kt       HTTP layer used by NewPipeExtractor
├── net/Connectivity.kt           when the phone comes back online (the player tries again then)
├── data/YouTubeRepository.kt     search, pagination, stream info
├── data/AiLabel.kt               YouTube's "Made with AI" label, from the video's page data
├── data/Prefs.kt                 settings (skip categories, max quality)
├── data/SafeFiles.kt             reading and replacing the app's files without losing what's in them
├── data/Backup.kt                everything in one file (Settings → Backup), and restoring it
├── data/ChannelCategories.kt     the categories you moved channels to
├── data/Subscriptions.kt         local subscription store + Takeout CSV import
├── data/FeedRepository.kt        builds the feed (channel RSS, falls back to the Videos tab), pages a channel's Videos tab
├── data/NewUploads.kt            which uploads you've seen: the channel list's blue dots
├── data/WatchHistory.kt          watch progress + saved "up next" lists (local JSON file)
├── data/Recommender.kt           ranks the For you tab from your history, a page at a time
├── data/Popular.kt               what For you shows while it's empty: YouTube's popular lists, mixed
├── player/StreamPicker.kt        picks the best video-only + audio stream and merges them
├── player/WatchTracker.kt        the stretch of watching going on now, for the watch log
├── player/RefreshLimit.kt        how often a video that stops gets fresh links by itself
├── player/YoutubeDataSource.kt   fetches stream bytes the way YouTube expects (POST, rn, range, chunks)
├── player/SeekBarSegments.kt     draws the SponsorBlock segments on the seek bar
├── player/Chapters.kt            a video's chapters, and which one a moment is in
├── player/ChapterTimeBar.kt      the seek bar, with gaps between the chapters
├── player/ControlsChapters.kt    the chapter playing, in the time pill (ControlsBottomBar.kt fits it in)
├── player/DoubleTapSeek.kt       double-tap the video to skip 10 seconds
├── data/WatchStats.kt            the Analytics numbers, and narrowing them to what's picked
├── data/WatchLog.kt              each stretch of watching (the watch log), and sittings from it
├── sponsorblock/SponsorBlockClient.kt   segment lookup + skip reporting
└── ui/                           Compose screens: the tabs (ForYouTab.kt,
                                  SubscriptionsScreens.kt with the feed and channel list,
                                  WatchLaterTab.kt, HistoryTab.kt; Analytics below), search
                                  (ResultCards.kt: its channel and playlist cards), channel pages
                                  (ChannelAbout.kt: a channel's subscriber count and description),
                                  PlaylistScreen.kt, Places.kt (the channels and playlists open,
                                  for Back), settings, VideoLayouts.kt (the grid of video cards),
                                  AppBars.kt (the top bar, its search box and the tabs'
                                  dock), Glass.kt (the frosted glass, and the colours behind
                                  it), and the player: PlayerViewModel.kt (playback, skip loop,
                                  Subscribe), PlayerScreen.kt (the screen, drawn over the tabs,
                                  and its ⚙ menu), PlayerChapters.kt (the list of chapters),
                                  PlayerSeekFeedback.kt (a double tap's "10 seconds"), MiniPlayer.kt (swiping it down into the mini
                                  player), FrostedDialog.kt (the app's dialogs), and the
                                  Analytics tab: AnalyticsScreen.kt (its parts, range and
                                  picks), AnalyticsHabits/Content/Discovery.kt (their cards),
                                  AnalyticsCharts.kt (treemap, waffle, rings, heatmap),
                                  AnalyticsStyle.kt (its colours, type and cards) and
                                  WatchTimeChart.kt (the zoomable chart)
app/src/main/res/layout/exo_player_control_view.xml   the video's controls (Media3's layout,
                                  changed: the time and buttons in pills, the chapter seek bar),
                                  sizes in values/dimens.xml
baselineprofile/                  generates the app's Baseline Profile (BaselineProfileGenerator.kt)
art/antenna-icon.svg              the icon, as at the top of this page
art/antenna-icon-adaptive.svg     its full-bleed art, which the launcher icon and the top bar's
                                  logo (res/drawable) are made from
.github/                          CI, release, CodeQL, Dependabot, labeler
```

## Ideas for next steps

- Background / picture-in-picture playback (a Media3 `MediaSessionService`)
- A background refresh of the feed with new-video notifications (WorkManager)
- Subtitles (`info.subtitles` → `MediaItem.SubtitleConfiguration`)
- DeArrow (crowdsourced titles and thumbnails, from the same team as SponsorBlock)

## License and legal

- Antenna is free software under the [GNU General Public License v3.0 or later](LICENSE).
  It has to be: it includes NewPipeExtractor, which is GPL-3.0. Anyone who distributes the
  app, changed or not, has to publish its source under the same license.
- Playing YouTube without ads breaks YouTube's Terms of Service, so this can't be published
  on the Google Play Store. It's for personal use, sideloading, or F-Droid-style distribution.
- SponsorBlock data is CC BY-NC-SA 4.0 (non-commercial use only).
- The Analytics tab's title and numbers are set in
  [Space Grotesk](https://github.com/floriankarsten/space-grotesk), under the SIL Open Font
  License 1.1 ([its license](docs/licenses/SpaceGrotesk-OFL.txt)).
- Not affiliated with YouTube or Google.
