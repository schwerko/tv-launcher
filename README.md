# TV Launcher

A clean home screen for a Google TV / Android TV box: every installed app in one grid, a clock,
the date, current weather, and an optional "up next" line from your calendar. No ads, no
recommendations, no accounts.

## Features

- All apps in a grid, sorted A–Z, using each app's TV banner (falls back to its icon).
- D-pad navigation with a highlight ring and scale-up on focus.
- Your own order and folders (2.0): long-press (or the Menu button) on a tile and choose Move, then
  use the arrow keys and press OK to put it down; "Move to the front" does the common case in one
  step. "Add to a folder" groups apps under one tile that shows what is inside; long-press a folder
  to move, rename or remove it. New apps join at the end. The same menu hides an app, opens its
  info page or uninstalls it. Settings › "Choose apps to show" is a checklist for hiding many at once.
- Clock and date, respecting the box's 12/24-hour setting.
- Weather from Open-Meteo (free, no key) for a city you type in Settings; until you do, it uses
  the city of the box's time zone (e.g. "America/Phoenix" → Phoenix). Nothing about the box's
  network or location is sent anywhere. Today's sunrise and sunset for that city are shown
  under the conditions.
- Calendars with a name and colour each (2.0): on the phone setup page write one calendar per
  line, a short name and then its link ("Mia https://…"); each gets a colour, shown as a dot on its
  event cards, and the name is printed beside the day. The last card of the row, and the "Full week"
  button on an event's details, open the week at a glance: seven columns from today, each event a
  chip in its calendar's colour. The home screen itself keeps the one slim row.
- Calendar: paste one or more private ICS feed URLs, separated by spaces (Google Calendar:
  Settings → the calendar → "Secret address in iCal format", one per calendar; Outlook:
  Settings → Calendar → Shared calendars → Publish → ICS link). Shows one card per event for the
  coming 7 days in a row that scrolls sideways, merged across all feeds (a meeting that is in
  several of them shows once), with recurring events and their moved or cancelled dates handled;
  events stay until they end. Press a card for the time span, location and description. Outlook's Windows time-zone names are translated.
