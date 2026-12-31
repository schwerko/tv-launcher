# What is left to publish TV Launcher (your part)

Everything below needs your accounts or your decisions, so it could not be done for you. In order:

## 1. Keep the upload key safe (5 minutes)

`~/android-toolchain/keys/tvlauncher-upload-key-backup.zip` holds the keystore and its passwords. Put it in your password manager (as an attachment) or an encrypted cloud folder. If it is ever lost, the published app can never be updated again.

## 2. GitHub — done

The code is public at https://github.com/schwerko/tv-launcher (MIT licence). The push token is stored in the macOS keychain, so later pushes are just `git push` from the project folder. The privacy-policy URL for Play is https://github.com/schwerko/tv-launcher/blob/main/PRIVACY.md.

## 3. Google Play developer account — done

Developer account "Schwerko" is approved. The app exists in the console as **TV Launcher Azure** (`com.azura.tvlauncher`, paid). Console link: https://play.google.com/console/u/0/developers/8852856123804392108/app/4975636464627548772/app-dashboard

## 4. Console set-up — dashboard complete (1 Nov 2026)

Done: store listing with all assets, Android TV form factor (opted in), every App content declaration including the IARC content rating, category Tools, contact details, payments profile, price USD 0.99 in 177 countries, closed-testing track "Alpha" with the 1.1 (2) bundle as a draft release and 173 countries (Rest of World, China, Cuba, Iran and Sudan are excluded: paid apps cannot be sold there).

## 5. Left for you

The test track runs 1.1.1 (3); 1.1.2 (5) (app-drawer icon on phones/tablets, app label "TV Launcher Azure") was approved; 1.1.3 (6) (Settings › "Choose apps to show") is live for testers; 1.1.4 (7) (Ask opens the phone editions of Netflix, YouTube, Prime Video and Apple TV when those are what is installed) is in review; 1.1.5 (8) (7-day scrollable calendar row with an event-details dialog) is in review; 1.2.0 (9) adds the Now playing card (media sessions, needs notification access; on Google TV: `adb shell cmd notification allow_listener com.azura.tvlauncher/.MediaListener`); 1.3.0 (10) adds sunrise/sunset, the news-headlines row, the "What's on tonight" card and the Home Assistant row, and makes the page scroll vertically; 1.3.1 (11) keeps the header fixed while rows scroll under it, opens news in YouTube, and adds "Tonight interests"; 1.3.2 (12) lets the rows run edge to edge so nothing is clipped at the sides; 1.4.0 (13) adds Settings › "Set up from your phone…" (QR code → local page for pasting links and keys); 1.4.1 (14) makes the calendar, news and Tonight cards and the Home Assistant chips see-through so the background photo shows, nearly solid when focused; 1.5.0 (15) adds Settings › Theme (Photo or Dark) and fixes the app grid drawing over the rows above it when focus reaches its second row. 1.5.1 (16) gives the Dark theme the background photos in black and white, with grey glass cards. 1.6.0 (17) adds Mitsubishi Comfort (Kumo) air-conditioner control: one cloud sign-in for the units' local keys, then direct control on the home network Mitsubishi no longer hands out local keys for this account, so both units (Living Room, Bedroom) run through Mitsubishi's cloud with a stored refresh token; verified on 7 Nov 2026 by changing the Living Room fan from the TV and back. 1.6.1 (18) fixes laggy navigation with a photo background (found by the closed-test feedback and measured on a Google TV Streamer: ~110 ms a frame down to ~10 ms) by flattening the background photo, theme tint and scrim into one opaque bitmap. 1.6.1 (18) went live in production on 3 Dec 2026. 1.7.0 (19) keeps the cards current while the home screen stays open, handles moved/cancelled/monthly calendar events and duplicates, asks for the code before the phone setup page shows anything, cuts the screensaver from 60 to about 14 frames a second (26% to 8% of a CPU core on the Streamer), adds Settings › Return to Google TV and picks °F/°C by region. Test builds use `-PtvOnly=false` so phone-only testers can install. The tester list "Alpha testers" exists (your own address in it) and the opt-in link is https://play.google.com/apps/testing/com.azura.tvlauncher

