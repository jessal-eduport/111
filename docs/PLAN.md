# StoryLoom 2 — Offline AI Companion — Build Plan v2 (revised after developer, tester and QA review)

## What changed from v1
- **Build on the existing StoryLoom app** (branch `storyloom` in repo `jessal-eduport/111`) instead of a new project. It already has: separate story chats, 18+ filter ON at install, pictures between story text (FLUX.2 Klein via llmedge), PDF/text export, background model download. Only affected files change.
- **No new native build.** The llmedge library StoryLoom already uses also runs any GGUF model (llama.cpp inside) and Whisper speech-to-text. Read-aloud uses Android's built-in offline text-to-speech. This removes the biggest CI risk the developer flagged.
- **CI and signing first (Phase 0).** Every build is signed with one fixed key so updates install over the old version and keep chats and models. Version number in one place, used for the APK name, release tag and About screen.
- **Ungated model links** (lmstudio-community / bartowski / unsloth mirrors), since Google's own Gemma GGUF repo needs a login.
- **Only one heavy model in memory at a time**: the chat model is unloaded before a picture is drawn.
- **Speed defaults** from the PocketPal lesson: context 4096, 4 threads, tokens/second shown.
- Voice split into read-aloud (easy) then push-to-talk, then hands-free.

## Target
Poco X6 5G (Snapdragon 7s Gen 2, 12 GB RAM, HyperOS). Android 11+, arm64 only.

## Phases and definition of done

### Phase 0 — CI, signing, versioning (v2.0.0)
- Fixed release keystore in the repo build; versionName/versionCode in one place; APK `StoryLoom-v2.0.0.apk`; GitHub release `storyloom-v2.0.0-buildN` with release notes.
- Done when: a push builds a signed APK, and the next build installs over it with chats kept.
- One-time note: v1.0.1 was signed with a random key, so it must be uninstalled once before installing v2.0.0.

### Phase 1 — Any model + model manager (v2.0.0)
- Models screen: built-in Gemma 4 E2B (LiteRT, existing) plus a catalog of GGUF models — Gemma 3 4B QAT, Gemma 3 1B, Llama 3.2 3B, Qwen3 4B — each with size, Download / Use / Delete; "Add by Hugging Face link" for any other .gguf.
- Downloads via Android DownloadManager (survives app close, resumes after network drops); free-space check before starting.
- Settings: context size (default 4096, warning above 8192), CPU threads (default 4).
- Speed shown after each reply (tokens/second).
- Done when: download, switch and delete work; replies stream offline in airplane mode; Gemma 3 4B reaches roughly 6+ tokens/s at 4096 context.

### Phase 2 — Story mode scene by scene + plain chat (v2.0.0)
- Each new chat is either **Story** or **Chat** (general assistant).
- Story mode: each message is a scenario; the AI writes only that scene, keeps names and events, and waits for the next scenario.
- "Simple English" switch (default ON): short sentences, everyday words.
- Long stories: the last turns are kept plus a short running summary, so the story stays consistent past the context limit.
- 18+ filter unchanged (ON at install, switchable; minors always blocked).
- Done when: 20+ scenarios in one story keep characters consistent without errors.

### Phase 3 — Voice
- 3a (v2.0.0): Read-aloud button on every reply (Android offline TTS).
- 3b (v2.1.0): Push-to-talk microphone using Whisper base.en (~140 MB download) via llmedge.
- 3c (v2.2.0): Hands-free loop: listen, think, speak; tap to interrupt.
- Done when: mic permission refusal is handled; hands-free runs 10 turns; tap stops speech within 1 s.

### Phase 4 — Pictures (exists; refine in v2.1.0)
- Unload the chat model before drawing, reload after.
- Picture button per scene; pictures stay between the scene text after restart.

### Phase 5 — Polish (v2.2.0+)
- Licences and credits screen (Gemma terms, Llama licence, Qwen licence, FLUX, llmedge Apache-2.0).
- Backup/export of all chats to a file and import back.
- HyperOS tip: set battery to "No restrictions" for long downloads.

## Roles
- **Developer:** builds each phase on the `storyloom` branch, changing only affected files.
- **Tester:** the checklist in TEST_CHECKLIST.md, run on the Poco X6 for each release.
- **QA:** signs off the release checklist below before an APK is handed over.

## QA release checklist
- [ ] Version matches in versionName, APK name, release tag and the About line; versionCode increased.
- [ ] Signed with the fixed key; installs over the previous build with chats kept.
- [ ] Airplane-mode test passes after models are downloaded.
- [ ] 18+ filter ON after a fresh install.
- [ ] Release notes written, plus a short paste-ready update description.
- [ ] Diff touches only affected files; known issues listed.

## Known risks
- Picture time on the 7s Gen 2 is about 1–3 minutes each (no NPU path).
- HyperOS may kill long background work; keep the app open for picture downloads.
- 18+ OFF only changes the prompt; models' own safety training may still refuse some content.
- CI is the only build machine, so library API changes surface as build errors there and are fixed there.