- Background slideshow, cross-fading every 10 minutes, from one of three sources chosen under
  Settings › Background: Wikimedia Commons' pictures of the day (free licences, no key; the
  last three months' landscape-format photos), Unsplash (paste an access key from
  unsplash.com/developers; photos are credited "Photo by … on Unsplash" as its API terms
  require), or your own images (paste one or more image URLs). A dark overlay keeps text
  readable and the photo's author and licence are shown bottom right, as free licences
  require. (Version 1.0 used Bing's daily photo; that setting is migrated to Wikimedia Commons.)
- Screensaver: a full-screen slideshow from the same source as the background (Commons when the
  background is plain dark), with captions, credits, a clock, a slow zoom and a cross-fade
  every 20 seconds. Make it the box's screensaver with:

  ```bash
  adb shell settings put secure screensaver_components com.azura.tvlauncher/.SlideshowDream
  ```

  It starts after the box's idle timeout (10 minutes by default). To be able to go back, note
  what the box uses first, since the name of Google's own screensaver differs between devices
  (on the Google TV Streamer it is not the `dreamx` component older guides give):

  ```bash
  adb shell settings get secure screensaver_components
  ```

  and put that value back with `settings put secure screensaver_components <value>`. The box's
  own Settings › System › Ambient mode (or Screensaver) screen restores it too.
- Cielo mini-split control: a card next to the clock with power, temperature up/down, a cool/heat
  toggle (Cielo's API silently ignores "auto" on Breez units, so it isn't offered) and fan speed, plus room temperature and humidity. With several units, press the unit's name to
  switch between them; the launcher remembers the last one shown. Uses Cielo's official Connect API: get an API
  key at home.cielowigle.com (menu › Home Assistant) and enter it under Settings › Cielo AC.
  A key signs in only once, so the app keeps the token it receives; if you ever reinstall from
  scratch (or clear the app's data), revoke the key and generate a new one (3 per month).
- Mitsubishi Comfort air conditioners (Mitsubishi Electric mini-splits with the Kumo Wi-Fi
  adapter, managed in the "Mitsubishi Comfort" app): the same air-conditioner card. Settings ›
  Mitsubishi Comfort AC › "Sign in and set up units" (or the phone setup page) asks for the
  Comfort account email and password once. The TV signs in to Mitsubishi's Kumo Cloud V3 service
  and lists the indoor units. Where the cloud still hands out a unit's local-control key, that
  unit is controlled directly on the home network (signed `PUT /api?m=<token>` requests, the
  protocol of [pykumo](https://github.com/dlarrick/pykumo), MIT). Mitsubishi no longer hands those
  keys out for newer accounts, so such units are controlled through the cloud instead, exactly as
  the Comfort app does: status from `GET /v3/devices/{serial}`, commands to
  `POST /v3/devices/send-command` (documented by
  [ventz/kumo-cloud-v3-api-comfort-client](https://github.com/ventz/kumo-cloud-v3-api-comfort-client),
  MIT). The password is never stored; the TV keeps the account's refresh token, which renews itself
  on use (about 30 days without use and it asks for a new sign-in). Press the unit name to switch
  units; power, temperature (°F or °C, half-degree steps), mode (cool, heat, dry, fan, auto as each
  unit supports) and fan speed, with room temperature and, when reported, humidity. When
  Mitsubishi units are set up they take the card over from Cielo.
- Now playing: while Spotify, YouTube or any other app is playing or paused, a card shows the
  track, artist and album art with previous / play-pause / next buttons; press the title to
  jump into the app. It reads the device's media sessions, which Android only allows for apps
  with "notification access" (notification contents are never read). Phones and tablets have
  the switch under Settings › Apps › Special app access › Notification access (the launcher's
  Settings › "Now playing card" opens it); Google TV hides that screen, so grant it once:

  ```bash
  adb shell cmd notification allow_listener com.azura.tvlauncher/.MediaListener
  ```

- News, watched rather than read: Settings › "News (opens in YouTube)" offers a few
  well-known sources (BBC, NPR, The Guardian, The New York Times, Al Jazeera, ESPN, Ars
  Technica) to tick, or any RSS/Atom URL. Their headlines fill a row that scrolls sideways;
  pressing one opens a YouTube search for that story, so the TV plays the coverage instead
  of showing an article. A YouTube channel link works as a source too (its latest videos
  appear with thumbnails and play directly), but YouTube's channel feeds answer only
  intermittently, so the last good result is cached and a channel with nothing cached gets
  a single card that opens the channel. Refreshes every 30 minutes.
- What's on tonight: once a day the Ask assistant (whichever of Gemini or Claude is configured)
  writes three short lines, one live event or game, one new streaming pick and one classic,
  shown on a "Tonight" card. Press it for the full lines, "▶" buttons that open the titles in
  your streaming apps, "Ask again" and "Ask more". With Gemini (no live web) the first line is
  a best guess from memory; with Claude it comes from a web search. Turn the card off under
  Settings › "What's on tonight card". Settings › "Tonight interests" is a checklist (sports,
  films, series, documentaries, comedy, science fiction, …) folded into the daily question so
  the picks match your taste; changing it asks again. Costs one assistant question per day.
- Home Assistant: a row of chips for lights, switches, fans, covers, scenes, scripts and sensors
  from your own Home Assistant server. Settings › Home Assistant asks for the server address
  (e.g. `http://homeassistant.local:8123`), a long-lived access token (Home Assistant › your
  profile › Security › "Create token"; on a TV, type it with `adb shell input text '<token>'`
  while the field is focused) and then which entities to show. Pressing a chip toggles a
  light/switch/fan/cover or runs a scene/script; sensors just show their value. States refresh
  every minute. Plain `http://` to the server on your own network is allowed (the manifest
  permits cleartext traffic for this); everything else the app does is HTTPS. `tools/mock_ha.py`
  is a stand-in server for testing the card without a Home Assistant installation.
- Ask: an "Ask" button in the header opens a panel where you speak or type a question.
  Voice uses the box's own speech recogniser from inside the launcher: press Speak and talk
  towards the remote without pressing its microphone button (that button is wired to Google
  Assistant, which this box reports as unavailable). The first use asks for microphone access.
  Two models are supported, chosen under Settings › "Ask uses":
  - Gemini (default, free): a Google AI Studio key (aistudio.google.com › API keys). The free
    tier has no Google Search grounding, so answers come from the model's own knowledge and
    very recent news may be missing. Uses `gemini-3.5-flash`, falling back to `gemini-3.8-flash`.
  - Claude (paid, live web search): an Anthropic key (console.anthropic.com), `claude-haiku-5-5`
    at low effort with up to two web searches; roughly 1–2 cents a question.
  Any titles the answer names become buttons (the TV edition of each streaming app is used
  on a TV, the phone edition on a phone or tablet). Disney+, Prime Video and YouTube open a search
  for the title directly. Netflix, HBO Max and Apple TV ignore search links, so for those the
  launcher asks the model for the title's own page and opens that (Claude looks it up on the
  web; Gemini answers from memory and may miss); if nothing is found it opens the app's search.
- Set up from your phone: Settings › "Set up from your phone…" shows a QR code, an address such
  as `http://192.168.1.50:8765/` and a 4-digit code. Scan or type the address on a phone (or any
  computer) on the same network and a single page lets you paste the long values: calendar
  links, news sources, background image links, the Gemini, Anthropic, Cielo and Unsplash keys,
  and the Home Assistant address and token. Fields left blank keep their current value; keys
  are never shown on the page. The page is served by the launcher itself, only on the TV's own
  LAN address, only while that screen is open, and saving needs the code (five wrong codes
  close it). The page asks for the code before it shows anything, because the form is pre-filled
  with your current calendar links. Nothing goes through the internet.
- Refreshes automatically when apps are installed or removed.
- Themes (Settings › Theme): "Photo", the original look with background photos in colour, glass
  cards and a blue accent; and "Dark", the same background photos in black and white (plain black
  when the background is set to plain), grey glass cards, white text and white focus rings (the
  weather symbol is drawn in grey too). App banners, album art and the screensaver keep their
  colours.
- The header (clock, air conditioner, weather, Ask, Settings) stays fixed; the rows under it
  (Tonight, Home Assistant, calendar, news, the app grid) scroll beneath it as D-pad focus
  moves, and jump back to the top when focus returns to the header.

## Build

Open the `tv-launcher` folder in Android Studio and run **Build → Build APK(s)**, or from a
machine with a JDK 17 and the Android SDK (platform 36 and build-tools 36, which `sdkmanager`
installs on demand):

```bash
export JAVA_HOME=/path/to/jdk-17 ANDROID_HOME=/path/to/android-sdk
```

```bash
./gradlew assembleDebug
```

The APK ends up at `app/build/outputs/apk/debug/app-debug.apk`. The app targets Android 16
(API 36) and runs on Android 8.0+ (API 26).

### Release build (Play Store bundle)

Release builds are signed with an upload key that lives outside the repository. Once:

```bash
keytool -genkeypair -v -keystore ~/android-toolchain/keys/tvlauncher-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Then create `keystore.properties` next to this README (it is git-ignored, never commit it):

```properties
storeFile=/Users/you/android-toolchain/keys/tvlauncher-upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```

Build the signed bundle:

```bash
./gradlew bundleRelease
```

It lands at `app/build/outputs/bundle/release/app-release.aab`, ready for the Play Console
(see `PLAY_LISTING.md` for the listing text, declarations and store assets, and `PRIVACY.md`
for the privacy policy Play requires). Keep the keystore and its passwords backed up: Play
ties the app to this key, and a lost key means a new app listing. Without
`keystore.properties` the release build type falls back to the debug key so it still builds
locally, but Play will reject such a bundle. Minification is off on purpose (no ProGuard rules
have been written for this app). Bump `versionCode` in `app/build.gradle.kts` for every upload.

The app installs on Android TV, phones and tablets (on a phone or tablet it is a plain app
grid with the clock, weather and calendar, and can be set as the device's home app for a
kiosk-style front screen). `./gradlew bundleRelease -PtvOnly=true` builds a TV-only bundle
instead.

### Play Store files

- `PRIVACY.md`: the privacy policy (Play needs it at a public URL; a GitHub repository renders it).
- `PLAY_LISTING.md`: listing text, permission and data-safety declarations, content-rating
  answers and the adb instructions for users, plus the release checklist.
- `store/`: 512×512 icon, 1024×500 feature graphic, 1280×720 TV banner and eight 1920×1080
  screenshots taken on a Google TV Streamer (the calendar cards come from a demo feed and the
  Home Assistant chips from `tools/mock_ha.py`, not from a real home; the Dark-theme shot's
  background is "San Juan Valley", a CC0 featured picture on Wikimedia Commons).

### Moving a sideloaded box to the Play build

A build installed over adb is signed with the debug key (or with your upload key, which is
not the key Play signs with either), so the Play version cannot be installed over it: Android
refuses to update an app whose signature changes. Uninstall the sideloaded copy first
(`adb uninstall com.azura.tvlauncher`), install from Play, then re-enter the settings. API
keys are only stored on the box and are lost with the uninstall; for Cielo that means
revoking the old key and generating a new one, because a key authenticates only once. The
`pm disable-user` and `set-home-activity` steps below survive the switch.

## Install on the box

1. On the TV: Settings → System → About → tap "Android TV OS build" 7 times to enable
   developer options, then Settings → System → Developer options → USB debugging / Network
   debugging ON.
2. From your Mac (the box and Mac on the same network; find the box's IP under
   Settings → Network):

```bash
adb connect 192.168.1.50:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Make it the home screen

**Without a computer (1.8.0 and later).** On a Google TV, open Settings › "Home button opens this
launcher" (the welcome guide offers it too), read what it does, choose Agree, and switch on
"TV Launcher Azure: Home button" in Android's Accessibility settings. It is an accessibility
service (`HomeButtonService`) that acts only on the Home key and on the appearance of the TV's own
home screen; everything else is passed on. It runs in its own process so a busy launcher can't
delay the remote. During the screensaver, Home opens the launcher underneath and then ends the screensaver with
a Back press, so the TV's own home screen never shows; if the screensaver ignores that, the press
is handed to the system after a moment.
Holding Home
still opens the TV's quick panel (Wi-Fi, sleep timer, settings). Settings › Return to Google TV switches it off again.

**With a computer.** This switches Google's home off completely:


Google TV boxes usually hide the "default launcher" picker. Set it over adb:

```bash
adb shell cmd package set-home-activity com.azura.tvlauncher/.MainActivity
```

Press the Home button on the remote: the new launcher should appear. To go back to the stock
one:

```bash
adb shell cmd package set-home-activity com.google.android.apps.tv.launcherx/.GoogleTvLauncherActivity
```

(If that component name differs on your box, `adb shell cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN` lists candidates.)

On a Google TV Streamer (Android 14) the Home button still opens the stock launcher after
that: Google's launcher declares its HOME entry with priority 2, and Android picks the
highest-priority home before it ever looks at the preference you just set. A sideloaded
app can't outrank it, so the fix is to disable the stock launcher for the owner user:

```bash
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
```

Both are needed: the setup app (`setupwraith`) contains a `RecoveryActivity` that also
registers as a home at priority 1, and its only job is to re-enable Google's launcher. With
only the first package disabled, Home lands on a blank recovery screen. Shell cannot disable
that one component on its own, so the whole setup package has to go. It is only used during
first-time setup and a factory reset re-enables everything.

Undo at any time from the TV with Settings › Return to Google TV, or with:

```bash
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tungsten.setupwraith
```

While it is disabled, the Google TV home, its recommendations and its "For you" rows are
gone; Play Store, Assistant, casting and all apps keep working.

## Settings

Focus the **Settings** button at the top right and press OK:

- Weather location: a city name, or blank for the city of the box's time zone.
- Temperature unit: toggles °C / °F (starts with the one your region uses).
- Calendars: add, name, recolour or remove calendar links (long links are easier from "Set up
  from your phone…" below).
- News (opens in YouTube): tick well-known sources or paste RSS/Atom URLs or YouTube channel links.
- Tonight interests: what you like to watch, for the daily picks.
- Home Assistant: server address, access token, and which entities to show.
- What's on tonight card: on or off (needs a Gemini or Claude key).
- Theme: Photo or Dark.
- Cards and app tiles: Standard, Glass or Clear, for how much of the background photo shows through the
  cards and the app tiles (the highlighted one is always solid)
  (the two see-through levels also lighten the shading over the photo a little).
- Navigation sounds: On or Off. Off silences the click of moving the highlight and of OK inside the
  launcher (home screen, card rows, its menus); other apps and the TV's own screens follow the TV's
  System sounds setting. Android plays the move click itself and gives an app no switch for it, so
  with sounds off the launcher makes each move on its own, to the same place (`NavSounds.kt`).
- Background: plain dark, daily photos from Wikimedia Commons, Unsplash (asks for your access
  key), or your own image URLs (shown in black and white with the Dark theme).
- Ask uses / Gemini key / Claude key: pick the model and paste its key.
- Cielo AC: paste the API key (changing it forgets the old token and unit).
- Mitsubishi Comfort AC: sign in once to set up units, find them on the network again, or forget them.
- Set up from your phone…: the QR-code page for pasting links and keys from a phone.
- Back up or restore (from your phone)…: the same page has "Download backup" and "Restore". A backup
  holds the app order, folders, hidden apps, city, unit, theme, background, news sources, calendars
  and the Home Assistant address and entities. It never holds keys, tokens or passwords.
- Show hidden apps: unhides everything you've hidden.
- Home button opens this launcher: on or off (only on TVs whose own home screen is switched on).
- Welcome guide: the first-launch questions again (city, °F/°C, background, apps, Home button).
- ♥ Support this app…: a QR code to the tip page (`Support.URL`, ko-fi.com/schwerko). Tips are voluntary and unlock nothing.
  It heads the Settings list (the list still opens on the first real setting), and a small "Support" button sits to the
  right of Settings on the home screen. Nothing pops up or reminds. Pressing "I sent a tip" or "Put away" (open to
  everyone; the app cannot tell whether anyone tipped) removes the home button for good and moves the entry to the end
  of Settings. People who bought the app when it was paid never get the home button.
- New and coming up (trial builds only, see NEXT_STEPS.md §6b): recent films and new series on the streaming apps
  that are installed, from TMDB with your own TMDB key. Not in the Google Play version.
- Football this week (trial builds only, see NEXT_STEPS.md §6c): a league's matches for the next seven days in your
  own time, where each is usually shown in the United States, and the whole week as a grid. The Premier League and
  the Championship need no key; a free football-data.org key adds eight more competitions.
- About, credits and privacy: the version, the data credits (Open-Meteo, Wikimedia Commons, Unsplash) and the privacy summary.
- Android settings: shortcut into system settings.
- Choose default launcher: Android's launcher picker, with the computer steps Google TV needs first.
- Return to Google TV: the way back to the TV's own home screen. If it was disabled, this opens
  its system page; choose Enable there, then press Home. No computer needed.

## Licence

MIT, see `LICENSE`. Photos shown by the app keep their own licences (Wikimedia Commons credits, Unsplash terms).