1. **Review: approved** on 1 Nov 2026; the closed-testing release is live and the opt-in link works. Because the app is paid, testers would be charged $0.99, so a promotion "Closed test testers" with 50 one-time promo codes exists (Monetize → Promo codes → Download codes), valid 3 Nov 2026 to 31 Jan 2027. Give each tester one code; they redeem it in the Play Store (profile → Payments & subscriptions → Redeem code) and then install free.
2. **Testers: done via Testers Community (2 Nov 2026).** The $15 Starter plan (15 testers, 14 days + buffer, refund if production access is refused) was bought and the app submitted; its dashboard at testerscommunity.com shows "Day 0 / 16". For it the Alpha track's testers were switched from the "Alpha testers" email list to the Google Group `testers-community@googlegroups.com` (Play allows one or the other per track; that change is in Google's review queue), and because the app is paid a one-off $0 sale "Closed test free period" runs 3–10 Nov 2026 in all 174 countries (Monetize → App pricing → Sales; Play requires 30 days before another sale). Your own address is therefore no longer a tester on the track for the duration; your tablet keeps the installed app, and after production access you can switch the track back to the email list or install from production. If you still want swap-community testers too, `TESTER_POST.md` is ready.
3. **14 days later**: Dashboard → "Apply for access to production". Phones and tablets stay supported in production (decided 1 Nov 2026), so the production bundle is built the same way as the test bundles, just with a higher versionCode.
4. **15% service fee**: the console notification "It's time to enroll for the 15% service fee" is Google's reduced-fee tier for the first USD 1M a year. Enrol under Manage account → Monetization setup; it halves Google's cut.

## 6. Before each later upload

Bump `versionCode` (and `versionName`) in `app/build.gradle.kts`, then `./gradlew bundleRelease` with the environment variables from the README. Commit the change.

## 6b. Plan for 2.0: free, with voluntary tips (decided 28 Dec 2026)

2.0 is to be released as a free app with no ads and nothing to unlock, plus a "Support this app" screen (a QR code to a tip page). Why: paid-upfront launchers get a small fraction of the installs of free ones, paid apps cannot be downloaded in Russia at all, and the free weather service (Open-Meteo) allows its free API only for non-commercial use, with tip jars expressly permitted.

Order of steps, because **paid to free cannot be undone**:

1. 1.8.0 (paid, in review since 28 Dec 2026) goes live. It is the last version that marks buyers on the device.
2. Done 28 Dec 2026: the tip page is https://ko-fi.com/schwerko (Ko-fi, paid out through Stripe, Ko-fi plan set to 0% on one-time tips, memberships and shop off) and its address is in `Support.URL`. Keep the page tips-only: no supporter-only posts, rewards or memberships.
3. Release 2.0 as an update while the app is still paid, and let it reach existing installs (it no longer marks buyers, and thanks the ones 1.8 marked).
4. Only then set the price to Free under Monetize › App pricing, and update the store text ("free, no ads, nothing to unlock"; see PLAY_LISTING.md). Decide this step again on the day: it is permanent.
5. Never tie a feature, badge or message to having tipped. That is what keeps tips outside Play's billing rules (Payments policy FAQ: a contribution that goes 100% to the developer and grants no digital content is a peer-to-peer payment) and inside the non-commercial terms above. Play's policy does not say in so many words that a link to an outside tip page is allowed; this is a reading of it.
6. TMDB (for a "new and coming up" row): its API terms leave it to TMDB whether a free app with a tip jar is commercial. The question was emailed to sales@themoviedb.org on 28 Dec 2026, with a promise that no TMDB feature ships without their agreement. Until they agree in writing, the row stays a trial:
   - The code is in `Releases.kt` and is switched on only by `-Ptmdb=true` (`BuildConfig.TMDB_TRIAL`). A normal build shows nothing and fetches nothing, even with a key saved, and the bundle task refuses the flag.
   - The developer's own TV runs the trial: `./gradlew assembleRelease -Ptmdb=true`, then build the bundle again without the flag before anything goes to Play.
   - Each TV uses its owner's own TMDB key (Settings › Set up from your phone). The key is a secret like the others and is never in a backup.
   - Not yet checked against the real service: whether "coming up" returns anything (TMDB often lists no streaming service for a title before it starts), and how good "new" is (TMDB filters by release date, not by the day a title reached a service).
   - "Coming up" comes from each service's own TMDB network (series are tied to it when announced); it is series only, and only the service's own productions.
   - Netflix, HBO Max and Apple TV ignore a search sent from outside, so a card opens the title's own page where Wikidata lists the service's id for it (looked up by TMDB id at query.wikidata.org; only the ids are sent). First live run: 7 of 12 such titles had one. A title with no link, or not out yet, shows a details panel with a button into the app.
   - Before it could ship: TMDB's approved logo in the credits (only the text notice is there now), and their answer on one shared key versus each user's own.

