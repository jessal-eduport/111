# StoryLoom test checklist (Poco X6 5G)

Write down the APK version and free storage before each round. Run the offline tests with Wi-Fi and mobile data off.

## v2.0.0
**Install and models**
- [ ] Install the APK (uninstall StoryLoom 1.0.x first if present). It opens on the setup screen.
- [ ] AI models screen: download Gemma 3 4B. Progress shows MB and continues when the app is closed.
- [ ] Turn on airplane mode at about 30%, then off again. The download resumes, not restarts.
- [ ] Tap "Use this model". The chat title shows "Gemma 3 4B".
- [ ] Add a model by Hugging Face link (for example a Gemma 3 1B .gguf). A wrong link shows a clear error.
- [ ] Delete a model. Storage is freed and stories stay.

**Story mode (airplane mode on)**
- [ ] New story: give the first scenario. You get a titled scene, not a whole story, written in simple English.
- [ ] Give 3 more scenarios. Each continues the same characters.
- [ ] Give 12+ scenarios. Names and events stay consistent; no error.
- [ ] Settings › Simple English off: language becomes richer.
- [ ] Speed under the title shows about 6 or more tokens/s with Gemma 3 4B at context 4096 and 4 threads.

**Chat mode, voice and safety**
- [ ] New chat: ask a general question; you get a normal answer.
- [ ] Read aloud speaks the reply; tapping Stop stops it.
- [ ] 18+ block is ON after a fresh install and adult requests are refused.
- [ ] Close and reopen the app: all stories, chats and the chosen model are kept.

**Pictures (if the picture AI is downloaded)**
- [ ] "Add pictures" draws a picture and places it between the scene's paragraphs; the app does not crash.
