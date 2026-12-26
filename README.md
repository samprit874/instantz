# instantz

A minimal, ad-free Android app for saving publicly available Instagram **reels, posts, carousels, and profile photos** directly to your **Downloads** folder — with zero servers, zero trackers, and zero login required.

Built by **Samprit Sarkar** · © 2026 Samprit

## Download

Get the latest APK (`v2.5`) from the [Releases](https://github.com/samprit874/instantz/releases/latest) page (`instantz.apk`, Android 8.0+ / API 26–34).

> Debug-signed for personal installation. Works on Android 8–15 phones and emulators.

## Features

- **Share Sheet & manual paste:** Share a link directly from Instagram to **instantz** (single-instance `singleTask`, no duplicate tabs), or paste it manually.
- **Full Reels MP4:** Fetches public `/embed/captioned/` metadata to extract real MP4 video streams instead of thumbnails, with an optional separate **Cover** download.
- **Posts & Carousels:** Lists every slide individually at maximum public uncropped resolution (`display_url` / max pixel area `w * h`) with thumbnails and a one-tap **Download all** action.
- **Profile card:** Paste any public profile URL to view the avatar, full name, `@username`, **Posts · Followers · Following** counts, decoded bio, and **Download profile photo**.
- **Live progress & notifications:** Real-time byte-level percentage bar both in-app and in the Android notification shade, with short clean filenames (e.g. `Reel_handle_XX.mp4`).
- **Saved history & queue:** Persistent **Saved** tab with filters (`All`, `Videos`, `Photos`, `Profiles`), live status dots, **Open**, **Re-fetch**, and **Clear**.
- **Minimal dark theme:** Quiet graphite interface with zero ads or unnecessary permissions.

## How it works

1. Open a public reel, post, carousel, or profile on Instagram.
2. Tap **Share → instantz**, or copy the link and tap **Paste → Find media**.
3. Tap **Download video**, **Download photo**, **Download all**, or **Download profile photo**.

## Build from source

Requires a JDK and the Android SDK (`android-34` / `build-tools 34.0.0` or newer).

```powershell
.\android\build.ps1
```

Pass `-PlatformJar` and `-BuildTools` explicitly if your SDK is outside `ANDROID_HOME`. The script creates a local debug signing key in `android/build/` (gitignored) and outputs `instantz.apk` in the project root.

## Limitations

- **Public content only:** Private accounts, age/region-restricted posts, posts with embedding disabled, and active **stories** require sign-in on Instagram and are not bypassed.
- **Profile photo resolution:** On logged-out profile pages, Instagram typically serves a signed `150×150` preview (`og:image`). **instantz** automatically picks `profile_pic_url_hd` whenever Instagram exposes it publicly.
- **Original streams only:** Media is downloaded as served (existing watermarks are retained; separate audio tracks are not merged).
- **Reel cover fallback:** If a reel exposes only a cover image publicly, **instantz** labels it as cover-only instead of claiming it is a video.

## Optional web reference

The original local Python web version (`app.py`, `static/`) is included for reference. Run tests with:

```powershell
python -m unittest discover -s tests -v
```

Use media only when you have permission and respect Instagram's terms and rate limits.
