# StoryLoom changelog

## v2.0.0
**Any AI model, scene-by-scene stories, chat mode and read-aloud.**
- New **AI models** screen (chip icon on the home screen): download Gemma 3 4B, Gemma 3 1B, Llama 3.2 3B or Qwen3 4B, or add any .gguf model from a Hugging Face link. Switch models any time; delete ones you don't need. Downloads continue in the background and check free space first.
- **Story mode now goes scene by scene**: each message is the next scenario, and the AI writes just that scene, keeps the characters and waits for your next one.
- **Long stories stay consistent**: older scenes are folded into a short summary automatically.
- **Simple English** switch (on by default): short sentences, everyday words.
- **New chat** button for general questions (not a story).
- **Read aloud** button on every reply (uses the phone's offline voice).
- **Speed settings** for downloaded models: context size (4096 recommended) and CPU threads (4 recommended); speed is shown under the chat title.
- Only one AI model is kept in memory; it is unloaded while pictures are drawn.
- Every APK is now signed with one fixed key (once the key is added to the repository secrets), so future updates install over this one and keep stories and models.
- Note: if StoryLoom 1.0.x is installed, uninstall it once before installing this version (old builds used a temporary key).

Update description: StoryLoom 2.0.0 adds downloadable AI models, scene-by-scene stories, chat mode, read-aloud and speed settings.
