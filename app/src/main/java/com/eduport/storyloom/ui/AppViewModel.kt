package com.eduport.storyloom.ui

import android.app.Application
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eduport.storyloom.ai.ChatEngine
import com.eduport.storyloom.ai.GgufDownloader
import com.eduport.storyloom.ai.GgufEngine
import com.eduport.storyloom.ai.Illustrator
import com.eduport.storyloom.ai.ModelDownloader
import com.eduport.storyloom.ai.StoryEngine
import com.eduport.storyloom.ai.VoiceInput
import com.eduport.storyloom.data.ChatMessage
import com.eduport.storyloom.data.Illustration
import com.eduport.storyloom.data.ModelCatalog
import com.eduport.storyloom.data.ModelInfo
import com.eduport.storyloom.data.Prefs
import com.eduport.storyloom.data.Story
import com.eduport.storyloom.data.StoryCharacter
import com.eduport.storyloom.data.StoryLength
import com.eduport.storyloom.data.StoryRepository
import com.eduport.storyloom.safety.ContentFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PictureDownload(val running: Boolean = false, val progress: Float = 0f, val label: String = "", val error: String? = null)

data class ModelRow(val info: ModelInfo, val state: ModelDownloader.State)

/** Story setup filled in by the AI from a spoken or typed description. [n] changes each time. */
data class SetupDraft(
    val n: Int,
    val characters: List<StoryCharacter>,
    val genre: String,
    val idea: String,
    val setting: String,
)

