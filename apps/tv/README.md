# Zylo for Android TV

A standalone native app for Android TV / NVIDIA Shield. No server: it talks to TMDB, your Stremio addons and your debrid service straight from the TV. Visual direction: *Zylo – Design System & Android TV UI Guidelines* and the concept image.

Zylo uses the Trakt API but is not endorsed or certified by Trakt. See the [privacy policy](../../PRIVACY.md).

## Connecting your services

Everything is set up on the TV, under **Settings** (the gear in the top bar). A new install walks you through the main ones. Typing is easiest with the Google TV app's keyboard on your phone, and anything long (addon links) can be sent from your phone instead.

| Service | Needed? | Where in Zylo | Where to get it |
| --- | --- | --- | --- |
| **TMDB** | Yes: all film and TV details, artwork and trailers | Settings › Integrations › TMDB | Free account at [themoviedb.org](https://www.themoviedb.org/signup) › Settings › API › create a key, then copy the 32-character **API Key** |
| **fanart.tv** | Optional: title logos and clean artwork | Settings › Integrations › fanart.tv | Free account at [fanart.tv](https://fanart.tv) › your profile › API key (personal key) |
| **Trakt** | Optional: history, progress, watchlist, lists, ratings, Calendar, Wrapped | Settings › Integrations › Trakt | Create an app at [trakt.tv › Settings › Your API Apps](https://trakt.tv/oauth/applications) (Redirect URI: `urn:ietf:wg:oauth:2.0:oob`), paste its **Client ID** (not the secret), then sign in with the code shown at [trakt.tv/activate](https://trakt.tv/activate). Each profile signs in separately. |
| **AniList** | Optional: anime progress and lists | Settings › Integrations › AniList | Create a client at [anilist.co › Settings › Developer](https://anilist.co/settings/developer) with redirect URL `https://anilist.co/api/v2/oauth/pin`, paste the **Client ID**, scan the QR code on your phone and paste back the token it shows |
| **MyAnimeList** | Optional: anime progress and lists | Settings › Integrations › MyAnimeList | Create an app at [myanimelist.net/apiconfig](https://myanimelist.net/apiconfig) (type: *other*, any redirect URL such as `http://localhost`), paste the **Client ID**, scan the QR code and paste back the address the page lands on |
| **TorBox** | One debrid service to play torrent sources | Settings › Debrid Services | API key from [torbox.app/settings](https://torbox.app/settings) |
| **Real-Debrid** | As above | Settings › Debrid Services | API token from [real-debrid.com/apitoken](https://real-debrid.com/apitoken) |
| **Premiumize** | As above | Settings › Debrid Services | API key from [premiumize.me/account](https://www.premiumize.me/account) |
| **Stremio addons** | For sources and subtitles | Settings › Addons › Add from Phone (scan the QR code and paste) or type the link | Configure the addon on its own website (OpenSubtitles, for example), then copy its install link (the one ending in `manifest.json`) |
| **Syncler packages** | Optional, more sources | Settings › Addons, same as above | A Syncler Express package or vendor link |
| **Plex** | Optional: your own library as a source | Settings › Media Servers › Plex | Sign in with the code shown at [plex.tv/link](https://plex.tv/link); your server is found automatically |
| **Jellyfin** | Optional: your own library as a source | Settings › Media Servers › Jellyfin | Your server's address, username and password |
| **Live TV (Xtream Codes)** | Optional | Settings › Live TV | The server address, username and password from each provider (or paste their M3U link and Zylo reads them from it). Add as many providers as you have: they show as one guide |
| **Better TV guide** | Optional | Settings › Live TV › Better Guide | Nothing to sign up for: choose your regions from the free [epgshare01](https://epgshare01.online) guides |

Needs nothing from you: sports fixtures (ESPN), Skip Intro times (IntroDB, AniSkip), Time Machine's music and news (Wikipedia), updates (this repository).

**Profiles and PINs:** Settings › Profiles. Each profile has its own history, lists, sign-ins and picture; set a kids profile's rating limit, and give grown-up profiles a 4-digit PIN.

**Your keys stay on the TV.** Zylo has no server: keys and sign-ins are stored in the app and only sent to the service they belong to.

## Features

### Watching
- **Home** with a featured hero (its trailer plays once you're in it, not while you're in the top bar; a new set of titles every 4 hours), Continue Watching (where you stopped plus the next episode of every series you're watching), Starting Soon and On Live TV Now, My List, your Trakt watchlist and recommendations, Because You Watched / Because You Liked, Comfort Rewatch, Under 90 Minutes, Hidden Gems, Something Different, **Top 10 Films Today** and **Top 10 Series Today** (ranked, with the big outlined numbers), and top rated rows.
- **Previews:** the row you're in grows, and the poster you're on opens into a wide still with its logo, what it is underneath; rest on it and a muted trailer plays.
- **Rows** keep the focused title at the left; the row you're on sits in the middle of the screen; Up and Down keep your position; every row ends in **Show More**.
- **Movies, Series and Anime** grids with Popular / Top Rated / New and genre filters. Anime series live only in the Anime section. **Show anime** (Settings › Playback, per profile) off hides the section and keeps anime out of every row and search.
- **Title pages:** Play / Resume (which picks a source or opens the list, as set in Settings › Playback), My List, Mark as Watched; the trailer plays behind the page; Episodes, Overview, Cast & Crew and More Like This tabs; thumbs up or down.
- **My Lists:** chips across the top switch between views, each its own set of rows: **Series** and **Films** (your Trakt watchlist, library and watch history, then Trakt's trending, popular and most watched this week / month / year / all time), **Your Lists** (Zylo's My List, then your Trakt lists in your Trakt order and the lists you've liked), **Featured** (Trakt's most-liked public lists) and **Anime** (AniList / MyAnimeList, when connected). Rows load as you reach them, from copies kept on the TV that are fetched again only when Trakt says they changed. Hold OK on any title for **See All** (the whole row as a grid) and **Pin to Home**, which puts that row at the top of Home (hold OK there to remove it).
- **Cast & crew pages:** everything a person has been in, with what you've seen ticked.
- **One search** for films, series, anime, your live channels, the TV guide and today's fixtures.

### Playing
- **Sources** from Stremio addons, Syncler Express packages, Plex and Jellyfin, played through TorBox, Real-Debrid or Premiumize. Choose Source shows only what Zylo actually knows about each one, and leaves out files that are plainly for another title (addons sometimes return another show's S01E01).
- **Pick a source for me:** Play picks the best once 1, 3, 5, 10 or 20 sources are found, or never (you always choose). Remembers what played well and prefers the same kind next time. Quality cap (4K / 1080p / 720p) and file size cap (2 to 40 GB). Sort sources by best match, highest quality, largest or smallest.
- **Player:** Media3, controls on OK, Back returns to Choose Source to try another.
- **When a source won't play:** a plain reason (format this TV can't decode, link expired, connection dropped, or a debrid "holding clip" instead of the episode) with **Try Next Source** and **Choose Source**. Failed sources are marked Unavailable, and nothing is saved or sent to Trakt unless the video actually played, so your place is never lost.
- **Skip Intro, Skip Recap and Skip Credits** from IntroDB (and AniSkip for anime).
- **Up Next** with a countdown; the next episode's sources are found during the last few minutes so it starts at once.
- **Pause screen:** paused for a few seconds, the picture dims and shows what you're watching.
- **Subtitles** from addons and the file; size, background and position; move them 0.5 s at a time when they're out of step (press Up); your language turns on automatically. Off means off.
- **Audio language** per profile; **anime audio**: dubs first, or the original Japanese with subtitles.
- **After a film:** a quick thumbs up or down, sent to Trakt as a rating.

### Discover
- **Movie Night Match:** everyone scans a QR code and swipes on their phone; the first film or series you all say yes to wins.
- **Trivia Night:** questions on the TV, A to D on everyone's phones. Rounds include Trailers, Name That Tune (pick the decade or style) and Soundtracks, with real clips, as well as film, TV, anime and general knowledge.
- **Rabbit Hole:** an entertainment web. Jump from a film to its director, cast, composer, genres, franchise and themes, and on from each of those. Back retraces the trail.
- **Deep Cuts:** case files of things almost nobody has seen: acclaimed but overlooked, tiny but brilliant, world cinema, forgotten classics, cancelled series.
- **Franchise Journeys:** Marvel, Star Wars, Alien, Predator, DC, Middle-earth, Wizarding World, Jurassic, Bond, Mission: Impossible, Fast & Furious, Dragon Ball, Attack on Titan, Gundam or any franchise you search for, in recommended, story or release order, with spin-off series and what's coming.
- **Double Feature:** two films that belong together (same director, original and remake, two sides of a subject, light then dark), with a name and the reason.
- **Moodboard:** pick a feeling (Rainy Sunday, Late-Night Paranoia, Nostalgic Childhood, Dystopian Future, Psychological Mind Games, Summer Adventure, Existential Sci-Fi and more), not a genre.
- **Help Me Choose:** *Pick for Me* (a five-question quiz with a slot-machine reveal, trailer and re-roll) or *This or That* (two at a time; it learns what you're drawn to until one is left).
- **Watch Challenges:** curated lists such as the 10 greatest sci-fi films, 7 days of horror, Nolan, Kubrick, Tarantino, Ghibli and Pixar, ticked off automatically from your history (Trakt included). Eight are on the go at once; finish one and it moves to Completed while a new one takes its slot, dealt from Trakt's popular public lists once Zylo's own run low.
- **Time Machine:** any year from 1950: its biggest films, TV, anime, faces, music and news, and hidden gems.
- **Blind Date:** a film picked for you with only clues. Commit, then it's revealed.
- **Calendar:** new episodes and films over the next four weeks, with reminders on the day.
- **Zylo Wrapped:** your year from Trakt: hours watched, films, episodes, biggest binge, top genres, busiest month.

### Live TV
- **Xtream Codes** providers (one or several, shown as one guide) with categories, a programme guide, favourites (hold OK on a channel), reminders and catch-up. Settings › Live TV shows when an account expires soon, renames providers, and refreshes channels on demand.
- **Tidy categories:** country tags ("UK|") are shown small beside the name, with how many channels each holds. Hold OK on a category to hide it, or every category with its tag; hidden ones leave All Channels too and wait under Hidden (or bring them all back in Settings › Live TV). Channel names lose the tag too, and the provider's heading rows ("#### SKY CINEMA ####") are left out.
- **Recent** channels next to Favourites, and **Start on your last channel** (Settings › Live TV).
- **Favourites in your order:** in Favourites, hold OK on a channel to move it up or down, or remove it.
- **One entry per channel, one category per name:** HD, FHD, 4K, HEVC and RAW copies, and the same channel from different providers, become one entry; categories with the same name (an HD and an HEVC pack, or two providers') become one. Names lose their quality labels, and country tags are matched as countries (UK, GB and EN are one; a channel tagged VIP or not at all joins the country that has the same channel). Play starts with the highest bitrate a version's label promises (4K about 16 Mb/s, or 8 on a 1080p TV; RAW, the broadcaster's untouched feed, about 10; Full HD 7; HD 4.5; SD 2; 50/60 fps more, HEVC a little less), and once a version has been measured its real bitrate counts instead; a version that won't start hands over to the next one down at once. Settings › Live TV can turn it off.
- **Programme details:** hold OK on a show for its full description, with Watch, Watch from the Start, Remind Me and Favourite.
- **Choose a version:** hold OK on a channel or a show for every version of it (provider, quality, and the resolution, codec and bitrate Zylo measured when it last played). OK plays that one; holding OK on a version pins it to play first for that channel (again for automatic). The player's hold-OK options have the same list, to switch mid-programme. Versions that didn't start go to the back for half an hour; an off-air slate shows as "No picture when last played".
- **Channel logos from tv-logos** (Settings › Live TV): clean, matching logos from the free [tv-logos](https://github.com/tv-logo/tv-logos) collection, matched by channel name and country; channels it doesn't have keep the provider's logo. A country's list is fetched the first time one of its channels is shown, then kept for a week.
- **Back to Now:** after paging the guide earlier or later, Back (or the Back to Now button) returns to the present.
- **Better guide** from your provider plus free epgshare01 guides, refreshed daily.
- **Player:** Up/Down change channel, Left for the last channel, number keys, OK for the info bar then the channel list (Left there for another category). Hold OK (or Menu) for audio tracks, subtitles, pause and favourite. Play/Pause pauses live TV for about a minute and a half.
- **Drops are handled:** a stream that stalls or drops reconnects by itself (three tries), then moves to the channel's other versions, from any provider, before showing an error. If one provider is down, the others' channels still load.
- **Sports:** fixtures from ESPN with where to watch, matched to your channels from the guide; tap Watch to go straight there.
- Hidden on kids profiles.

### Your accounts
- **Trakt:** watch history, progress and paused titles sync in; playback scrobbles; watchlist, your lists, ratings and Mark as Watched go back up. With Trakt connected, **My List** asks which Trakt list to save to (your watchlist or one of your lists), and title pages get **Add to Library** for your Trakt library.
- **AniList and MyAnimeList:** anime progress moves forward as you watch; their lists appear in My Lists.
- **Profiles** with their own history, lists, sign-ins, languages and **pictures** (17 Zylo character avatars, or your initial); **kids profiles** filtered by rating (U, PG, 12, 15); **4-digit PINs** on grown-up profiles and on Settings from a kids profile.

### Everything else
- **Guided setup** on first launch: TMDB, accounts, debrid, addons, Live TV.
- **Typing:** one Zylo dialog for every key, PIN, link and name: keys are masked (with Show), TMDB keys are checked for length, and any key can be sent from your phone with a QR code.
- **Add addons from your phone:** scan a QR code and paste the link (long links break when typed on a TV).
- **Updates** checked when Zylo opens, downloaded and installed from this repository.
- **Background activity** shown in the top bar (channels, guide, Trakt, update).
- **Back** goes up to the top bar on the main pages, and one step back everywhere else.

Design tokens (colours, type scale, radii, timings) are in `Theme.kt` (`object Z`); `DESIGN.md` describes the visual system and its rules, and `PRODUCT.md` who Zylo is for and what it must keep true. Font: Inter. The mark and wordmark are Alex's artwork (`res/drawable/zylo_mark.xml`, `zylo_wordmark.xml`).

## Build

Needs JDK 17+ and the Android SDK (Android Studio installs both). `./gradlew assembleRelease` (Windows: `gradlew.bat assembleRelease`), then the APK is in `build/outputs/apk/release/`. Ship that one: it's shrunk and optimised by R8 and runs noticeably smoother than the debug build (`assembleDebug`, for development). Tests: `./gradlew testDebugUnitTest`.

Signed with `debug.keystore` (same key as earlier builds), so it installs over them. Install with `adb install -r zylo-tv-release.apk`, or copy it to the Shield and open it with a file manager.

## Not yet

Emby (Jellyfin's API is close, but untested), notifications, sharing, Xtream films and series.

## Built-in keys

Release builds can carry TMDB, Trakt and TheTVDB keys, so nobody has to paste their own (a key someone does paste still wins). Put them in `~/.gradle/gradle.properties`, never in this repo:

```properties
zylo.tmdb=your TMDB API key (32 characters) or read access token
zylo.trakt=your Trakt app's Client ID (not the secret)
zylo.tvdb=your TheTVDB project API key (a licensed one: no subscriber PIN)
```

Anyone can pull these out of the APK, which is normal for these services. If one is abused, revoke it on the service's site and build again. Without a TVDB key, the episode order picker is hidden.

## Sources and content

Zylo comes with no addons, channels, playlists or content. It plays only the sources you add yourself, and you are responsible for having the right to watch them.
