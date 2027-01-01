# 004: Desktop app around the same server

Status: Accepted
Date: 2026-12-31

## Context

People expect to install an app on a Mac by opening a `.dmg`, without a terminal or a separate Java. The server has no
window of its own: everything is set up in the browser.

## Decision

- `:desktop` runs the same server as the command line, through `runJellyfinServer` in `:app`. It adds an icon in the
  menu bar with the server's state, links to the settings and logs pages, start at login, and quit.
- The menu is built with Compose UI, whose Gradle plugin also packages the app with its own Java runtime.
- `dmgbuild` lays out the installer's window, with the app beside the Applications folder. The plugin's own `packageDmg`
  scripts Finder for that, which fails on macOS 26 without saying so, and needs a desktop session that a build server
  may not have.
- The server runs on a daemon thread. Quitting ends the process, and the shutdown hook in `runNzbcast` stops the server
  cleanly, just as it does for the command line.
- `nzbcast.desktop` holds what every system shares, and code for one system sits in a package named after it, such as
  `nzbcast.desktop.macos`. Only `Main.kt` picks between them.
- Start at login is a shared interface, `LoginItem`. On a Mac it is a launch agent: a file in `~/Library/LaunchAgents`
  that names the app. On Windows it is a `REG_SZ` value under `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`.
  Both count as on only while they name the app's current path, so an app that has moved shows as off. A Mac copy opened
  from the disk image is not offered it.
- The app brings its own ffprobe, since apps opened from Finder do not see the terminal's `PATH`.
  `desktop/ffprobe/build-ffprobe.sh` builds it from a pinned FFmpeg release rather than taking someone else's binary:
  that keeps it small, under the GNU Lesser General Public License, and linked only to libraries that come with macOS.
- Gradle keeps the built ffprobe in its build cache, so a clean build does not compile FFmpeg again.
- `packageInstaller` first tests the packaged app: its ffprobe has to read a sample over `http`, and its signature has
  to be valid.

## Consequences

- Building the installer needs `uv`, which fetches `dmgbuild`. Using the app does not.
- Dragging the app to the Trash leaves its launch agent and settings. `uninstall-macos.sh` removes them.
- A Mac that goes to sleep stops a stream to another device, since nothing keeps it awake. The app asks macOS not to
  slow it while nobody uses it (`NSAppSleepDisabled`), but that has not been checked during a real stream.
- The menu does not see an app turned off under Login Items in System Settings, and still shows start at login as on.
- An installer can only be built on the system it is for, so the release workflow builds this one on a Mac. It publishes
  nothing if that fails.
- The Java modules in the app are listed by hand in `desktop/build.gradle.kts`. A library that needs another one fails
  only in the packaged app, so try that and not just `:desktop:run`.
- Updating ffprobe means changing the version and checksum in `build-ffprobe.sh`.
- The app and its ffprobe are not signed with an Apple certificate. On macOS 26.5, a copy downloaded in a browser is
  blocked until the user chooses Open Anyway under Privacy & Security in System Settings. After that, its ffprobe runs
  too. Older versions have not been tried.
- The app needs macOS 12 or later and, for now, a Mac with Apple Silicon.
