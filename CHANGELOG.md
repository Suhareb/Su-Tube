# \# Sutube changes

# 

# What each release brings, in a line or two per change, written for the people using the app.

# `scripts/publish-apk.sh` posts a version's section as its GitHub release notes, and the app's

# What's new sheet (tap Update on Home) shows them before installing.

# 

# Add every change someone would notice under \*\*Unreleased\*\*, under `### New`, `### Improved` or

# `### Fixed`. Publishing renames Unreleased to the version. Leave out under-the-hood work unless it

# changes something people see or feel (faster, fewer errors); then say that.

#

#

# \## v1.31

#
- New: search history syncs with your YouTube account, with a switch
- New: videos left half-watched on other devices resume where they stopped
- Improved: switching quality by one step keeps playing; bigger jumps wait for the new quality
- Improved: sharper thumbnails everywhere

#

# \## v1.30

#
- New: aspect ratio button in fullscreen (Original, Fit, Zoom, Fill)
- New: loop button on the video page
- New: Search opens the keyboard when it's opened with nothing searched
- Improved: pinch-zoom shares the new aspect modes
- Improved: refused streams and bot checks retry quietly before showing an error
- Fixed: auto chapters could come out in the wrong language
- Fixed: Home autoplay preview could play a dubbed audio track

#

# \## v1.29

#
- New: creator end screens and info cards, with a hide button
- New: News filter in Trending and Region
- New: panel blur now blurs the live page behind comments
- Improved: player time shows elapsed and remaining
- Improved: Home autoplay card is seekable, and opening it continues from the preview position
- Improved: auto chapters work for Chinese, Japanese and Thai
- Fixed: downloads no longer corrupt when a server ignores range requests
- Fixed: the last watch-time report is no longer lost when skipping quickly
- Fixed: a failed like can no longer overwrite a newer like state

# \## v1.28

#

## Fixed

- Regional videos not showing up
- Autoplay not working

Thanks everyone for supporting the app! 😊

# \## v1.27

#

## New features

- **Added haptic feedback.**
  - **Settings › Haptics** is a new category. It has:
    - a master switch that overrides everything;
    - **Light**, **Medium** and **Strong** intensity, which plays a sample when you pick one;
    - a **Try it** button;
    - five category switches: **Player**, **Navigation and general**, **Shorts and feed**, **Downloads**, and **Comments and actions**.
- **Reduce motion switch** in **Settings › Customize › Motion**, saved across restarts. It turns off decorative motion everywhere the app already checks for reduced motion, and Android's animation setting still applies.
- **Autoplay on Home.**
  - **What plays:** Once scrolling stops for about a second, the card nearest the middle of the screen plays muted inside the card, for up to 25 seconds. It uses a small separate player at about `360p`, so it doesn't touch the real player.
  - **When it stops:** It stops when you scroll, open a video, play something in the real player, or leave the app or Home.
  - **Switch:** **Settings › Playback › Autoplay on Home**. It's on by default. Can turn it off in settings.
- **Sleep timer.** A clock button sits at the end of the action row, after **Share**. Pick `5`, `10`, `15`, `30`, `45` or `60` minutes, **End of this video**, or turn it off. The button shows the minutes left, or `End`. A timed stop fades the volume over about 3 seconds before pausing, and the end-of-video option pauses right as the video finishes.
- **Panel blur.** There's a new **Panel blur** slider (`0–40 dp`) under **Customize › Panels**, and it needs Android 12 or newer. Here is what it does and doesn't do:
  - **What it blurs:** It frosts your background picture, gradient and effects showing through a panel.
- **My feed / Trending.**
  - **How to open it:** Long-press the **Home** button for a bottom panel with the three options.
  - **My feed:** This is the usual recommendations.
  - **Trending:** It has chips along the top for **All**, **Gaming**, **Music**, **Sports**, **Podcasts** and **Others**. Each chip shows the most-viewed videos of the past week for that topic, read anonymously, so it's the same list for everyone.
  -  **Region:** It allows you to see trending content outside your region, the region here is independent of the default region in your main feed. 
  - **Source of the list:** It's built from YouTube search sorted by views this week, not an official Trending page.
