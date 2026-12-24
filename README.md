# Su Tube

An ad-free YouTube player for Android, built in Material 3 Expressive. A fork of Skipii, made by [Suhareb](https://github.com/Suhareb).

No ads, no Play Services. Use it signed out, or sign in with Google to get your own recommendations,
subscriptions, history and playlists, with likes, subscribes and watch history syncing back.

| Home & Mini-player | Video Player & Controls | Shorts | Library |
|---|---|---|---|
| ![Home & Mini-player](docs/screens/Screenshot_20261207-073124~2.jpg) | ![Video Player & Controls](docs/screens/Screenshot_20261207-073414~2.jpg) | ![Shorts](docs/screens/Screenshot_20261207-073457~2.jpg) | ![Library](docs/screens/Screenshot_20261207-073512~3.jpg) |

## Download

**[Get the latest Su Tube APK](https://github.com/Suhareb/Su-Tube/releases/latest)**: open the newest
release and download the `.apk` file. Open it on your phone and allow installs from your browser.
Updates install over the previous version, and installed copies can update from inside the app
(Home › Update, with a What's new sheet first).

Su Tube installs next to the original Skipii (its app ID is `com.sutube`).

## Core features

**Watching**
- **Ad-free playback** up to 1080p, with video and audio fetched as separate streams through generated
  DASH manifests, in ranged chunks that avoid YouTube's throttling.
- **Player controls on the video:** skip ±10 s, double-tap to seek, hold to play at 2×, a draggable scrubber
  with chapters, elapsed / remaining time, playback speed, quality picker (Auto or any height) and captions.
- **Fullscreen** by rotating or tapping the button, with swipe brightness and volume, pinch to zoom, and an
  aspect-ratio button that cycles Original, Fit, Zoom and Fill. Swipe up for recommendations.
- **Floating mini-player** that morphs from the thumbnail: drag it anywhere, flick to close, tap to open.
- **Background audio** with a media notification, plus picture-in-picture.
- **Queue, Autoplay next, Loop, sleep timer**, and a Mix for the current video.
- **Chapters**, including auto-generated ones for videos without any, and **creator end screens and cards**
  with a button to hide them.
- **SponsorBlock:** per category, Skip (with Undo), Ask, Show on the scrubber, or Off.

**Discovering**
- **Search** with no sign-in, with filters for date, length and sort order.
- **Home** with your feed, Trending and Region views (long-press the Home tab), a News/Gaming/Music/Sports
  filter row, and muted autoplay previews as you scroll (switch off in Settings).
- **Shorts:** a full-screen vertical feed, kept preloaded so each short starts instantly.
- **Regions:** choose the country your videos come from.

**Your account (optional)**
- Sign in with Google for recommendations, subscriptions, history, Watch later, liked videos and playlists.
  Likes, subscribes, Save and watch history sync to your account. The session is stored encrypted with an
  Android Keystore key. Google can suspend accounts used with unofficial clients, so a secondary account
  avoids risking your main one.
- **Notification bell** for channels you choose, and new-video notifications.
- **Downloads** for offline watching.
- **Comments** with replies, sorting, search, posting, and double-tap to like.

**Look and feel**
- Material You wallpaper colors, a customizable Look (backgrounds, panel blur and opacity), a floating
  navigation capsule, haptics, smooth motion with a reduced-motion option, and an Android TV layout.
- Many languages, including right-to-left layouts.

## Building

Requirements: Android SDK (compileSdk 36) and JDK 17+. Android Studio's bundled JDK works:

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # shrunk with R8
```

Judge smoothness on the **release** build; debug Compose runs unoptimized.

## Project layout

```
app/src/main/java/com/decio/skipii/
  YouTube.kt          search + video details (NewPipeExtractor), stream cache and selection
  PlaybackService.kt  Media3 session service, DASH/merging media sources
  PlayerState.kt      UI-side playback state over a MediaController
  PlayerUi.kt         watch screen, details, queue
  VideoView.kt        the video surface, overlay controls, fullscreen
  MainActivity.kt     app shell: tabs, floating nav capsule, player sheet
  Screens.kt          Home, Subscriptions, Search, Library
  Shorts.kt           Shorts feed and preloading player pool
  Settings.kt         Settings pages
  UiKit.kt, Theme.kt, Look.kt, Motion.kt, Net.kt
docs/                 design mockups and screenshots
CLAUDE.md             product decisions and working rules for AI-assisted development
```

## Credits

- [Skipii](https://github.com/deciocrytek/Skipii) by Derek: the app Su Tube is forked from
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor): YouTube data, GPL-3.0
- [AndroidX Media3](https://github.com/androidx/media): playback
- [SponsorBlock](https://sponsor.ajay.app): sponsor segments, CC BY-NC-SA 4.0

## License

GPL-3.0. See [LICENSE](LICENSE). Required because NewPipeExtractor is GPL-3.0.

Su Tube is not affiliated with or endorsed by YouTube or Google. It's a personal project for
sideloading, not distributed through the Play Store.
