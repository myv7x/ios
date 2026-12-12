# NetFilla — Android APK & Streaming Web App

A 100% ad-free cinema streaming app featuring a clean NetFilla catalog interface and an installable **Android APK** (`android/`) powered by the open-source **LibVLC (`org.videolan.android:libvlc-all:3.7.8`)** native media player.

## What's Inside

- **100% Native Android App + Open-Source LibVLC Player (`android/`)**:
  - Built directly in Kotlin (`MainActivity.kt`, `DetailsActivity.kt`, `SearchActivity.kt`, `XtreamRepository.kt`, `UserPrefsStore.kt`) with **zero WebView wrapper** — direct bundled-credential login (`assets/xtream-config.json`), native Home/Movies/Web Series/Live TV/My List/Profile tabs, Continue Watching, and instant search.
  - Tapping **Play** on any movie, series episode, or Live TV channel opens **`PlayerActivity`** natively inside the same APK using **LibVLC (`3.6.5`)**, supporting **MKV, HEVC/H.265, H.264, 10-bit, AC-3, E-AC-3, DTS, AAC, TS, and M3U8** with hardware decoding, audio/subtitle track pickers, gesture volume/brightness, aspect ratio toggle, and episode navigation.
- **GitHub Actions CI (`/.github/workflows/build-apk.yml`)**: Automatically compiles `NetFilla` release APKs whenever pushed to your private repository.
- **Web / Desktop App (`server.js`, `public/`)**: Full Node.js backend + responsive dark UI (`Home`, `Movies`, `Web Series`, `Live TV`, `My List`, global search) with `Artplayer` and `hls.js`.

## Building the Android APK Locally

```bash
cd android
./gradlew assembleRelease
```

The compiled APK is output to `android/app/build/outputs/apk/release/app-release.apk`.

## Private GitHub + Vercel Deployment (Web)

1. Push the contents of `netfilla-github-upload` to a **Private** GitHub repository (keeps `xtream-config.json` private).
2. In GitHub **Actions**, download compiled APKs from the `Build NetFilla Android APK` workflow (or use the compiled `NetFilla.apk` directly).
3. *(Optional Web Host)* Import your private repository into Vercel (`Other` framework preset, output `public/`).

## Run Web Server & Tests Locally

```bash
node server.js
node --test
```
