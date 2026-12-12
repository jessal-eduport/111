package com.eduport.storyloom.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eduport.storyloom.ai.Illustrator
import com.eduport.storyloom.ai.ModelDownloader
import com.eduport.storyloom.ai.StoryEngine
import com.eduport.storyloom.data.ChatMessage
import com.eduport.storyloom.data.Illustration
import com.eduport.storyloom.data.Prefs
import com.eduport.storyloom.data.Story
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
    val toast: String? = null,
) {
    val openStory: Story? get() = stories.firstOrNull { it.id == openStoryId }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val repo = StoryRepository(app)
    private val downloader = ModelDownloader(app, prefs)
    private val engine = StoryEngine(app)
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
            pictureModelsReady = illustrator?.modelsReady == true,
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var genJob: Job? = null

    init {
        // Poll the story-model download status.
        viewModelScope.launch {
            while (isActive) {
                val s = withContext(Dispatchers.IO) { downloader.poll() }
                _ui.update { it.copy(modelState = s) }
                delay(if (s is ModelDownloader.State.Downloading) 1000 else 3000)
            }
        }
        // First install: start downloading the story model automatically.
        if (downloader.poll() is ModelDownloader.State.Missing) downloader.start()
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

    // ---------- Stories (chats) ----------

    fun newStory() {
        val s = Story()
        repo.save(s)
        refresh(openId = s.id)
    }

    fun openStory(id: String?) {
        if (id != _ui.value.openStoryId) engine.resetConversation()
        _ui.update { it.copy(openStoryId = id) }
    }

    fun renameStory(id: String, title: String) = updateStory(id) { it.copy(title = title.ifBlank { it.title }) }
    fun togglePin(id: String) = updateStory(id) { it.copy(pinned = !it.pinned) }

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
        val title = if (story.messages.isEmpty()) prompt.split(" ").take(6).joinToString(" ").take(40) else story.title
        val withUser = story.copy(title = title, messages = story.messages + userMsg, updatedAt = System.currentTimeMillis())

        when (val r = ContentFilter.check(prompt, filterOn, context)) {
            is ContentFilter.Result.Blocked -> {
                save(withUser.copy(messages = withUser.messages + ChatMessage(false, r.reason, blocked = true)))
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
                val key = "${story.id}|$filterOn|${prefs.storyLength}|${prefs.creativity}"
                engine.stream(
                    key = key,
                    systemInstruction = ContentFilter.systemInstruction(filterOn, prefs.storyLength.words),
                    history = story.messages,
                    userText = prompt,
                    temperature = prefs.creativity,
                ).collect { partial ->
                    if (partial.startsWith(StoryEngine.THINKING_PREFIX)) {
                        phase = "AI is thinking (${partial.removePrefix(StoryEngine.THINKING_PREFIX)})"
                        return@collect
                    }
                    phase = "Writing (${partial.length} characters)"
                    finalText = partial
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
                if (!storyMsg.blocked && prefs.autoIllustrate && illustrator?.modelsReady == true) {
                    illustrate(story.id, current.messages.size) // index of the new AI message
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

    private suspend fun ensureEngine() {
        if (engine.isLoaded) return
        val state = withContext(Dispatchers.IO) { downloader.poll() }
        if (state !is ModelDownloader.State.Ready) error("The story AI isn't downloaded yet (open Settings).")
        engine.load(downloader.modelFile, prefs.useGpu)
        _ui.update { it.copy(backend = engine.backendName) }
    }

    /** Settings > "Test the AI": short prompt that shows exactly what happens. */
    fun testAi() {
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            val size = downloader.modelFile.length() / 1_048_576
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
    fun setUseGpu(v: Boolean) { prefs.useGpu = v; engine.close(); _ui.update { it.copy(useGpu = v) } }
    fun setModelUrl(v: String) { prefs.modelUrl = v; _ui.update { it.copy(modelUrl = prefs.modelUrl) } }
    fun deleteStoryModel() { engine.close(); downloader.deleteModel(); toast("Story model deleted") }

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
        engine.close()
        illustrator?.close()
    }
}
