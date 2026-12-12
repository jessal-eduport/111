# StoryLoom v1.0.1

Offline story elaboration app for Android tablets (Android 11+, 64-bit, 8 GB+ RAM recommended).

## What it does
- Type a short idea; the on-device AI (Gemma 4 E2B via Google LiteRT-LM) writes the full story.
- Each story is its own chat: continue it, change it, ask for a new ending. Home screen lists all stories (search, pin, rename, delete).
- Pictures drawn in between the story paragraphs (FLUX.2 Klein via stable-diffusion.cpp / llmedge), automatic or with "Add pictures".
- Export a story as PDF (with pictures) or text.
- 18+ block: ON at install, can be switched off in Settings. Sexual content involving minors is always blocked.

## First launch
The app downloads its AI models once (needs internet):
- Story AI: ~2.6 GB (starts automatically, runs in the background via Android's download manager)
- Picture AI: ~3.7 GB (optional, button on the setup screen / Settings; keep the app open)
After that everything works offline.

## Build the APK
- GitHub: push this folder to a repository; the workflow in `.github/workflows/build-apk.yml` builds `StoryLoom-v1.0.1.apk` (Actions tab → latest run → Artifacts).
- Windows with Android Studio: double-click `build-apk.bat`.
