# Dhakmusic

Offline YouTube-playlist music player + your own local files, with a proper queue.

## Build the APK on GitHub
1. Create a new GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the **Actions** tab -> **Build Dhakmusic APK** (it also runs on every push).
3. When the run is green, open it and download **Dhakmusic-debug-apk** under *Artifacts*. Unzip, install the `.apk`.

If the build fails, open the failed step, copy the red error lines and send them to Claude.

## What's new in 2.3
- Settings -> YouTube sign-in: import a cookies.txt so age-restricted / sign-in-only songs can download.

## What's new in 2.1 (bug fixes)
- Songs that work in YouTube Music but showed "unavailable": the app now really tries them (YouTube Music address + other player clients) and shows the exact reason on the song if it still fails.
- Songs download strictly in order; a network blip retries the same song up to 3 times instead of skipping it.
- Sync Now no longer silently does nothing when another sync is still running.
- Deleted songs (including unavailable ones) stay deleted on automatic syncs. A manual sync asks: bring them back or keep deleted.
- Playlist screen: "Remove N unavailable" button.
- Sync notification no longer overwrites the music-player notification (they shared notification id 1001).
- Database upgraded v2 -> v3 automatically.

## What's new in 2.0
- Renamed to **Dhakmusic**, new launcher icon + in-app logo.
- **Queue screen** (Now Playing -> queue icon): tap to jump, move up/down, remove, play next, shuffle up-next, clear, **save queue as playlist**.
- **⋮ menu on every song**: Play next, Add to queue, Add to playlist.
- **Local files**: add a folder (imported recursively, rescan to pick up new songs) or pick individual files. Tags and cover art are read from the files.
- **My playlists**: mixed playlists (YouTube downloads + local files), rename, reorder, delete.
- Playback keeps going if one file is missing/unreadable.
- Database upgraded v1 -> v2 automatically (your playlists and downloads are kept).

## Notes
- The app id is unchanged (`com.offlinetunes`), so this installs over your old version and keeps your data.
- Folder import uses Android's file picker, so no storage permission is needed.