- **Autoplay next switch.**
  - **Switch:** It sits at the right end of the **More videos** title bar, on both the phone and wide layouts. It's off by default, and once switched on it stays on across videos and restarts until you turn it off.
  - **When it plays:** When a video ends with nothing queued, it plays the first of **More videos**. It skips Shorts, live streams and upcoming streams.
  - **Cancel:** The card's **Cancel** button stops it for that one video.
- **Region setting.**
  - **Setting:** **Settings › Language › Region** shows `Videos are coming from, and tapping it opens a country list. Automatic follows the phone's mobile network, then the SIM, then the language setting.
  - **Effect:** The chosen region applies to Home, search and related videos, and changing it refreshes those feeds.
  - **Language unchanged:** The app's language stays default set language.
- **Region on the Home long-press.** The long-press panel now has a third option, **Region**, showing top videos in your region with the same topic chips (**All**, **Gaming**, **Music**, **Sports**, **Podcasts**, **Others**). A line above the chips names the region.

## Improvements

- **Added animations** throughout the app.
- **Up next card:** It now shows only in the last 5 seconds, down from 8, so it covers less of the ending.

# \## v1.26

#

## Fixes

- **Foldables:** The black status strip and the missing Ambient glow only got fixed for the phone layout in update. Tablets and an open foldable still showed black. The glow now reaches down to the bottom of the video on every layout, wherever the video sits. Beside the rail, the status bar takes the glow, or the page colour if Ambient is off. The status icons turn white only over a dark glow. (Thanks @TheVampireRove)

## New features

- **Live streams:** Streams that are on now are no longer filtered out of Home, Subscriptions, search, channels and related videos. Upcoming ones are still left out. Live cards show a red **LIVE** badge where the duration would be.
- **Playing live:** They play from YouTube's live (`HLS`) feed, starting near the live edge and adapting to your connection on their own.
- **Controls:** The player shows a red **LIVE** pill instead of `0:00 / 0:00`. The pill dims when you're more than 10 seconds behind live, and tapping it jumps back to live.
- **Rewind on live streams:** The progress bar is not disabled for live streams, as I said in my last message. It covers the stream's rewind window, so you can scrub and double-tap back through what has already aired. How far back you can go is set by the broadcaster. If a stream has rewinding turned off, the window is short.
- **Live clock:** It shows the red **LIVE** pill and, when you're behind, how far, for example `−0:42`. Tapping the pill jumps back to live. The "up next" countdown no longer triggers near the live edge.
- **Upcoming streams and premieres:** They now appear in the feeds with an **UPCOMING** badge. Tapping one doesn't try to play it. It opens a **Not live yet** box with the start date and time and how long to wait (for example `in 3 h 20 min`).
- **Reminders:** **Remind me** schedules a notification for the start time. Tapping the notification opens the video. It is only as exact as Android's background work, so it can be a few minutes late.
- **TV and tabletop:** Both show the **LIVE** pill and the "behind live" time. The `−remaining time` text is hidden for live streams.

# \## v1.25

#

## New features
- **Audio-only downloads.** The Download dialog now has two sections. "Video" lists each quality with its type (MP4, or WebM where only WebM exists) and an estimated size. "Audio only" lists each audio quality (for example `128 kbps · M4A`) with its size.
- **Saved where other apps can see it.** Videos go to `Download/Su-tube/Videos` as one MP4. Audio goes to `Download/Su-tube/Audios`. The app plays from those same files, so there is no second copy. If you delete a file in the Files app, it disappears from the app's Downloads on the next start.
- **Ambient mode.** The video's colours glow behind the player, over the status bar and in the black bars round the video. It is also behind fullscreen letterboxing. On Android 12 and up the glow is blurred. There is a switch for it in **Settings > Appearance**.
- **Edge-to-edge video screen.** The black status strip is gone on phones. The glow, or the theme tint if Ambient is off, runs up behind the status bar, and the status icons turn white only over a dark glow.

## Improvements
- **Notification checks:** Android only allows periodic work every 15 minutes. Each check now also books the next one 5 minutes later. The app also checks when you open it and when the connection returns. Android may still delay these while the phone sleeps.
- **Auto-reload:** Any list that failed to load now retries by itself after 3, 6, 12, 20 and then 30 seconds. It retries at once when the connection comes back or you reopen the app.

## Fixes
- **History "Videos" filter:** It no longer shows Shorts. The Music and Podcasts filters also skip them.

## Limits
- **Android 9 and older:** Saving to `Download` needs a storage permission the app doesn't ask for yet. Those phones keep the files inside the app.
- **Mux fallback:** If the single-file MP4 can't be built, the video stays in the app only and you get a toast saying so.

# \## v1.24

#

## ✨ New Features

### Offline Downloads & Library
* **Offline Video & Shorts Downloads:** Save videos for offline playback by long-pressing any video card (**Download for offline**), tapping the new **Download** button on the video action bar, or selecting **Download** inside the Shorts channel menu card.
  * **Quality & Size Picker:** Tapping **Download** opens a quality selector showing exact or estimated file sizes from YouTube's stream data. Downloads store video and audio tracks in the app's private storage (automatically cleared if the app is uninstalled).
  * **Queue & Progress:** Downloads process one at a time while others queue (`Waiting…`). The action button and menu rows display real-time download percentages (tapping cancels an active download; tapping a completed download removes it).
  * **Offline Playback:** Saved videos play directly from local storage without an internet connection, loading cached titles and thumbnails while leaving online-only sections (likes, comments, related videos) empty until reconnected.
* **Downloads Playlist & Storage Management:**
  * **Library Integration:** **Downloads** now appears as the first tile in **Library › Playlists** (even when signed out or offline, provided videos are saved), replacing the old top Library section. Opens a standard playlist view with **Play all**, **Shuffle**, search, content-type chips (**Videos**, **Shorts**, **Music**), and channel/length filters.
  * **Storage Breakdown Bar:** Displays space used by app downloads, other device usage, and free device space with exact totals at the top of the Downloads view.
  * **Sorting & Quick Removal:** Added sort pills for **Newest added**, **Oldest added**, **Largest**, and **Smallest**. Swipe a video away or tap **Remove download** in its menu to delete its local files.

### Shorts
* **Shorts Audio Dubbing Toggle:** Added a dubbing button to the Shorts bar to switch between **Original audio** and **Dubbed** (matching your Settings audio language or device default). Your preference persists across all Shorts, restarts the active Short when toggled, and gracefully falls back to original audio if no dubbed track exists.
* **Save to Playlist on Shorts:** Added a **Save to playlist** row at the top of the Shorts channel menu card (available when signed in), opening the same playlist sheet used on the standard video screen.

### Playback, Channels & Comments
* **Multiple Resume Points:** Tracks up to 8 separate viewing sessions per video (starting a new session after a 20-minute gap). Long-press any video card (including in History) and select **Continue from…** to jump to a specific timestamped viewing.
* **Subscriptions "Catch Up":** Added a **Catch up** button next to the bell and account icons in Subscriptions. Choose a timeframe (last week, 1 month, or 2–5 months) and format (**Full videos** or **Shorts**) to filter out watched items from your history and queue/play the rest in chronological order (oldest first).
* **Edit Your Comments:** Added an edit pencil icon next to **Reply** on your own comments and replies whenever YouTube provides edit metadata (typically immediately after posting or upon reopening comments), allowing you to update text directly on screen.
* **Dynamic Channel Colors:** Channel screens now extract accent colors from the channel's profile picture and banner (automatically skipped if custom theme colors are enabled in **Customize**).
* **In-App Bug Reports & Feature Requests:** Added a feedback form at the bottom of **Settings** with a **Bug / Feature request** toggle, title, and description. Tapping **Done** pre-fills an email to me with your app version and device model.

## 🚀 Improvements
* **Streamlined Video Action Bar:** Converted the **TV**, **Share**, **Transcript**, **Playlist**, and **Download** buttons under the video player into clean icon-only buttons (while keeping the like count visible).
* **Watch Later Bookmark Icon:** Updated the Watch Later / Playlist button to display an outline bookmark when unsaved and a filled bookmark when saved.

**Full Changelog**: https://github.com/Suhareb/Su-Tube/compare/v1.23...v1.24

# \## v1.23

#

## ✨ New Features
* **Shorts Speed & Quality Controls:** Added speed (`0.5×`–`2×`) and quality (`Auto`, `1080p` down to `144p`) buttons to the full-screen Shorts bar. Each opens a compact selection card similar to the channel menu, with the bar widened to accommodate them.
* **In-App Channel Analytics:** Tapping the analytics button in the channel view now opens an in-app bottom sheet instead of redirecting to Studio. Displays subscriber count, average and median views, total views of loaded videos, uploads per month, top-performing video, and a bar chart of recent uploads. *(Calculated from public uploads; watch time and revenue are excluded as noted in the sheet.)*
* **Custom Loading Animation:** Replaced all circular spinners across the app (excluding pull-to-refresh) with a new morphing animation that transitions between a rotating gear and a petal flower.
* **Swipe to Dismiss:** Swipe right on videos in the Home feed to mark them as **Not interested**. Controlled by the **Swipe to dismiss in Home** toggle in **Settings** (enabled by default).

## 🚀 Improvements
* **Brightness & Volume Haptics:** Added subtle haptic ticks while dragging brightness and volume sliders, with a firmer tactile bump at minimum and maximum endpoints.
* **Library Card Opacity:** Extended the **Customize** panel opacity setting to apply to Library playlist cards.
* **Theme Animations on Playback:** When **Show over the app** is disabled, the video playback screen and comments section now inherit the active theme's animations alongside its backdrop.

## 🐛 Fixes
* **Channel View Theming:** Fixed the view-channel screen rendering a flat background color instead of applying the active theme's backdrop and animations.

## 📝 Behavior Notes
* **Shorts Quality Reloading:** Changing the quality setting reloads the current Short at the selected resolution height.
* **Swipe to Dismiss Availability:** Swipe gestures only trigger on feed cards where YouTube natively exposes the **Not interested** action (requires a signed-in feed).

# \## v1.22

#

### New

- **Customize on/off switch:** When turned on, **Customize** uses its own palette and overrides the theme colours from **Appearance** (only light/dark mode and AMOLED still carry over from Appearance). Turning it off reverts the app to Appearance's theme while keeping your Customize settings saved. Appearance also displays a note while Customize is active.
- **Pinned preview:** The theme preview scrolls with the page until it reaches the title bar, then stays pinned at the top while you scroll through the remaining settings.
- **Rain, snow, and petals:**
  - **Show over the app:** Effects can now draw over the screens rather than only behind them.
  - **Keep clear of videos and thumbnails:** Hides effects wherever they would cross a thumbnail or video player, and prevents glitter from appearing on them.
  - **Show in Settings:** Adds an option to animate the Settings pages as well.
  - **Presets:** Three new ready-made themes make use of these effects (**Winter snow**, **Cherry petals**, and **Rainy night**).
- **Custom text colour:** Added a text colour option inside **Your own colours**.
- **Panel theming:** The comments panel, video page, tab bar, and video cards now let your background gradient or picture show through. An opacity slider ranges from **Clear** (fully transparent) to **100%** (solid panel colour). All other areas—including Settings, channel, and playlist pages—remain standard.
- **Posts interactions:** Added a **Like** button (tap again to unlike) and interactive poll voting with result bars and percentages once you vote.

![Screenshot](https://raw.githubusercontent.com/Suhareb/Su-Tube/main/docs/screens/Screenshot_20261208-002539~2.jpg)

### Improved

- **Shorts grid:** Titles and view counts now sit at the bottom of each thumbnail over a dark fade.
- **Video page:** **More videos** now uses the same wide-thumbnail cards as the home feed across both phone and tablet layouts.
- **Translation:** Background downloads have been removed; the second caption language only translates if its language model is already downloaded on your phone. Comment translation is no longer remembered across videos and resets to off for each new video until you choose a language.
- **Subscriptions Shorts filter:** Now displays the same two-column grid with thumbnail titles as the Shorts tab. Tapping a Short opens Shorts directly at that video.

### Fixed

- **Post comments ("none could be read"):** The loader now checks both the post's own page and its web page, tries every available comment loader on each, and follows empty first pages onward. If loading still fails, the error message now includes a short reason you can share for debugging.

**Full Changelog**: https://github.com/Suhareb/Su-Tube/compare/v1.21...v1.22

# \## v1.21

# 

# \### New

# \- \*\*Shorts grid:\*\* The Shorts tab now opens as a two-column grid you can scroll through first. Tapping a short opens it in the normal player and no longer jumps into full-screen Shorts. Settings › Shorts has a new "Grid first" switch, on by default. Turning it off brings back the old full-screen Shorts. Shorts opened from a channel page still play full-screen.

# \- \*\*Start TV in history:\*\* Once a TV playlist has played at least two of its videos, those videos show in Library history as one "TV · <first video>" entry saying how many videos were played. Tapping it replays the whole playlist. A TV playlist that played only one video stays a normal history item.

# \- \*\*Post comments:\*\* Every post now shows its top 3 comments under it, wherever posts appear (Posts tab, Subscriptions, channel pages). They look and behave like video comments. "Show more comments" opens a window with all of them and the box to write one. When a post has fewer than four comments and you're signed in, the row reads "Add a comment" instead.

# \- \*\*Auto chapters label:\*\* the chapter list now reads "Chapters (auto generated)" when the chapters were generated, on the phone and the TV view. Chapters from the creator or YouTube keep the plain "Chapters" title.

# \- \*\*Gemini chapters:\*\* Settings › Captions \& Dubbing has a new "Gemini API key" field. With a key, Gemini writes chapters for videos that have none, with proper short titles. Without a key, or if Gemini fails, the chapters are made on the phone as before. With a key, the video's captions are sent to Google, and the setting says so. The key is stored on the phone in plain app storage.

# \- \*\*GIFs in comments:\*\* GIF links in any comment now show as animated pictures under the text, in video comments, Shorts, post comments and the notification window. The comment box has a new GIF button that opens a GIPHY picker with trending GIFs and search. Picking one adds its link to your comment. The picker needs your own GIPHY API key, set in the same Settings page. Without a key, the button tells you where to add it.

# 

# \### Improved

# \- \*\*Switching accounts:\*\* any playing or mini-player video is closed before the switch, so it can't land in the other account's watch history.

# \- \*\*Reply and like notifications:\* The comments window already existed, and I changed two things. A comment you were liked on is now highlighted too; before, only replies were. I made the lookup of which comment a notification is about more robust. If a notification had no comment link, it used to open the video instead.

# 

# \## v1.20

# 

# \### New

# \- \*\*Start TV.\*\* A button next to Playlist on the video screen lines up YouTube's own Mix for the video and plays on and on, great for music.

# \- \*\*Auto chapters.\*\* Videos with no chapters get some worked out on your phone from their captions, shown in the bar and the chapter list. Creator or YouTube chapters always replace them.

# \- \*\*Translate comments\*\* into a language you pick (the translate button in the comments header). It's done on your phone; a language is a one-time download of about 30 MB.

# 

# \### Improved

# \- The mini-player now closes with a swipe down only when it already sits at the bottom; higher up, the swipe just carries it down. Opening the player is a tap (no more swipe up).

# 

# \### Fixed

# \- Captions that wouldn't load ("couldn't load these captions") work again.

# 

# \## v1.19

# 

# \### New

# \- \*\*Dubbed audio.\*\* When a video has other audio languages (a creator's dubs, YouTube's auto-dubs, audio description), an Audio button lets you switch, and the video carries on from the same spot. Find it under ⋮ in the player bar, next to speed on the video, or in fullscreen. Videos always start in their original language unless you pick a language in \*\*Settings › Captions \& Dubbing › Audio track\*\*. YouTube's AI auto-dubs are only picked for you if you allow them there. Videos with a single audio track look and sound exactly as before.

# \- \*\*Su Tube animates.\*\* The name at Home's top left plays one of seven short animations when Home opens, and again every 30 minutes while the app stays open.

# \- \*\*Search inside playlists\*\*, Watch later and Liked included, with Videos / Shorts / Music / Podcasts filters.

# \- \*\*Search types.\*\* Search results can be narrowed to Videos, Shorts, Music, Podcasts, Live or Posts.

# \- \*\*Search a channel.\*\* The search button on a channel's page looks through its videos, shorts, posts, music, podcasts and livestreams.

# \- \*\*Translate comments\*\* into a language you pick (the translate button in the comments header). It's done on your phone; a language is a one-time download of about 30 MB.

# 

# \### Improved

# \- With the playback pill, opening the comments brings the on-video buttons back on the video; closing them puts things back.

# \- Playlist thumbnails at the bottom of Library are much bigger.

# 

# \## 0.5.114

# 

# \### Fixed

# \- Skipii no longer closes by itself when you open it again after leaving it with Back.

# 

# \## 0.5.113

# 

# \### New

# \- \*\*Swipe to adjust brightness\*\* and \*\*Swipe to adjust volume\*\* in \*\*Settings › Playback\*\* (#62, thanks @sushi1579). Turn either one off if you set it off by accident; that side of the fullscreen video then works like the middle (swipe down to leave fullscreen). Both stay on unless you change them.

# 

# \## 0.5.112

# 

# \### New

# \- \*\*Android TV and Google TV.\*\* Skipii now shows up in your TV's apps and works with the remote. Pages have the tabs down the left and four videos a row; the focused card lifts so you always know where you are. Videos play across the whole screen: press any button for the controls, ◀ ▶ to skim with a preview of where you'll land, OK to pause, ▼ for More videos, and the side panel for captions, speed, quality and chapters. Shorts change with ▲ ▼.

# \- \*\*Live activity\*\* in \*\*Settings › Playback\*\*. Turn it on and leave Skipii while a video plays: its controls (−10 s, play/pause, +10 s), the thumbnail and a progress bar sit at the top of your notifications and on the lock screen, and a chip in the status bar counts down the time left. Tap it to go back to the video. Needs Android 16 QPR1 or later (Pixel, One UI 8); the usual media controls stay as they are.

# 

# \### Improved

# \- AMOLED is now a switch in \*\*Settings › Appearance\*\* instead of a fourth mode. Turn on \*\*AMOLED black\*\* and dark mode is pure black, whether you picked Dark or System (when your phone is dark). If you used AMOLED before, you're on Dark with the switch on.

# 

# \## 0.5.109

# 

# \### New

# \- \*\*Crash report\*\* in \*\*Settings › About\*\* (#55). If Skipii closes by itself, open it again, tap Crash report and paste what it shares into a GitHub issue. It says what went wrong and how Android closed the app, with your phone's model and Android version, and nothing about your account or what you watched. Settings › About says "Crash report saved" after a crash.

# 

# \## 0.5.108

# 

# \### Improved

# 

# \- Flex mode on a Galaxy Z Flip: the controls under the fold no longer squeeze into slivers. Play and skip are bigger, and the other buttons get a row of their own with their names in full.

# \- Flex mode: buttons that are on (captions, a changed speed, audio only) are now a soft tint instead of a bright fill, so play stays the one that stands out.

# 

# \### Fixed

# 

# \- Tablets held upright now show videos two to a row, instead of one huge card across the screen.

# 

# \## 0.5.106

# 

# \### New

# \- Channel pages look like YouTube's (#53, thanks @usa2525-code). Tabs for \*\*Home\*\*, \*\*Videos\*\*, \*\*Shorts\*\* and \*\*Playlists\*\* sit under the profile and stay at the top as you scroll. Home shows the channel's featured video and its own rows (latest uploads, playlists, featured channels), each with See all. Videos can be sorted Latest, Popular or Oldest.

# \- Tapping a short on a channel plays it in Shorts, and swiping goes through that channel's other shorts. Back takes you to the channel again, and your Shorts feed is where you left it.

# \- A channel's playlists open even when you're signed out.

# \- Drag along a short's progress bar to go anywhere in it (#44, thanks @ganapathi-subramanian). The bar thickens under your finger and the time shows above it; a tap on the bar jumps there.

# \- \*\*Not interested\*\* and \*\*Don't recommend channel\*\* in the long-press menu of the videos YouTube recommends you when you're signed in (#16, thanks @RaulKong878). The video, or every video from that channel, leaves your feeds at once, and YouTube learns from it.

# \- Choose how far a double tap and the back / forward buttons jump, from 5 to 30 seconds in steps of 5, in \*\*Settings › Playback\*\* (#36, thanks @jm11x). The buttons show the number you picked.

# \- Music plays at normal speed even when you keep a speed for every video, and the next video that isn't music is back at your speed (#35, thanks @risingsword). You can turn this off in \*\*Settings › Playback\*\*.

# \- \*\*Keep chapters open\*\* in \*\*Settings › Playback\*\* (#46, thanks @Suhareb): picking a chapter leaves the list open, so you can jump from one chapter to the next.

# \- \*\*Picture-in-picture when you leave\*\* in \*\*Settings › Playback\*\* (#42, thanks @ganapathi-subramanian): go home while a video plays and it keeps playing in a small window. Off unless you turn it on.

# 

# \### Improved

# \- When YouTube asks to confirm you're not a bot, the player now says what usually fixes it (turning airplane mode on and back off) and has an \*\*Open in YouTube\*\* button that opens the video in YouTube's app from where you were, next to Try again.

# \- Subscriptions opens faster. Your subscriptions are loaded in the background once Home is in, and the row of channels at the top is there right away instead of appearing a few seconds after the videos.

# \- Subscriptions shows your channels' videos newest first, in the order they went up. YouTube's own "Most relevant" picks no longer sit at the top (#50).

# \- In Settings, the option picked in a row of choices (like Player controls or Skip back and forward) is now filled in with your theme's colour, so it's easy to tell which one is on.

# \- The progress bar in Shorts sits just above the buttons, under the title, where it's easier to see (#48, thanks @Suhareb).

# 

# \### Fixed

# \- On a Galaxy Z Flip's cover screen, videos no longer get stuck in full screen. The player opens normally there, and the full screen button goes in and out again.

# \- Tapping a channel at the top of Subscriptions now opens it (#37, thanks @Rooknee56, and #32, thanks @ganapathi-subramanian).

# 

# \## 0.5.99

# 

# \### New

# \- Double tap a short to like it, as on YouTube (#47, thanks @Suhareb). A thumbs up pops out just above where you tapped, clear of your finger, with a burst of confetti; keep tapping for more. A double tap never takes a like away, and a single tap still pauses.

# 

# \### Fixed

# \- Liking a short (double tap or the like button) works the moment it comes on screen. It used to do nothing for about two seconds after each swipe.

# \- Closing the comments brought the player's controls back with their top half cut off for a moment. They now come back whole.

# 

# \## 0.5.94

# 

# \### Fixed

# \- On near-square phones like the Unihertz Titan 2 Elite and other keyboard phones, fullscreen no longer turns the screen sideways. The video fills the screen the way you're holding it, and you can still turn the phone sideways for landscape.

# 

# \## 0.5.93

# 

# \### New

# \- Tablets and foldables get a layout of their own. On a wide screen the tabs move to a rail down the left, feeds become grids, and the mini-player waits in the corner.

# \- Watching on a tablet: the video, its details and the comments scroll together on the left, and More videos stays in its own column on the right, with filters for the channel's own videos and the rest.

# \- On an open Galaxy Fold or Pixel Fold the video runs across the top, the details and comments sit on the left page, and More videos on the right. The playback controls stay centred, as on a phone.

# \- Stand an open foldable half open on a table and the video takes the top half while the controls lie on the bottom half on pure black, with a strip of preview frames you drag across to jump anywhere.

# \- Shorts on a big screen play as big as the screen allows, never cropped, with the title and buttons beside them, and the comments open beside the short. On Home they're a single card, not a shelf.

# \- Settings on a big screen shows its categories on the left and the one you pick on the right.

# \- Home shows YouTube's categories (All, Music, Gaming and more) at the top, on phones too (#35, thanks @risingsword).

# \- Zoom to fill in fullscreen, as in YouTube's app: pinch out on the video to fill the whole screen (the edges are cropped), pinch in to see it whole again. A pinch counts for that video only. To have every video fill the screen, turn on Settings › Playback › Zoom to fill in fullscreen (#41, #43, thanks @ganapathi-subramanian and @risingsword).

# 

# \### Improved

# \- Tablets and open foldables are no longer held in portrait: turn them any way you like.

# 

# \### Fixed

# \- Live streams no longer show up in Home, Subscriptions, channels or playlists. Skipii can't play them yet, so they only led to an error (search already left them out).

# \- Foldables: folding or unfolding keeps you where you were. The same video or short carries on playing, on the same page, instead of starting over on Home.

# \- Galaxy Z Fold: a video no longer gets stuck sideways in fullscreen on the cover screen after you fold the phone. The screen you switch to follows how you're holding it.

# \- Coming back to the app while a video plays in the background now loads that video's comments again.

# 

# \## 0.5.84

# 

# \### New

# \- A real Settings page. Tap your profile picture (or the person icon) at the top of Home, Subscriptions or Library. Search finds any setting, and tapping a result takes you straight to it. Audio only, SponsorBlock, Shorts and Keep speed switch on and off right from the top of the page. Everything else sits in categories: Playback, Captions, SponsorBlock, Shorts, Appearance, Language, Notifications, About and your account.

# \- Notifications lists every channel whose bell is on, so you can turn bells off in one place.

# \- About shows your version and checks for an update when you tap it.

# \- Say hi to the developer from the bottom of Settings: Instagram, Threads, X, or an email.

# 

# \## 0.5.80

# 

# \### New

# \- Skipii in your language: Spanish, Portuguese, French, German, Italian, Indonesian, Turkish, Vietnamese, Russian, Arabic, Hindi and Japanese. It follows your phone's language; pick another in the new Language card at the top of the account sheet (on Android 13 and later also in Settings › Apps › Skipii › Language). Views, subscriber counts and "3 days ago" are written in your language too. Videos, titles and comments stay as their creators wrote them.

# 

# \## 0.5.78

# 

# \### Improved

# \- Captions show like YouTube's: two whole lines at a time, switching straight to the next two as they're said, instead of one word at a time.

# \- The captions button turns captions on with one press; the list it opens is there to pick another language.

# \- The two caption lines sit together in one box, with no gap between them.

# 

# \## 0.5.75

# 

# \### New

# \- Captions. Every track a video has (the creator's, other languages, auto-generated) in ⋮ › Captions in the player's bar, or the CC button on the video and in fullscreen. Auto-generated captions appear word by word as they're said.

# \- Captions in any language, translated on your phone when the video doesn't have yours (a one-time download of about 30 MB per language, then it works offline).

# \- Captions turn themselves on when a video isn't in your phone's language. Change that, their look (Skipii, Classic, Outline or Android's own caption settings) and their size in the new Captions card in the account sheet.

# \- Transcript: every line of a video's captions, under the video like the comments. The line being said lights up as it's said, tap any line to jump there, and search finds a word.

# \- The bell. Once you're subscribed, a bell sits next to Subscribed (on the video, the channel page and the Shorts channel card). Turn it on and Skipii sends a notification for every new video from that channel; tap one to play it. It's your YouTube account's own bell ("All"), so channels you've already belled in the YouTube app show up within a day, and turning it on here turns it on there.

# 

# \## 0.5.74

# 

# \### New

# \- Hold a finger on the right side of the video to play at 2×, in portrait and fullscreen. Let go and it goes back to the speed it had (a paused video plays while held, then pauses again) (#11, #26, #32, #36, thanks @usa2525-code, @hpqs2024-sys, @ganapathi-subramanian and @jm11x).

# 

# \### Improved

# \- Save to playlist opens to the same height as the comments, just under the video, in one smooth motion, and scrolls inside.

# \- The player's Save (Watch later) button is gone: Watch later is the first row of Playlist.

# \- Picking a playlist animates (the check pops in), "Saved to …" shows right over the list, and the video above stays bright while it's open.

# 

# \## 0.5.69

# 

# \### Fixed

# \- In fullscreen, Speed opens a small list of speeds under its button, like Quality, instead of a sheet over the whole video. "Every video" at the bottom keeps the speed for every video (#31, thanks @nsk-47).

# \- Swiping the video down to the mini-player with the comments open now takes the comments along and closes them, instead of leaving them open over the mini-player (#33, thanks @BaooRaami).

# 

# \## 0.5.68

# 

# \### New

# \- Tapping Update now shows what's new in the update first, with the Update button under the list (#30, thanks @usa2525-code).

# \- Player controls can sit on the video instead of the playback pill (account sheet → Player controls). On the video, the buttons look like the pill's with a round play button, and the video's bottom edge is the progress bar: drag its dot to scrub, with a preview of where you'll land (#28, thanks @BaooRaami).

# 

# \### Improved

# \- Fullscreen's controls match the new look: round play button, pill-style buttons, and a slimmer progress bar with gaps between chapters.

# \- Thumbnails in the feeds are wider, closer to the screen's edge (#27, thanks @nsk-47).

# \- On narrow phones the channel name gets its own line, so views and upload time are no longer cut off (#27, thanks @BaooRaami).

# 

# \### Fixed

# \- In fullscreen, Quality opens a small list under its button instead of a sheet over the whole video (#25, thanks @nsk-47).

# 

