# NzbCast

Stream movies and TV straight from Usenet in a Jellyfin app, with nothing downloaded to disk.

When you hit play, NzbCast searches your Newznab indexers, ranks the results, checks the tracks with `ffprobe`, and
streams the video from your Usenet provider. If a release is dead or missing the audio or subtitle language you want,
it moves on to the next one.

This repo holds the core server (`:server`), frontend contract (`:api`), Jellyfin API frontend (`:jellyfin`), and
runnable app (`:app`). Usenet streaming lives in [usenet-kotlin](https://github.com/carterhudson/usenet-kotlin). It
isn't a real Jellyfin server: everything comes from TMDB, and item IDs encode the TMDB ID, so there's no local media
database to maintain.

What's wired up right now:

- Trending shows, movies, and anime as three libraries, plus genre browsing and filtering, search, and similar titles
- Genres and search load more as you scroll. TMDB can't sort everything, so by default you get the most popular first;
  sorts it lacks (like name or runtime) cover the 100 to 200 most popular matches
- Filtering a library by first letter, played, unplayed, or Favorites, and sorting it by any option Swiftfin offers
  (music and live TV ones go by name)
- Anime shows get their own library, drawn from Crunchyroll, Netflix, Hulu, and Prime Video in your region
- Home suggestions from your watch history and Favorites, filled in with trending titles
- Continue Watching (Resume), Next Up, and removing titles from Resume
- Favorites as My List (favoriting a season or episode favorites its show)
- Played marks for an episode, season, or whole show
- Audio and subtitle language preferences, checked against each release's actual tracks
- Configurable release ranking (max video quality, HDR/Dolby Vision, REMUX, codec, size and age caps, preferred and
  blocked groups), per-series release group clamping, and next-episode search pre-warming

## Supported apps

| App | Status |
|---|---|
| Swiftfin (Apple TV) | Works (what I test on) |
| Swiftfin (iPhone, iPad) | Should work, untested |
| Findroid (Android) | Works (tested on phone) |
| Streamyfin, Jellyfin Media Player | Untested; both direct-play most formats, so they likely just need missing endpoints |
| Infuse | Browsing works; playback untested on Infuse Pro (free tier paywalls HEVC/Dolby) |
| Jellyfin Web, official Android / Android TV, Roku, smart TV apps | Broken: they need server-side transcoding (and the web app needs its frontend files served) |

If you want another app supported, open an issue and include any `Jellyfin API not answered: ...` lines from
`/logs.txt`.

### Limitations

- No transcoding yet. Releases stream as-is (usually MKV with HEVC and surround audio), so the player has to decode
  them natively. Swiftfin and Findroid do; browsers don't.
- One shared profile. Any username works with the server password, and everyone shares one watch history and Favorites
  list.
- No local media, music, photos, or live TV. Real Jellyfin already handles those, and this probably won't.

## Install

You'll need a Usenet provider, a Newznab indexer (API URL and key), and a TMDB API read access token. Extra indexers,
Usenet block accounts (for missing articles), and an OMDb key (for Rotten Tomatoes scores) are optional.

### Ubuntu

Run the installer on an Ubuntu machine (or another apt-based Linux box with systemd):

```bash
curl -fsSL https://github.com/nzbcast-dev/nzbcast/releases/latest/download/install.sh | sudo bash
```

This installs Java 21, `ffmpeg`, Avahi, and `nftables`, sets up the `nzbcast` systemd service, names the machine
`nzbcast` on your local network (override with `sudo NZBCAST_HOSTNAME=myname bash`), and forwards port 80 to 8700.
If `ufw` is active, it opens `8700/tcp` and `5353/udp`.

Open `http://nzbcast.local/settings` in a browser on your network, set a password, then fill in your TMDB, indexer,
and Usenet settings. Saving reloads the server in place. Then connect Swiftfin or Findroid to `http://nzbcast.local`
(`http://nzbcast.local/jellyfin` works too) and sign in with any username and that password.

Run the same `install.sh` command to update (pin a release with `sudo NZBCAST_VERSION=vX.Y.Z bash`). Settings, watch
progress, and Favorites are kept.

To uninstall:

```bash
curl -fsSL https://github.com/nzbcast-dev/nzbcast/releases/latest/download/uninstall.sh | sudo bash
```

Add `-s -- --purge` after `bash` to also delete `/etc/nzbcast`, `/var/lib/nzbcast`, and the `nzbcast` user.

### Mac

You'll need a Mac with Apple Silicon. I've only tried it on macOS 26.5; it's built for macOS 12 and later.

Download [NzbCast.dmg](https://github.com/nzbcast-dev/nzbcast/releases/latest/download/NzbCast.dmg), open it, and
drag NzbCast to Applications. Java and `ffprobe` come with the app.

The app isn't signed with an Apple certificate, so macOS blocks it the first time you open it. Go to System Settings >
Privacy & Security and choose Open Anyway.

NzbCast lives in the menu bar. Choose Open settings there to set a password and fill in your TMDB, indexer, and Usenet
settings, then connect your Jellyfin app to `http://<your Mac's IP>:8700`. Streams stop if the Mac goes to sleep.

To update, quit NzbCast and drag the new version to Applications. To uninstall:

```bash
curl -fsSL https://github.com/nzbcast-dev/nzbcast/releases/latest/download/uninstall-macos.sh | bash
```

Add `-s -- --purge` after `bash` to also delete your settings, watch progress, and Favorites.

### Docker

Releases publish a multi-arch image (`linux/amd64` and `linux/arm64`) to
`ghcr.io/nzbcast-dev/nzbcast:latest`. It bundles Java 21 and `ffmpeg`, runs as UID/GID `1000`, exposes port
`8700`, and includes a `/health` check.

Using the included [docker-compose.yml](docker-compose.yml):

```bash
docker compose up -d
```

Open `http://localhost:8700/settings` (or the host's IP) to finish setup, then connect your Jellyfin app to
`http://<host>:8700` (`/jellyfin` works too). If you reach the container through a custom hostname instead of an IP
or `localhost`, add it to `NZBCAST_HOSTNAMES`.

### Manual install (macOS, Windows, other Linux)

Download `nzbcast-server.zip` or `nzbcast-server.tar.gz` from the latest release. You'll need Java 17+ and `ffprobe`
(`ffmpeg`) on `PATH`. Extract it and run `bin/server` (or `bin\server.bat` on Windows). It listens on port `8700`.

## Keep it on your home network

Until you set a password at `/settings`, every other route refuses requests. After that, `/settings`, `/logs`, and
Jellyfin apps all ask for it (with any username). If you forget the password, delete `NZBCAST_PASSWORD` from
`server.env` and restart the server.

Don't port-forward this to the internet. NzbCast speaks plain HTTP, so your password crosses the network unencrypted.
For access away from home, use a VPN like Tailscale or WireGuard; `tailscale serve` or a reverse proxy like Caddy also
gives you HTTPS.

To block DNS rebinding, the server returns `403` for any `Host` header other than an IP address, `localhost`, or the
machine's hostname (with or without `.local`). Add any extra names you use (such as a Tailscale or reverse proxy
hostname) to `NZBCAST_HOSTNAMES`.

## Configuration and data

| Install method | Config (`server.env`) | Data (`library.db`, `server.log`, `secret.key`) |
|---|---|---|
| Ubuntu installer | `/etc/nzbcast/server.env` | `/var/lib/nzbcast/` |
| Docker | `/config/server.env` | `/data/` |
| Linux / macOS | `~/.config/nzbcast/server.env` (or `$XDG_CONFIG_HOME/nzbcast/`) | `~/.local/share/nzbcast/` (or `$XDG_DATA_HOME/nzbcast/`) |
| Windows | `%APPDATA%\nzbcast\server.env` | `%LOCALAPPDATA%\nzbcast\` |

Set `NZBCAST_CONFIG_DIR` or `NZBCAST_DATA_DIR` in the process environment to override those directories.

The settings page writes `server.env`, or you can edit it by hand: one `KEY=value` per line, no quotes. Environment
variables win over the file.

```bash
TMDB_READ_TOKEN=...
NEWZNAB_URL=https://indexer.example/api
NEWZNAB_API_KEY=...
NEWZNAB_NAME=Main             # optional label (also _ENABLED [default true], _TIMEOUT [default 15s],
                              # _QUERY_USER_AGENT, _GRAB_USER_AGENT)
NEWZNAB_2_URL=...             # optional extra indexer (also _API_KEY, _NAME, _ENABLED, _TIMEOUT,
                              # _QUERY_USER_AGENT, _GRAB_USER_AGENT; add _3, _4, ...)
USENET_HOST=news.example.com
USENET_PORT=563               # optional, default 563
USENET_TLS=true               # optional, defaults to true on every port except 119
USENET_USER=...
USENET_PASS=...
USENET_CONNECTIONS=20         # optional, default 20
USENET_BLOCK_1_HOST=...       # optional block account for missing articles (also _PORT, _TLS, _USER, _PASS,
                              # _CONNECTIONS [default 10], _QUOTA_GB [optional cap], _ENABLED [default true];
                              # add _2, _3, ... for more)
OMDB_API_KEY=...              # optional, Rotten Tomatoes scores
NZBCAST_PASSWORD=...          # set on first run via /settings
NZBCAST_LANGUAGE=en           # optional, audio language (omit for each title's original language)
NZBCAST_SUBTITLE_LANGUAGE=en  # optional, subtitle language (defaults to NZBCAST_LANGUAGE, or en)
NZBCAST_SUBTITLES=always      # optional, show subtitles even when audio matches your language
NZBCAST_PREFER_HEARING_IMPAIRED=true # optional, prefer SDH/CC subtitles over standard dialogue (default false)
NZBCAST_MAX_QUALITY=1080p     # optional, max resolution to prefer: 2160p, 1080p (default), or 720p
NZBCAST_HDR_PREFERENCE=       # optional, dynamic range preference: prefer_hdr, prefer_dv, avoid_dv, or prefer_sdr
NZBCAST_REMUX_PREFERENCE=     # optional, REMUX preference: prefer or avoid
NZBCAST_CODEC_PREFERENCE=     # optional, video codec preference: prefer_hevc, prefer_h264, prefer_av1, or avoid_av1
NZBCAST_MAX_SIZE_GB=          # optional, soft size cap in GB (1 to 500); larger releases rank lower at the same resolution
NZBCAST_MAX_AGE_DAYS=         # optional, soft age cap in days (1 to 5000); older releases rank lower at the same resolution
NZBCAST_PREFERRED_GROUPS=     # optional, comma-separated release groups ranked in order after quality and format
NZBCAST_BLOCKED_GROUPS=       # optional, comma-separated release groups excluded from search results
NZBCAST_REGION=US             # optional, country whose streaming services decide what is trending (default US)
NZBCAST_TRENDING_SOURCES=netflix,hulu # optional, services trending draws from: netflix, hulu, hbo, prime, disney,
                              # paramount, apple, peacock, and rent (movies to rent or buy); default all
NZBCAST_ANIME_LIBRARY=true    # optional, show anime in a separate library instead of under Shows (default true)
NZBCAST_SEASONAL_ANIME=false  # optional, split single-season anime into TV seasons using TMDB episode groups (default false)
NZBCAST_MATCH_ARTWORK_LANGUAGE=true # optional, prefer TMDB title logos in NZBCAST_LANGUAGE (default false)
NZBCAST_PREWARM_NEXT_EPISODE=true # optional, pre-warm next episode search near end of playback (default true)
NZBCAST_NEXT_EPISODE_AUTO_PLAY=true # optional, tell Jellyfin apps to auto-play the next episode (default true)
NZBCAST_HIDE_PLAYED_IN_LATEST=true # optional, hide watched titles from the Latest row (default true)
NZBCAST_REMEMBER_AUDIO_SELECTIONS=true # optional, keep each show on the audio language you switched to (default true)
NZBCAST_REMEMBER_SUBTITLE_SELECTIONS=true # optional, keep each show on the subtitle choice you switched to (default true)
NZBCAST_CLAMP_RELEASE_GROUPS=true # optional, prefer the last finished episode's release group per series (default true)
NZBCAST_PLAYABILITY_CHECK=true # optional, daily background check to hide dead trending titles (default true)
NZBCAST_EXTERNAL_SEGMENTS=true # optional, look up episode intro/outro timestamps from IntroDB and AniSkip (default true)
NZBCAST_FALLBACK_OUTRO=true   # optional, fall back to the last 10% for episode Skip Credits when no outro is found (default true)
NZBCAST_FAILURE_TTL_DAYS=14   # optional, days before failed releases and unavailable titles expire (1 to 365, default 14)
NZBCAST_WATCHED_PERCENT=90    # optional, playback percentage that marks a title watched (50 to 99, default 90)
NZBCAST_PREWARM_PERCENT=85    # optional, episode playback percentage that triggers next-episode search (75 to 99, default 85)
NZBCAST_PROBE_TIMEOUT_SECONDS=60 # optional, seconds to wait when probing a stream with ffprobe (30 to 300, default 60)
NZBCAST_PARALLEL_ATTEMPTS=3   # optional, releases tried in parallel when starting playback (1 to 10, default 3)
NZBCAST_SERVER_NAME=NzbCast   # optional, display name shown in Jellyfin apps (default NzbCast)
NZBCAST_LOG_REQUESTS=true     # optional, log every HTTP request with auth tokens redacted (default false)
NZBCAST_HOSTNAMES=...         # optional, extra allowed Host headers (comma- or space-separated)
NZBCAST_INDEXER_QUERY_USER_AGENT=... # optional, default User-Agent for Newznab searches and caps checks
NZBCAST_INDEXER_GRAB_USER_AGENT=...  # optional, default User-Agent for Newznab NZB downloads
NZBCAST_METADATA_USER_AGENT=...      # optional, User-Agent for TMDB metadata, artwork, and OMDb
NZBCAST_SEGMENTS_USER_AGENT=...      # optional, User-Agent for IntroDB, AniSkip, and anime episode lists
```

`library.db` stores watch progress, Favorites, client preferences, cached ratings, block usage, and failed releases.
`secret.key` signs client auth tokens; delete it to sign every app out.

## Building from source

Requires JDK 17+ and `ffprobe` (`ffmpeg`) on `PATH` (a `../usenet-kotlin` checkout is used automatically when present).

```bash
./gradlew check :app:installDist        # output in app/build/install/server (bin/server, port 8700)
./gradlew :app:run                      # runs on http://localhost:8700
./gradlew deploy -Phost=user@host       # builds, copies over SSH, restarts user unit nzbcast-server (or ./deploy.sh)
```

## Disclaimer

NzbCast doesn't host, index, or provide any content. It searches the indexers you configure and streams from the Usenet
provider you pay for. Follow the laws where you live.

## AI disclosure

AI coding assistants were used on parts of this project, including code, tests, and documentation. All changes were
directed and reviewed by me.

## License

Apache License 2.0. See [LICENSE](LICENSE).