## 6c. Football this week (a trial, 29 Dec 2026)

A row of a league's matches for the coming seven days, each with where it is usually shown (`Football.kt`). Research behind it: `reports/Sports fixtures and where to watch.md` in the developer's notes.

- Switched on only by `-Psports=true` (`BuildConfig.SPORTS_TRIAL`). Unlike the TMDB row there is no licence obstacle to shipping it: the bundle task accepts the flag. It is held back only until it has been lived with.
- Fixtures without a key come from openfootball (public domain). Only its English leagues carry real kick-off times, so only the Premier League and the Championship are offered that way.
- With the viewer's own free football-data.org key ten competitions are offered. Its terms ask for the credit line shown beside the row, and for the key to stay private, so no key is built in.
- Where-to-watch is a table kept by hand in `Football.LEAGUES` for the United States, 2026-27, shown only on TVs set to that country and worded "usually". Review it every summer: Serie A's US deal ends after 2026-27, and the Premier League is split between Peacock and USA Network match by match.
- Names in plain text only. No club crests or service logos (Google Play's intellectual property policy).
- Next, if wanted: one month of TheSportsDB ($9) to see whether its US listings are good enough to name the channel for each match.

## 6d. Plan for 2.1 (decided 31 Dec 2026; starts after 2.0 is live)

In this order, each one building on the one before:

1. **Colours that can change while the app runs.** The look is 13 named colours (`tl…` in
   `attrs.xml`), fixed when the app is built and used in about 80 places. Make them a palette the
   app applies itself. This alone gives a few more built-in themes and an accent colour picker,
   for everyone, with no Ask key. About 2 to 3 days.
2. **Settings by asking.** In Ask, by voice or typed: "put Netflix first and hide the news row".
   The assistant chooses from a fixed menu of actions (move, hide or show an app; folders; a row
   on or off; theme; card style; weather city; units; football league; film list). The app shows
   what it is about to do, OK or Cancel, applies it, and offers Undo from a snapshot of the
   settings. Never on the menu: keys and tokens, calendar links, the Home button service,
   permissions, backup and restore, tips. Only the sentence leaves the box; app names are matched
   on the box, so no list of apps is sent. Needs the person's own Claude or Gemini key. The
   privacy policy and Play's data form get a line. About 2 to 3 days.
3. **Themes by asking.** "Make me a warm autumn theme": one more action, which fills in the 13
   colours and the card style. The app checks that text stays readable, previews, and can always
   go back to Photo or Dark; a saved theme has a name and is in backups. About 1 to 2 days.

Left out on purpose: background pictures made by AI, and changes to the layout by request.
A possible later step: a few plain commands ("hide Netflix") that work with no key.

## 6a. If the price model ever changes

From 1.8.0 the app notes on the device that it was in use while it was a paid download (`EarlyBuyer.kt`), so a later version can keep everything unlocked for early buyers. Google Play offers no way to look this up afterwards, and paid-to-free cannot be undone. Order matters: a version that no longer writes the note must be the live one **before** the price changes, or every new free download would count as a buyer. A buyer who loses the note (new TV, reset, reinstall) can be given a one-time promo code for the unlock (up to 500 per quarter).

## 7. Optional

- Test the Unsplash background with a real access key (unsplash.com/developers → New application → Access Key, paste under Settings › Background › Unsplash). That code path has not been exercised with a key.
- Try the app on another TV box or an Android TV emulator image at 720p; the layout was verified on the Streamer at four densities but not on a second device.
- When your own box moves to the Play version: uninstall the sideloaded copy first, re-enter keys, and generate a new Cielo key (the old one has already authenticated once). See README "Moving a sideloaded box to the Play build".
