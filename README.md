# instantz

A minimal, ad-free Android app for downloading publicly available Instagram reels, posts, carousels, stories, and profile pictures directly to your **Downloads** folder.

Built by **Samprit Sarkar** · © 2026 Samprit

## Download

Grab the latest APK from the [Releases](https://github.com/samprit874/instantz/releases/latest) page (`instantz.apk`, Android 8.0+ / API 26–34).

> The APK is currently debug-signed for personal installation.

## Features

- **Share Sheet & Paste:** Share a link straight from Instagram to **instantz**, or paste it manually.
- **Full Reels MP4:** Fetches public `/embed/captioned/` metadata to extract real MP4 video streams instead of thumbnails.
- **Carousels:** Lists every slide individually with thumbnails and a one-tap **Download all** action.
- **Live progress & notifications:** Real-time percentage bar both in-app and in the Android notification shade, with short clean filenames (e.g. `Reel_handle_XX.mp4`).
- **Saved history & queue:** Persistent **Saved** tab with filters (`All`, `Videos`, `Photos`, `Profiles`), live status dots, **Open**, **Re-fetch**, and **Clear**.
- **Minimal dark theme:** Calm graphite interface with zero ads, trackers, or unnecessary permissions.

## How it works

1. Open a public reel, post, story, or profile on Instagram.
2. Tap **Share → instantz**, or copy the link and tap **Paste → Find media**.
3. Tap **Download video** or **Download photo** (or **Cover** to save a reel's thumbnail separately).

## Build from source

Requires a JDK and the Android SDK (`android-34` / `build-tools 34.0.0` or newer).

```powershell
.\android\build.ps1
```

Pass `-PlatformJar` and `-BuildTools` explicitly if your SDK is outside `ANDROID_HOME`. The script creates a local debug signing key in `android/build/` (gitignored) and outputs `instantz.apk` in the project root.

## Limitations

- Public links only — private accounts and most stories require sign-in on Instagram and are not bypassed.
- If a reel page exposes only a cover image publicly, **instantz** labels it as cover-only instead of claiming it is a video.
- Profile pictures may be served at preview resolution depending on what Instagram exposes publicly.
- Media is saved as served (existing watermarks are retained; separate audio streams are not merged).

## Optional web reference

The original local Python web version (`app.py`, `static/`) is kept for reference. Run tests with:

```powershell
python -m unittest discover -s tests -v
```

Use media only when you have permission and respect Instagram's terms and rate limits.