data class UiState(
    val stories: List<Story> = emptyList(),
    val openStoryId: String? = null,
    val modelState: ModelDownloader.State = ModelDownloader.State.Missing,
    val engineStatus: String = "",          // "Loading AI…" etc.
    val generating: Boolean = false,
    val genStatus: String = "",
    val testResult: String? = null,
    val backend: String = "-",
    val streamingText: String = "",
    val illustrating: String? = null,        // status text while pictures are being drawn
    val illustrateProgress: Float = 0f,
    val pictureModelsReady: Boolean = false,
    val pictureDownload: PictureDownload = PictureDownload(),
    val adultFilterOn: Boolean = true,
    val storyLength: StoryLength = StoryLength.MEDIUM,
    val creativity: Float = 0.9f,
    val autoIllustrate: Boolean = true,
    val picturesPerStory: Int = 2,
    val useGpu: Boolean = true,
    val modelUrl: String = Prefs.DEFAULT_MODEL_URL,
    val skippedSetup: Boolean = false,
    val models: List<ModelRow> = emptyList(),
    val activeModelId: String = ModelCatalog.BUILTIN_ID,
    val contextSize: Int = 4096,
    val threads: Int = 4,
    val simpleEnglish: Boolean = true,
    val lastSpeed: String = "",
    val speakingKey: String? = null,
    val voiceModelState: ModelDownloader.State = ModelDownloader.State.Missing,
    val listening: Boolean = false,
    val voiceLevel: Float = 0f,
    val voiceStatus: String = "",
    val handsFree: Boolean = false,
    val setupDraft: SetupDraft? = null,
    val setupBusy: Boolean = false,
    val toast: String? = null,
) {
    val openStory: Story? get() = stories.firstOrNull { it.id == openStoryId }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val repo = StoryRepository(app)
    private val downloader = ModelDownloader(app, prefs)
    private val liteEngine = StoryEngine(app)
    private val ggufEngine = GgufEngine()
    private val ggufDownloader = GgufDownloader(app, prefs)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val voice = VoiceInput()
    private var voiceJob: Job? = null
    private var emptyListens = 0

    /** Offline speech-to-text model (Whisper base.en, ~148 MB). */
    private val voiceModel = ModelInfo(
        "whisper-base-en", "Voice model (Whisper)",
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin", 148,
        "Lets you talk to StoryLoom offline.")

    /** The engine for the model chosen on the Models screen. */
    private val engine: ChatEngine
        get() = if (prefs.activeModelId == ModelCatalog.BUILTIN_ID) liteEngine else ggufEngine

    private fun allModels(): List<ModelInfo> =
        ModelCatalog.builtIn + ModelCatalog.customFromJson(prefs.customModelsJson)

    private fun activeModel(): ModelInfo =
        allModels().firstOrNull { it.id == prefs.activeModelId } ?: ModelCatalog.builtIn.first()

    private fun modelState(m: ModelInfo): ModelDownloader.State =
        if (m.isBuiltin) downloader.poll() else ggufDownloader.poll(m)
    private val illustrator: Illustrator? = runCatching { Illustrator(app, viewModelScope) }.getOrNull()

    private val _ui = MutableStateFlow(
        UiState(
            stories = repo.loadAll(),
            adultFilterOn = prefs.adultFilterOn,
            storyLength = prefs.storyLength,
            creativity = prefs.creativity,
            autoIllustrate = prefs.autoIllustrate,
            picturesPerStory = prefs.picturesPerStory,
            useGpu = prefs.useGpu,
            modelUrl = prefs.modelUrl,
            activeModelId = prefs.activeModelId,
            contextSize = prefs.contextSize,
            threads = prefs.threads,
            simpleEnglish = prefs.simpleEnglish,
            pictureModelsReady = illustrator?.modelsReady == true,
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var genJob: Job? = null

    init {
        // Poll the story-model download status.
        viewModelScope.launch {
            while (isActive) {
                val rows = withContext(Dispatchers.IO) { allModels().map { ModelRow(it, modelState(it)) } }
                val s = rows.firstOrNull { it.info.id == prefs.activeModelId }?.state ?: ModelDownloader.State.Missing
                val v = withContext(Dispatchers.IO) { ggufDownloader.poll(voiceModel) }
                _ui.update { it.copy(modelState = s, models = rows, voiceModelState = v) }
                delay(if (rows.any { it.state is ModelDownloader.State.Downloading }) 1000 else 3000)
            }
        }
        // First install: start downloading the built-in story model automatically.
        if (prefs.activeModelId == ModelCatalog.BUILTIN_ID && downloader.poll() is ModelDownloader.State.Missing) downloader.start()
    }

    // ---------- Setup / downloads ----------

    fun startModelDownload() { downloader.start(); toast("Download started") }
    fun retryModelDownload() = startModelDownload()

    fun importModel(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _ui.update { it.copy(engineStatus = "Importing model… 0%") }
                downloader.cancel()
                downloader.importFrom(uri) { p -> _ui.update { it.copy(engineStatus = "Importing model… ${(p * 100).toInt()}%") } }
                _ui.update { it.copy(engineStatus = "", modelState = downloader.poll()) }
            } catch (t: Throwable) {
                _ui.update { it.copy(engineStatus = "") }
                toast("Import failed: ${t.message}")
            }
        }
    }

    fun downloadPictureModels() {
        val ill = illustrator ?: return toast("Pictures are not supported on this device")
        if (_ui.value.pictureDownload.running) return
        viewModelScope.launch {
            _ui.update { it.copy(pictureDownload = PictureDownload(running = true, label = "Starting…")) }
            try {
                ill.download { p, label -> _ui.update { it.copy(pictureDownload = PictureDownload(true, p, label)) } }
                _ui.update { it.copy(pictureDownload = PictureDownload(), pictureModelsReady = true) }
                toast("Picture models ready")
            } catch (t: Throwable) {
                _ui.update { it.copy(pictureDownload = PictureDownload(error = t.message ?: "Download failed")) }
            }
        }
    }

    fun skipSetup() = _ui.update { it.copy(skippedSetup = true) }

    // ---------- Models ----------

    fun downloadModel(id: String) {
        val m = allModels().firstOrNull { it.id == id } ?: return
        if (m.isBuiltin) { downloader.start(); return toast("Download started") }
        val err = ggufDownloader.start(m)
        toast(err ?: "Downloading ${m.name}…")
    }

    fun cancelModelDownload(id: String) {
        val m = allModels().firstOrNull { it.id == id } ?: return
        if (m.isBuiltin) downloader.cancel() else ggufDownloader.cancel(m)
    }

    fun deleteModel(id: String) {
        val m = allModels().firstOrNull { it.id == id } ?: return
        if (_ui.value.generating) return toast("Wait until the AI finishes writing")
        if (m.isBuiltin) { liteEngine.close(); downloader.deleteModel() } else {
            if (prefs.activeModelId == id) ggufEngine.close()
            ggufDownloader.delete(m)
        }
        toast("${m.name} deleted")
    }

    fun useModel(id: String) {
        if (_ui.value.generating) return toast("Wait until the AI finishes writing")
        if (id == prefs.activeModelId) return
        // Only one chat model in memory at a time.
        liteEngine.close(); ggufEngine.close()
        prefs.activeModelId = id
        _ui.update { it.copy(activeModelId = id, backend = "-", lastSpeed = "") }
        toast("Now using ${activeModel().name}")
    }

    /** Adds any GGUF model from a Hugging Face link. */
    fun addCustomModel(url: String, name: String) {
        val u = ModelCatalog.normaliseUrl(url)
        if (!u.startsWith("http") || !u.lowercase().substringBefore("?").endsWith(".gguf")) {
            return toast("Paste a direct link to a .gguf file (Hugging Face › Files › the .gguf file)")
        }
        val id = "custom-" + Integer.toHexString(u.hashCode())
        val label = name.ifBlank { u.substringAfterLast('/').substringBefore('?').removeSuffix(".gguf") }
        val list = ModelCatalog.customFromJson(prefs.customModelsJson).filterNot { it.id == id } +
            ModelInfo(id, label, u, 0, "Added by you", custom = true)
        prefs.customModelsJson = ModelCatalog.customToJson(list)
        downloadModel(id)
    }

    fun removeCustomModel(id: String) {
        deleteModel(id)
        prefs.customModelsJson = ModelCatalog.customToJson(ModelCatalog.customFromJson(prefs.customModelsJson).filterNot { it.id == id })
        if (prefs.activeModelId == id) useModel(ModelCatalog.BUILTIN_ID)
    }

    // ---------- Stories (chats) ----------

    fun newStory(chatMode: Boolean = false) {
        val s = Story(mode = if (chatMode) Story.MODE_CHAT else Story.MODE_STORY,
            title = if (chatMode) "New chat" else "New story",
            setupDone = chatMode) // stories start on the setup screen (characters, genre…)
        repo.save(s)
        refresh(openId = s.id)
    }

    fun openStory(id: String?) {
        if (id != _ui.value.openStoryId) engine.resetConversation()
        _ui.update { it.copy(openStoryId = id) }
    }

    fun renameStory(id: String, title: String) = updateStory(id) { it.copy(title = title.ifBlank { it.title }) }
    fun togglePin(id: String) = updateStory(id) { it.copy(pinned = !it.pinned) }

    // ---------- Story setup: characters, nature, genre, main idea ----------

    fun editSetup() {
        val id = _ui.value.openStoryId ?: return
        updateStory(id) { it.copy(setupDone = false) }
        _ui.update { it.copy(setupDraft = null) }
    }

    fun saveSetup(characters: List<StoryCharacter>, genre: String, idea: String, setting: String) {
        val id = _ui.value.openStoryId ?: return
        updateStory(id) {
            it.copy(
                characters = characters.filter { c -> c.name.isNotBlank() }
                    .map { c -> StoryCharacter(c.name.trim(), c.nature.trim(), c.details.trim()) },
                genre = genre.trim(), mainIdea = idea.trim(), setting = setting.trim(), setupDone = true,
                title = if (it.messages.isEmpty() && idea.isNotBlank()) idea.trim().split(" ").take(6).joinToString(" ").take(40) else it.title,
            )
        }
        engine.resetConversation()
        _ui.update { it.copy(setupDraft = null) }
    }

    fun skipStorySetup() {
        val id = _ui.value.openStoryId ?: return
        updateStory(id) { it.copy(setupDone = true) }
        _ui.update { it.copy(setupDraft = null) }
    }

    /** Lets the AI turn "Arun is brave, Meera his clever sister, a fantasy in Kochi…" into setup fields. */
    fun fillSetupFromText(text: String) {
        if (text.isBlank() || _ui.value.setupBusy || _ui.value.generating) return
        viewModelScope.launch {
            _ui.update { it.copy(setupBusy = true, voiceStatus = "Filling in the story setup…") }
            try {
                ensureEngine()
                val out = engine.oneShot(
                    "Read this description of a story the user wants to write and fill in the setup.\n" +
                    "Answer ONLY with lines in exactly this format (one CHARACTER line per character, leave a value empty if not given):\n" +
                    "CHARACTER: name | nature/personality | age, looks or relation\n" +
                    "GENRE: ...\nIDEA: ...\nSETTING: ...\n\nDESCRIPTION:\n$text")
                val chars = mutableListOf<StoryCharacter>()
                var genre = ""; var idea = ""; var setting = ""
                out.lines().map { it.trim().trimStart('-', '*', ' ') }.forEach { line ->
                    val key = line.substringBefore(":").trim().uppercase()
                    val v = line.substringAfter(":", "").trim()
                    when (key) {
                        "CHARACTER" -> {
                            val parts = v.split("|").map { it.trim() }
                            if (parts.isNotEmpty() && parts[0].isNotBlank())
                                chars += StoryCharacter(parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
                        }
                        "GENRE" -> genre = v
                        "IDEA" -> idea = v
                        "SETTING" -> setting = v
                    }
                }
                if (chars.isEmpty() && genre.isBlank() && idea.isBlank()) idea = text.trim()
                _ui.update { it.copy(setupDraft = SetupDraft((it.setupDraft?.n ?: 0) + 1, chars, genre, idea, setting)) }
            } catch (t: Throwable) {
                toast("Couldn't fill the setup: ${t.message ?: "error"}. You can type it in.")
            } finally {
                _ui.update { it.copy(setupBusy = false, voiceStatus = "") }
            }
        }
    }

    /** Main points (story memory) edited by the user. */
    fun setMainPoints(text: String) {
        val id = _ui.value.openStoryId ?: return
        updateStory(id) { it.copy(summary = text.trim()) }
        engine.resetConversation()
        toast("Main points saved")
    }

    fun addCharacter(name: String, nature: String) {
        val id = _ui.value.openStoryId ?: return
        if (name.isBlank()) return
        updateStory(id) { it.copy(characters = it.characters + StoryCharacter(name.trim(), nature.trim())) }
        engine.resetConversation()
        toast("Added ${name.trim()} to the characters")
    }

    fun deleteStory(id: String) {
        repo.delete(id)
        if (_ui.value.openStoryId == id) openStory(null)
        refresh()
    }

    private var userStopped = false

    fun stop() {
        userStopped = true
        engine.cancel()
        genJob?.cancel()
    }

    fun send(text: String) {
        val story = _ui.value.openStory ?: return
        val prompt = text.trim()
        if (prompt.isEmpty() || _ui.value.generating) return
        val filterOn = prefs.adultFilterOn
        val context = story.messages.takeLast(6).joinToString("\n") { it.text }

        val userMsg = ChatMessage(fromUser = true, text = prompt)
        val title = if (story.messages.none { it.fromUser }) prompt.split(" ").take(6).joinToString(" ").take(40) else story.title
        val withUser = story.copy(title = title, messages = story.messages + userMsg, updatedAt = System.currentTimeMillis())

        when (val r = ContentFilter.check(prompt, filterOn, context)) {
            is ContentFilter.Result.Blocked -> {
                save(withUser.copy(messages = withUser.messages + ChatMessage(false, r.reason, blocked = true)))
                if (_ui.value.handsFree) speak("${story.id}#blocked", r.reason, fromHandsFree = true)
                return
            }
            else -> Unit
        }
        save(withUser)

        genJob = viewModelScope.launch {
            _ui.update { it.copy(generating = true, streamingText = "", genStatus = "Starting…") }
            var finalText = ""
            var blockedReason: String? = null
            var errorText: String? = null
            val started = System.currentTimeMillis()
            var phase = "Starting"
            val ticker = launch {
                while (isActive) {
                    val secs = (System.currentTimeMillis() - started) / 1000
                    _ui.update { it.copy(genStatus = "$phase… ${secs}s") }
                    delay(1000)
                }
            }
            try {
                phase = "Loading the AI (first time ~30–60 s)"
                ensureEngine()
                phase = "AI is reading your idea"
                val key = "${story.id}|$filterOn|${prefs.storyLength}|${prefs.creativity}|${prefs.simpleEnglish}|${prefs.activeModelId}|${story.summaryUpTo}|${story.bible.hashCode()}|${story.summary.hashCode()}"
                val recent = if (story.summaryUpTo > 0) story.messages.drop(story.summaryUpTo) else story.messages
                var firstAt = 0L
                engine.stream(
                    key = key,
                    systemInstruction = ContentFilter.systemInstruction(
                        filterOn, prefs.storyLength.words, story.isChat, prefs.simpleEnglish, story.summary,
                        if (story.isChat) "" else story.bible),
                    history = recent,
                    userText = prompt,
                    temperature = prefs.creativity,
                ).collect { partial ->
                    if (partial.startsWith(StoryEngine.THINKING_PREFIX)) {
                        phase = "AI is thinking (${partial.removePrefix(StoryEngine.THINKING_PREFIX)})"
                        return@collect
                    }
                    phase = "Writing (${partial.length} characters)"
                    if (firstAt == 0L) firstAt = System.currentTimeMillis()
                    finalText = partial
                    val secs = (System.currentTimeMillis() - firstAt) / 1000f
                    if (secs > 1f) {
                        // ~4 characters per token for English text.
                        _ui.update { it.copy(lastSpeed = "≈ %.1f tokens/s".format(partial.length / 4f / secs)) }
                    }
                    val r = ContentFilter.check(partial, filterOn, prompt)
                    if (r is ContentFilter.Result.Blocked) {
                        blockedReason = r.reason
                        throw kotlinx.coroutines.CancellationException("blocked")
                    }
                    _ui.update { it.copy(streamingText = partial) }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                // stopped by user or blocked by filter
            } catch (t: Throwable) {
                blockedReason = null
                errorText = "⚠ The AI couldn't write this story: ${t.message ?: t.javaClass.simpleName}" +
                    (if (finalText.isNotBlank()) "\n\n(The part written so far is kept above.)" else "")
            } finally {
                ticker.cancel()
                val current = _ui.value.stories.firstOrNull { it.id == story.id } ?: withUser
                val added = mutableListOf<ChatMessage>()
                when {
                    blockedReason != null -> {
                        engine.resetConversation()
                        added += ChatMessage(false, blockedReason!!, blocked = true)
                    }
                    else -> {
                        if (finalText.isNotBlank()) added += ChatMessage(false, finalText.trim())
                        if (errorText != null) added += ChatMessage(false, errorText!!, blocked = true)
                        if (added.isEmpty()) added += ChatMessage(false,
                            if (userStopped) "Stopped." else "⚠ The AI stopped without writing anything. Try again, or use Settings › Test the AI.",
                            blocked = true)
                    }
                }
                userStopped = false
                save(current.copy(messages = current.messages + added, updatedAt = System.currentTimeMillis()))
                _ui.update { it.copy(generating = false, streamingText = "", genStatus = "") }

                val storyMsg = added.first()
                // Hands-free: read the reply aloud, then listen again.
                if (_ui.value.handsFree) {
                    if (!storyMsg.blocked) speak("${story.id}#${current.messages.size}", storyMsg.text, fromHandsFree = true)
                    else startListening()
                }
                if (!storyMsg.blocked && prefs.autoIllustrate && illustrator?.modelsReady == true && !story.isChat) {
                    illustrate(story.id, current.messages.size) // index of the new AI message
                } else if (!storyMsg.blocked && !story.isChat) {
                    updateSummary(story.id)
                }
            }
        }
    }

    /** Draws pictures for the AI message at [msgIndex] and places them in between its paragraphs. */
    fun illustrate(storyId: String, msgIndex: Int) {
        val ill = illustrator ?: return
        if (!ill.modelsReady) return toast("Download the picture models first (Settings)")
        viewModelScope.launch {
            val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return@launch
            val msg = story.messages.getOrNull(msgIndex) ?: return@launch
            if (msg.fromUser || msg.blocked) return@launch
            val filterOn = prefs.adultFilterOn
            val paragraphs = msg.text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
            val count = prefs.picturesPerStory.coerceAtMost(maxOf(1, paragraphs.size - 1))
            try {
                _ui.update { it.copy(illustrating = "Planning pictures…") }
                ensureEngine()
                val reply = engine.oneShot(
                    "Read this story. First write one line starting with STYLE: giving the art style and mood " +
                        "that fits the story's genre and feeling in under 15 words (for example: dark eerie horror, " +
                        "cold moonlight, deep shadows / warm soft romantic glow, pastel colours / realistic, muted " +
                        "colours, dim lamp-lit, emotional). Then describe exactly $count key moments to illustrate, " +
                        "in story order, one line each, max 30 words, describing characters, setting and action. " +
                        "No numbering, no extra text.\n\nSTORY:\n${msg.text.take(6000)}"
                ).lines().map { it.trim() }.filter { it.isNotEmpty() }
                val style = reply.firstOrNull { it.startsWith("STYLE:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim().orEmpty().ifBlank { "storybook illustration, vibrant colours" }
                val scenes = reply.filterNot { it.startsWith("STYLE:", ignoreCase = true) }
                    .map { it.trimStart('-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
                    .filter { it.length > 8 }.take(count)

                val added = mutableListOf<Illustration>()
                scenes.forEachIndexed { i, scene ->
                    if (ContentFilter.check(scene, filterOn, msg.text.take(2000)) is ContentFilter.Result.Blocked) return@forEachIndexed
                    // Free the chat model's memory before drawing (only one heavy model at a time).
                    if (i == 0) engine.close()
                    _ui.update { it.copy(illustrating = "Drawing picture ${i + 1} of ${scenes.size}… (about 1–3 min)", illustrateProgress = i.toFloat() / scenes.size) }
                    val path = ill.illustrate(scene, style, storyId)
                    val after = ((i + 1) * paragraphs.size / (scenes.size + 1)).coerceIn(0, maxOf(0, paragraphs.size - 1))
                    added += Illustration(path, after, scene)
                    // Save after each picture so it appears straight away.
                    updateStory(storyId) { s ->
                        s.copy(messages = s.messages.mapIndexed { idx, m ->
                            if (idx == msgIndex) m.copy(illustrations = m.illustrations + Illustration(path, after, scene)) else m
                        })
                    }
                }
                if (added.isEmpty()) toast("No pictures were drawn")
            } catch (t: Throwable) {
                toast("Picture failed: ${t.message}")
            } finally {
                _ui.update { it.copy(illustrating = null, illustrateProgress = 0f) }
            }
        }
    }

    /**
     * Long stories: once more than 8 messages are not yet summarised, fold the older ones into a
     * short running summary. The AI then gets the summary + the last 6 messages, so the story stays
     * consistent without overflowing the model's context.
     */
    private fun updateSummary(storyId: String) {
        val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return
        val keep = 6
        val upTo = story.messages.size - keep
        if (upTo - story.summaryUpTo < 6) return
        viewModelScope.launch {
            try {
                val older = story.messages.subList(story.summaryUpTo, upTo)
                    .filter { !it.blocked }.joinToString("\n\n") { (if (it.fromUser) "Scenario: " else "") + it.text }
                val prompt = "Update the MAIN POINTS of this story. Keep it under 250 words, as short bullet lines " +
                    "under these headings: Characters (name, nature, how they changed), Places, Important things, " +
                    "What happened (key events in order), Still open (unanswered questions). Keep everything from " +
                    "the old main points that still matters, add what is new, and keep any notes the user wrote. " +
                    "Plain text, no introduction.\n\n" +
                    (if (story.bible.isNotBlank()) "STORY SETUP:\n${story.bible}\n\n" else "") +
                    (if (story.summary.isNotBlank()) "OLD MAIN POINTS:\n${story.summary}\n\n" else "") +
                    "NEW SCENES:\n${older.takeLast(8000)}"
                ensureEngine()
                val sum = engine.oneShot(prompt).trim()
                if (sum.isNotBlank()) updateStory(storyId) { it.copy(summary = sum.take(2500), summaryUpTo = upTo) }
            } catch (_: Throwable) {
                // Not critical: the next long story message will try again.
            }
        }
    }

    private suspend fun ensureEngine() {
        if (engine.isLoaded) return
        val m = activeModel()
        val state = withContext(Dispatchers.IO) { modelState(m) }
        if (state !is ModelDownloader.State.Ready) error("${m.name} isn't downloaded yet (open Models).")
        if (m.isBuiltin) liteEngine.load(downloader.modelFile, prefs.useGpu)
        else ggufEngine.load(ggufDownloader.file(m), prefs.contextSize, prefs.threads, prefs.creativity)
        _ui.update { it.copy(backend = engine.backendName) }
    }

    /** Settings > "Test the AI": short prompt that shows exactly what happens. */
    fun testAi() {
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            val m = activeModel()
            val size = (if (m.isBuiltin) downloader.modelFile else ggufDownloader.file(m)).length() / 1_048_576
            _ui.update { it.copy(testResult = "Testing… model file ${size} MB") }
            try {
                ensureEngine()
                val t1 = System.currentTimeMillis()
                val reply = engine.oneShot("Write one sentence about a cat.")
                val t2 = System.currentTimeMillis()
                _ui.update { it.copy(testResult = "OK ✓  backend ${engine.backendName}, model ${size} MB\n" +
                    "load ${(t1 - t0) / 1000}s, reply ${(t2 - t1) / 1000}s\nReply: ${reply.take(300).ifBlank { "(empty reply)" }}") }
            } catch (t: Throwable) {
                _ui.update { it.copy(testResult = "FAILED ✗  model ${size} MB, after ${(System.currentTimeMillis() - t0) / 1000}s\n" +
                    "${t.javaClass.simpleName}: ${t.message}\n${t.cause?.message ?: ""}") }
            }
        }
    }

    // ---------- Settings ----------

    fun setAdultFilter(on: Boolean) { prefs.adultFilterOn = on; engine.resetConversation(); _ui.update { it.copy(adultFilterOn = on) } }
    fun setLength(l: StoryLength) { prefs.storyLength = l; _ui.update { it.copy(storyLength = l) } }
    fun setCreativity(v: Float) { prefs.creativity = v; _ui.update { it.copy(creativity = v) } }
    fun setAutoIllustrate(v: Boolean) { prefs.autoIllustrate = v; _ui.update { it.copy(autoIllustrate = v) } }
    fun setPicturesPerStory(v: Int) { prefs.picturesPerStory = v; _ui.update { it.copy(picturesPerStory = prefs.picturesPerStory) } }
    fun setUseGpu(v: Boolean) { prefs.useGpu = v; liteEngine.close(); _ui.update { it.copy(useGpu = v) } }
    fun setContextSize(v: Int) { prefs.contextSize = v; ggufEngine.close(); _ui.update { it.copy(contextSize = prefs.contextSize) } }
    fun setThreads(v: Int) { prefs.threads = v; ggufEngine.close(); _ui.update { it.copy(threads = prefs.threads) } }
    fun setSimpleEnglish(v: Boolean) { prefs.simpleEnglish = v; _ui.update { it.copy(simpleEnglish = v) } }

    // ---------- Read aloud (Android's built-in offline voice) ----------

    private var speakingForHandsFree = false

    fun speak(key: String, text: String, fromHandsFree: Boolean = false) {
        if (_ui.value.speakingKey == key && !fromHandsFree) return stopSpeaking()
        speakingForHandsFree = fromHandsFree
        val t = tts
        if (t == null) {
            tts = TextToSpeech(getApplication()) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) speak(key, text, fromHandsFree) else toast("No text-to-speech voice found on this phone")
            }.also { e ->
                e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        if (id != "last") return
                        _ui.update { it.copy(speakingKey = null) }
                        // Hands-free: after reading the reply, listen for the next scenario.
                        if (speakingForHandsFree && _ui.value.handsFree) viewModelScope.launch { startListening() }
                    }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { _ui.update { it.copy(speakingKey = null) } }
                })
            }
            return
        }
        if (!ttsReady) return
        t.stop()
        // TextToSpeech has a length limit per call, so speak paragraph by paragraph.
        val parts = text.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
            .flatMap { it.chunked(3500) }
        parts.forEachIndexed { i, p ->
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null,
                if (i == parts.lastIndex) "last" else "p$i")
        }
        _ui.update { it.copy(speakingKey = key) }
    }

    // ---------- Talking: offline speech-to-text (Whisper) + voice commands ----------

    fun downloadVoiceModel() { toast(ggufDownloader.start(voiceModel) ?: "Downloading the voice model (148 MB)…") }
    fun deleteVoiceModel() { cancelListening(); voice.close(); ggufDownloader.delete(voiceModel); toast("Voice model deleted") }

    /** Starts listening. Stops by itself after a pause; the words are then handled like typed text or a command. */
    fun startListening() {
        if (_ui.value.listening || voiceJob?.isActive == true) return
        if (!ggufDownloader.isReady(voiceModel)) {
            if (ggufDownloader.poll(voiceModel) !is ModelDownloader.State.Downloading) downloadVoiceModel()
            toast("The voice model is downloading (148 MB, one time). Try again when it's ready.")
            _ui.update { it.copy(handsFree = false) }
            return
        }
        stopSpeaking()
        voiceJob = viewModelScope.launch {
            try {
                _ui.update { it.copy(listening = true, voiceStatus = "Loading voice…") }
                voice.load(ggufDownloader.file(voiceModel))
                _ui.update { it.copy(voiceStatus = "Listening… speak now") }
                val audio = voice.record(onLevel = { lvl -> _ui.update { it.copy(voiceLevel = lvl) } })
                _ui.update { it.copy(listening = false, voiceLevel = 0f) }
                if (audio == null || audio.size < 8000) {
                    onNothingHeard(); return@launch
                }
                _ui.update { it.copy(voiceStatus = "Understanding…") }
                val text = voice.transcribe(audio)
                _ui.update { it.copy(voiceStatus = "") }
                if (text.isBlank()) { onNothingHeard(); return@launch }
                emptyListens = 0
                handleVoice(text)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                toast("Voice error: ${t.message ?: t.javaClass.simpleName}")
                _ui.update { it.copy(handsFree = false) }
            } finally {
                _ui.update { it.copy(listening = false, voiceLevel = 0f, voiceStatus = if (it.setupBusy) it.voiceStatus else "") }
            }
        }
    }

    private fun onNothingHeard() {
        if (!_ui.value.handsFree) return toast("I didn't hear anything")
        emptyListens++
        if (emptyListens >= 3) {
            emptyListens = 0
            _ui.update { it.copy(handsFree = false) }
            toast("Hands-free turned off (nothing heard)")
        } else viewModelScope.launch { delay(300); startListening() }
    }

    /** Ends recording now and uses what was said so far. */
    fun finishListening() { voice.stopRequested = true }

    fun cancelListening() {
        voice.stopRequested = true
        voiceJob?.cancel()
        _ui.update { it.copy(listening = false, voiceLevel = 0f, voiceStatus = "") }
    }

    fun setHandsFree(on: Boolean) {
        emptyListens = 0
        _ui.update { it.copy(handsFree = on) }
        if (on) startListening() else { cancelListening(); stopSpeaking() }
    }

    /** Spoken words: a command ("read it again", "add a picture"…) or the next scenario / question. */
    private fun handleVoice(said: String) {
        val story = _ui.value.openStory
        val t = said.lowercase().trim().trim('.', '!', '?', ',', ' ')
        // On the setup screen, what you say fills in the characters and story basics.
        if (story != null && !story.isChat && !story.setupDone) { fillSetupFromText(said); return }
        val lastAi = story?.messages?.indexOfLast { !it.fromUser && !it.blocked } ?: -1
        fun again() { if (_ui.value.handsFree) viewModelScope.launch { delay(300); startListening() } }
        when {
            t in setOf("stop", "stop reading", "be quiet", "quiet", "pause") -> { stopSpeaking(); if (_ui.value.generating) stop() }
            t.contains("stop listening") || t.contains("hands free off") || t.contains("hands-free off") -> setHandsFree(false)
            t.startsWith("new story") -> { setHandsFree(false); newStory() }
            t.startsWith("new chat") -> { setHandsFree(false); newStory(chatMode = true) }
            story == null -> { toast("Open a story or chat first"); again() }
            t.startsWith("read it") || t.startsWith("read again") || t.startsWith("read that") || t == "read" -> {
                if (lastAi >= 0) speak("${story.id}#$lastAi", story.messages[lastAi].text, fromHandsFree = true) else again()
            }
            t.contains("main points") -> {
                speak("${story.id}#points", story.summary.ifBlank { "There are no main points yet. They appear after a few scenes." }, fromHandsFree = true)
            }
            (t.contains("add a picture") || t.contains("add picture") || t.contains("draw a picture") || t == "draw it") && !story.isChat -> {
                if (lastAi >= 0 && illustrator?.modelsReady == true) illustrate(story.id, lastAi) else toast("Download the picture AI first (Settings)")
                again()
            }
            t.startsWith("add character") -> {
                val rest = said.trim().replaceFirst(Regex("(?i)^add character[s]?\\s*"), "")
                val name = rest.split(Regex("[ ,]"), limit = 2)[0].trim(',', '.')
                val nature = rest.removePrefix(name).trim(' ', ',', '.').removePrefix("who is ").removePrefix("a ").trim()
                addCharacter(name.replaceFirstChar { it.uppercase() }, nature)
                again()
            }
            else -> send(said)
        }
    }

    fun stopSpeaking() {
        tts?.stop()
        _ui.update { it.copy(speakingKey = null) }
    }
    fun setModelUrl(v: String) { prefs.modelUrl = v; _ui.update { it.copy(modelUrl = prefs.modelUrl) } }
    fun deleteStoryModel() { liteEngine.close(); downloader.deleteModel(); toast("Story model deleted") }

    fun toast(msg: String) = _ui.update { it.copy(toast = msg) }
    fun toastShown() = _ui.update { it.copy(toast = null) }

    // ---------- helpers ----------

    private fun updateStory(id: String, f: (Story) -> Story) {
        val s = _ui.value.stories.firstOrNull { it.id == id } ?: return
        save(f(s))
    }

    private fun save(s: Story) {
        repo.save(s)
        refresh()
    }

    private fun refresh(openId: String? = _ui.value.openStoryId) {
        _ui.update { it.copy(stories = repo.loadAll(), openStoryId = openId) }
    }

    override fun onCleared() {
        liteEngine.close()
        ggufEngine.close()
        tts?.shutdown()
        voice.close()
        illustrator?.close()
    }
}
