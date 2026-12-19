package com.eduport.storyloom.ui

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eduport.storyloom.ai.ChatEngine
import com.eduport.storyloom.ai.CrashGuard
import com.eduport.storyloom.ai.GgufDownloader
import com.eduport.storyloom.ai.GgufEngine
import com.eduport.storyloom.ai.Illustrator
import com.eduport.storyloom.ai.ModelDownloader
import com.eduport.storyloom.ai.StoryEngine
import com.eduport.storyloom.ai.PhoneCheck
import com.eduport.storyloom.ai.PhoneReport
import com.eduport.storyloom.ai.UpdateInfo
import com.eduport.storyloom.ai.Updater
import com.eduport.storyloom.ai.VoiceInput
import com.eduport.storyloom.data.AboutItem
import com.eduport.storyloom.data.AboutMeStore
import com.eduport.storyloom.data.CharState
import com.eduport.storyloom.data.ChatMessage
import com.eduport.storyloom.data.Illustration
import com.eduport.storyloom.data.KnowledgeItem
import com.eduport.storyloom.data.KnowledgeStore
import com.eduport.storyloom.data.ModelCatalog
import com.eduport.storyloom.data.ModelInfo
import com.eduport.storyloom.data.Prefs
import com.eduport.storyloom.data.SceneState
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

/** Picture styles to choose from (name to prompt words). "Auto" = match the story's mood. */
val PICTURE_STYLES = listOf(
    "Auto" to "",
    "Realistic" to "realistic photo, natural light, high detail",
    "Cartoon" to "colourful cartoon illustration, clean lines",
    "Anime" to "anime style, cel shading, expressive characters",
    "Watercolor" to "soft watercolor painting, gentle colours, paper texture",
    "Storybook" to "children's storybook illustration, warm and friendly",
    "Comic" to "comic book style, bold ink outlines, flat colours",
    "Oil painting" to "classic oil painting, rich brush strokes",
    "Pencil sketch" to "pencil sketch, black and white, hand-drawn shading",
    "3D" to "3D render, soft lighting, Pixar-like",
    "Pixel art" to "pixel art, retro 16-bit game style",
)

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
    val genStoryId: String? = null,           // which story/chat the AI is writing in
    val picStoryId: String? = null,           // which story/chat a picture is being drawn for
    val genStatus: String = "",
    val testResult: String? = null,
    val backend: String = "-",
    val streamingText: String = "",
    val illustrating: String? = null,        // status text while pictures are being drawn
    val illustrateProgress: Float = 0f,
    val pictureModelsReady: Boolean = false,
    val pictureDownload: PictureDownload = PictureDownload(),
    val adultFilterOn: Boolean = true,
    val storyLength: StoryLength = StoryLength.AUTO,
    val customWords: Int = 400,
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
    val nextIdeas: List<String> = emptyList(),
    val suggestedChars: List<StoryCharacter> = emptyList(),
    /** Story id whose story memory is being updated right now. */
    val memoryBusyId: String? = null,
    val memoryEvery: Int = 1,
    val info: Pair<String, String>? = null,   // title + text shown in a dialog
    val busy: String? = null,                 // helper task status ("Thinking of ideas…")
    val storyLanguage: String = ContentFilter.AUTO_LANGUAGE,
    val fontScale: Float = 1f,
    val theme: String = "system",
    val hasPin: Boolean = false,
    val update: UpdateInfo? = null,        // newer version found on GitHub
    val updateProgress: Float? = null,     // download progress; 1f = ready to install
    val updateDetail: String = "",
    val checkingUpdate: Boolean = false,
    val phone: PhoneReport? = null,
    val crashNotice: String? = null,          // shown once after the AI crashed the app
    val lastCrash: String = "",
    val knowledge: List<KnowledgeItem> = emptyList(),
    /** "About you": learned from what the user typed in all chats. */
    val aboutMe: List<AboutItem> = emptyList(),
    val learnAboutMe: Boolean = true,
    val aboutBusy: Boolean = false,
    val pictureStyle: String = "Auto",
    val netUse: List<String> = emptyList(),   // what the internet is being used for right now
    val voices: List<Pair<String, String>> = emptyList(),   // reading voices: name to label
    val ttsVoice: String = "",
    val liveText: String = "",          // words heard so far while talking
    val dictation: Pair<Int, String>? = null,   // finished voice typing for the text box (id, text)
    val ttsRate: Float = 0.95f,
    val ttsPitch: Float = 1.0f,
    val showPhoneCheck: Boolean = false,      // first-run "your phone" card
    val locked: Boolean = false,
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
    private val updater = Updater(app)
    private val knowledgeStore = KnowledgeStore(app)
    private val aboutStore = AboutMeStore(app)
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
            stories = repo.loadAll().let { all ->
                // Clean up empty chats/stories left from earlier versions.
                all.filter { it.messages.isEmpty() && it.characters.isEmpty() && it.mainIdea.isBlank() && it.genre.isBlank() }
                    .forEach { repo.delete(it.id) }
                all.filterNot { it.messages.isEmpty() && it.characters.isEmpty() && it.mainIdea.isBlank() && it.genre.isBlank() }
            },
            adultFilterOn = prefs.adultFilterOn,
            storyLength = prefs.storyLength,
            customWords = prefs.customWords,
            creativity = prefs.creativity,
            memoryEvery = prefs.memoryEvery,
            autoIllustrate = prefs.autoIllustrate,
            picturesPerStory = prefs.picturesPerStory,
            useGpu = prefs.useGpu,
            modelUrl = prefs.modelUrl,
            activeModelId = prefs.activeModelId,
            contextSize = prefs.contextSize,
            threads = prefs.threads,
            simpleEnglish = prefs.simpleEnglish,
            storyLanguage = prefs.storyLanguage,
            pictureStyle = prefs.pictureStyle,
            ttsVoice = prefs.ttsVoice,
            ttsRate = prefs.ttsRate,
            ttsPitch = prefs.ttsPitch,
            fontScale = prefs.fontScale,
            theme = prefs.theme,
            hasPin = prefs.pinHash.isNotEmpty(),
            locked = prefs.pinHash.isNotEmpty(),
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
                val up = _ui.value.update?.let { u -> withContext(Dispatchers.IO) { updater.progress(u) } }
                _ui.update { it.copy(modelState = s, models = rows, voiceModelState = v, updateProgress = up, updateDetail = updater.detail()) }
                delay(if (rows.any { it.state is ModelDownloader.State.Downloading } || v is ModelDownloader.State.Downloading ||
                        (up != null && up < 1f)) 1000 else 3000)
            }
        }
        // Show when the internet is in use (downloads, update check).
        viewModelScope.launch { com.eduport.storyloom.ai.NetUse.active.collect { n -> _ui.update { it.copy(netUse = n) } } }
        // Did the app die while the AI was running last time? Switch to safer settings.
        CrashGuard.checkOnStart(getApplication())?.let { what -> recoverFromCrash(what) }
        _ui.update { it.copy(lastCrash = CrashGuard.lastReport(getApplication()), knowledge = knowledgeStore.load(),
            aboutMe = aboutStore.load(), learnAboutMe = prefs.learnAboutMe) }
        // Check what this phone can handle; show the suggestion once after installing.
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PhoneCheck.run(getApplication()) }.getOrNull() }
            val first = !getApplication<Application>().getSharedPreferences("storyloom", 0).getBoolean("phone_check_seen", false)
            _ui.update { it.copy(phone = r, showPhoneCheck = r != null && first) }
        }
        // Look for a newer version (at most every 6 hours, silently).
        if (System.currentTimeMillis() - updater.lastCheck > 6 * 3600_000L) checkForUpdate(manual = false)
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

    /** Repair: checks the picture files on the phone and downloads only what is missing or broken. */
    fun repairPictureModels() {
        val ill = illustrator ?: return
        if (_ui.value.pictureDownload.running) return
        viewModelScope.launch {
            val problem = withContext(Dispatchers.IO) { ill.checkFiles() }
            if (problem == null) {
                _ui.update { it.copy(pictureModelsReady = true) }
                toast("Picture AI checked: all 3 files are fine ✓")
            } else {
                toast("$problem. Downloading only what is missing…")
                _ui.update { it.copy(pictureModelsReady = false) }
                downloadPictureModels()
            }
        }
    }

    /** Download again: deletes all picture files and downloads them fresh. */
    fun redownloadPictureModels() {
        val ill = illustrator ?: return
        if (_ui.value.pictureDownload.running || _ui.value.illustrating != null) return toast("Wait until the picture is finished")
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ill.deleteAll() }
            _ui.update { it.copy(pictureModelsReady = false) }
            downloadPictureModels()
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

    /** Repair a chat AI: delete its file and download it again (if it crashes, errors or the download was broken). */
    fun redownloadModel(id: String) {
        val m = allModels().firstOrNull { it.id == id } ?: return
        if (_ui.value.generating) return toast("Wait until the AI finishes writing")
        if (m.isBuiltin) { liteEngine.close(); downloader.deleteModel() } else {
            if (prefs.activeModelId == id) ggufEngine.close()
            ggufDownloader.delete(m)
        }
        downloadModel(id)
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

    /**
     * Imports a model file already on the phone: a .litertlm becomes the built-in model, a .gguf is
     * added to the model list (copied into the app, so it works offline).
     */
    fun importAnyModel(uri: Uri) {
        val app = getApplication<Application>()
        val name = runCatching {
            app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: "model"
        val lower = name.lowercase()
        when {
            lower.endsWith(".litertlm") -> importModel(uri)
            lower.endsWith(".gguf") -> viewModelScope.launch {
                val id = "local-" + Integer.toHexString(name.hashCode())
                val label = name.removeSuffix(".gguf").removeSuffix(".GGUF")
                val info = ModelInfo(id, label, "local", 0, "Imported from your phone", custom = true)
                try {
                    _ui.update { it.copy(busy = "Importing $label… 0%") }
                    withContext(Dispatchers.IO) {
                        val total = app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                        val dest = ggufDownloader.file(info)
                        val tmp = java.io.File(dest.parentFile, dest.name + ".import")
                        val free = android.os.StatFs(dest.parentFile!!.path).availableBytes
                        if (total > 0 && free < total + 300_000_000L) error("Not enough storage to import this model")
                        app.contentResolver.openInputStream(uri)!!.use { input ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(1 shl 20); var copied = 0L; var lastPct = -1
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); copied += n
                                    val pct = if (total > 0) (copied * 100 / total).toInt() else 0
                                    if (pct != lastPct) { lastPct = pct; _ui.update { it.copy(busy = "Importing $label… $pct%") } }
                                }
                            }
                        }
                        dest.delete(); tmp.renameTo(dest)
                        if (dest.length() < 50_000_000L) { dest.delete(); error("That file is too small to be a model") }
                    }
                    val list = ModelCatalog.customFromJson(prefs.customModelsJson).filterNot { it.id == id } +
                        info.copy(sizeMb = (ggufDownloader.file(info).length() / 1_048_576).toInt())
                    prefs.customModelsJson = ModelCatalog.customToJson(list)
                    toast("$label imported. Tap “Use this model”.")
                } catch (t: Throwable) {
                    toast("Import failed: ${t.message}")
                } finally {
                    _ui.update { it.copy(busy = null) }
                }
            }
            else -> toast("Choose a .gguf or .litertlm model file")
        }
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

    /** A new chat/story you left without writing anything (and without characters or an idea). */
    private fun isEmptyStory(s: Story) =
        s.messages.isEmpty() && s.characters.isEmpty() && s.mainIdea.isBlank() && s.genre.isBlank()

    fun openStory(id: String?) {
        val prev = _ui.value.openStory
        if (id != _ui.value.openStoryId) engine.resetConversation()
        _ui.update { it.copy(openStoryId = id, nextIdeas = emptyList(), suggestedChars = emptyList()) }
        // Leaving an empty new chat or story removes it, so empty ones don't pile up.
        if (prev != null && prev.id != id && isEmptyStory(prev) && !_ui.value.generating) {
            repo.delete(prev.id)
            refresh(openId = id)
        }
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
                // Story memory follows the setup: new characters are added, an edited sketch replaces the old one.
                charStates = if (it.charStates.isEmpty()) it.charStates else {
                    val list = it.charStates.toMutableList()
                    characters.filter { c -> c.name.isNotBlank() }.forEach { c ->
                        val i = list.indexOfFirst { s -> s.name.equals(c.name.trim(), true) }
                        if (i < 0) list += CharState(c.name.trim(), who = c.nature.trim(), looks = c.details.trim())
                        else if (c.nature.isNotBlank()) list[i] = list[i].copy(who = c.nature.trim())
                    }
                    list
                },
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
                val out = guarded { engine.oneShot(
                    "Read this description of a story the user wants to write and fill in the setup.\n" +
                    "Answer ONLY with lines in exactly this format (one CHARACTER line per character, leave a value empty if not given):\n" +
                    "CHARACTER: name | nature/personality | age, looks or relation\n" +
                    "GENRE: ...\nIDEA: ...\nSETTING: ...\n\nDESCRIPTION:\n$text") }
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
        updateStory(id) { it.copy(characters = it.characters + StoryCharacter(name.trim(), nature.trim()),
            charStates = if (it.charStates.isEmpty() || it.charStates.any { s -> s.name.equals(name.trim(), true) }) it.charStates
                else it.charStates + CharState(name.trim(), who = nature.trim())) }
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

    /** "create a portrait of an old fisherman", "draw a picture of…" in a chat. */
    private val imageAsk = Regex("^(please\\s+)?(create|draw|make|generate|paint|sketch|give me)\\b.*\\b(image|picture|photo|portrait|drawing|painting|sketch|wallpaper|illustration)s?\\b",
        RegexOption.IGNORE_CASE)

    fun send(text: String) {
        val story = _ui.value.openStory ?: return
        val prompt = text.trim()
        if (prompt.isEmpty()) return
        if (_ui.value.generating) {
            if (_ui.value.genStoryId != story.id) toast("The AI is still writing in another chat. Wait a moment or stop it there.")
            return
        }
        if (story.isChat && !story.isCharacter && imageAsk.containsMatchIn(prompt)) return createImage(prompt)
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
            _ui.update { it.copy(generating = true, genStoryId = story.id, streamingText = "", genStatus = "Starting…") }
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
                memoryJob?.let { j -> if (j.isActive) { phase = "Finishing the story memory"; j.join() } }
                aboutJob?.let { j -> if (j.isActive) { phase = "Finishing learning about you"; j.join() } }
                ensureEngine()
                phase = "AI is reading your idea"
                val taught = taughtFor(prompt, story)
                val favs = favourites()
                val about = if (prefs.learnAboutMe) AboutMeStore.promptText(_ui.value.aboutMe) else ""
                val key = "${about.hashCode()}|${taught.hashCode()}|${favs.hashCode()}|${story.id}|$filterOn|${prefs.creativity}|${prefs.simpleEnglish}|${prefs.activeModelId}|${story.summaryUpTo}|${story.bible.hashCode()}|${story.summary.hashCode()}|${story.stateText.hashCode()}"
                val recent = (if (story.summaryUpTo > 0) story.messages.drop(story.summaryUpTo) else story.messages)
                    .filter { !it.chapter }
                var firstAt = 0L
                guarded { engine.stream(
                    key = key,
                    systemInstruction = if (story.isCharacter) {
                        val c = story.characters.firstOrNull() ?: StoryCharacter("the character")
                        ContentFilter.characterInstruction(filterOn, c.name, c.nature, c.details,
                            listOf(story.mainIdea, story.summary, taught).filter { it.isNotBlank() }.joinToString("\n"), prefs.storyLanguage, about)
                    } else ContentFilter.systemInstruction(
                        filterOn, prefs.storyLength.words, story.isChat, prefs.simpleEnglish, story.summary,
                        if (story.isChat) "" else story.bible, prefs.storyLanguage, favs, taught,
                        if (story.isChat) "" else story.stateText, about),
                    history = recent,
                    userText = prompt + ContentFilter.styleReminder(prefs.storyLanguage, prefs.simpleEnglish,
                        if (story.isCharacter) "" else ContentFilter.lengthNote(wordsFor(prompt), story.isChat)),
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
                } }
            } catch (c: kotlinx.coroutines.CancellationException) {
                // stopped by user or blocked by filter
            } catch (t: Throwable) {
                engine.resetConversation()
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
                // One screen update: the finished scene replaces the live text in the same moment
                // (two updates made the scene show twice for a blink and the page jump).
                repo.save(current.copy(messages = current.messages + added, updatedAt = System.currentTimeMillis()))
                val all = repo.loadAll()
                _ui.update { it.copy(stories = all, generating = false, genStoryId = null, streamingText = "", genStatus = "") }

                val storyMsg = added.first()
                // Hands-free: read the reply aloud, then listen again.
                if (_ui.value.handsFree) {
                    if (!storyMsg.blocked) speak("${story.id}#${current.messages.size}", storyMsg.text, fromHandsFree = true)
                    else startListening()
                }
                if (false) {  // automatic pictures removed: pictures only when the user asks
                    illustrate(story.id, current.messages.size) // index of the new AI message
                } else if (!storyMsg.blocked) {
                    if (!story.isChat) {
                        updateMemory(story.id)
                        updateSummary(story.id)
                    }
                    learnAboutMe(story.id)
                }
            }
        }
    }

    /**
     * Makes a picture from the user's own words (in a chat, or with the picture button). Portrait /
     * landscape words set the shape; a style word (anime, sketch…) overrides the chosen style.
     */
    fun createImage(text: String) {
        val story = _ui.value.openStory ?: return
        val prompt = text.trim()
        if (prompt.isEmpty() || _ui.value.generating || _ui.value.illustrating != null) return
        val ill = illustrator
        if (ill == null || !ill.modelsReady) return toast("Download the picture AI first: Settings › Pictures")
        phoneTooHotOrLow()?.let { return toast(it) }
        val filterOn = prefs.adultFilterOn
        val userMsg = ChatMessage(fromUser = true, text = prompt)
        val title = if (story.messages.none { it.fromUser }) prompt.split(" ").take(6).joinToString(" ").take(40) else story.title
        if (ContentFilter.check(prompt, filterOn, "") is ContentFilter.Result.Blocked) {
            val r = ContentFilter.check(prompt, filterOn, "") as ContentFilter.Result.Blocked
            save(story.copy(title = title, messages = story.messages + userMsg + ChatMessage(false, r.reason, blocked = true)))
            return
        }
        save(story.copy(title = title, messages = story.messages + userMsg, updatedAt = System.currentTimeMillis()))
        val lower = prompt.lowercase()
        val (w, h) = when {
            listOf("portrait", "tall", "vertical", "phone wallpaper", "wallpaper").any { it in lower } -> 448 to 640
            listOf("landscape", "wide", "horizontal", "banner").any { it in lower } -> 640 to 448
            else -> 512 to 512
        }
        val named = PICTURE_STYLES.drop(1).firstOrNull { (name, _) -> name.lowercase() in lower }
        val style = named?.second ?: PICTURE_STYLES.firstOrNull { it.first == prefs.pictureStyle }?.second?.ifBlank { null }
            ?: "high quality illustration, beautiful lighting"
        // What to draw: the request without "create a … of".
        val subject = prompt.replace(Regex("^(please\\s+)?(create|draw|make|generate|paint|sketch|give me)\\s+(me\\s+)?(an?\\s+)?", RegexOption.IGNORE_CASE), "")
        pictureJob = viewModelScope.launch {
            try {
                // Free the chat model's memory first (one heavy model at a time).
                while (_ui.value.generating) delay(500)
                engine.close()
                _ui.update { it.copy(illustrating = "Drawing your picture…", illustrateProgress = 0f, picStoryId = story.id) }
                val started = System.currentTimeMillis()
                val path = ill.illustrate(subject, style, story.id, width = w, height = h, onStep = { step: Int, total: Int ->
                    val secs = (System.currentTimeMillis() - started) / 1000
                    _ui.update { it.copy(illustrating = "Drawing your picture • step $step of $total • ${secs}s",
                        illustrateProgress = if (total > 0) step.toFloat() / total else 0f) }
                })
                val shape = if (w > h) "landscape" else if (h > w) "portrait" else "square"
                updateStory(story.id) { s ->
                    s.copy(messages = s.messages + ChatMessage(false, "Here is your picture ($shape).",
                        illustrations = listOf(Illustration(path, 0, subject))), updatedAt = System.currentTimeMillis())
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                updateStory(story.id) { s -> s.copy(messages = s.messages + ChatMessage(false, "Picture stopped.", blocked = true)) }
            } catch (t: Throwable) {
                updateStory(story.id) { s -> s.copy(messages = s.messages + ChatMessage(false, "⚠ The picture couldn't be drawn: ${t.message}", blocked = true)) }
            } finally {
                _ui.update { it.copy(illustrating = null, illustrateProgress = 0f, picStoryId = null) }
            }
        }
    }

    /** Draws pictures for the AI message at [msgIndex] and places them in between its paragraphs. */
    fun illustrate(storyId: String, msgIndex: Int) {
        val ill = illustrator ?: return
        if (!ill.modelsReady) return toast("Download the picture models first (Settings)")
        phoneTooHotOrLow()?.let { return toast(it) }
        if (_ui.value.illustrating != null) return
        pictureJob = viewModelScope.launch {
            val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return@launch
            val msg = story.messages.getOrNull(msgIndex) ?: return@launch
            if (msg.fromUser || msg.blocked) return@launch
            val filterOn = prefs.adultFilterOn
            val paragraphs = msg.text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
            val count = prefs.picturesPerStory.coerceAtMost(maxOf(1, paragraphs.size - 1))
            try {
                _ui.update { it.copy(illustrating = "Planning pictures…", picStoryId = storyId) }
                ensureEngine()
                val reply = guarded { engine.oneShot(
                    "Read this story. First write one line starting with STYLE: giving the art style and mood " +
                        "that fits the story's genre and feeling in under 15 words (for example: dark eerie horror, " +
                        "cold moonlight, deep shadows / warm soft romantic glow, pastel colours / realistic, muted " +
                        "colours, dim lamp-lit, emotional). Then describe exactly $count key moments to illustrate, " +
                        "in story order, one line each, max 30 words, describing characters, setting and action. " +
                        "No numbering, no extra text." +
                        lookNotes(story) +
                        "\n\nSTORY:\n${msg.text.take(6000)}"
                ) }.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val autoStyle = reply.firstOrNull { it.startsWith("STYLE:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim().orEmpty().ifBlank { "storybook illustration, vibrant colours" }
                val chosen = PICTURE_STYLES.firstOrNull { it.first == prefs.pictureStyle }?.second
                val style = if (chosen.isNullOrBlank()) autoStyle else "$chosen, mood: $autoStyle"
                val scenes = reply.filterNot { it.startsWith("STYLE:", ignoreCase = true) }
                    .map { it.trimStart('-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
                    .filter { it.length > 8 }.take(count)

                val added = mutableListOf<Illustration>()
                scenes.forEachIndexed { i, scene ->
                    if (ContentFilter.check(scene, filterOn, msg.text.take(2000)) is ContentFilter.Result.Blocked) return@forEachIndexed
                    // Free the chat model's memory before drawing (only one heavy model at a time).
                    if (i == 0) {
                        while (_ui.value.generating) delay(500)
                        engine.close()
                    }
                    _ui.update { it.copy(illustrating = "Drawing picture ${i + 1} of ${scenes.size}… (about 1–3 min)", illustrateProgress = i.toFloat() / scenes.size) }
                    val started = System.currentTimeMillis()
                    val path = ill.illustrate(scene, style, storyId, onStep = { step, total ->
                        val secs = (System.currentTimeMillis() - started) / 1000
                        val part = if (total > 0) step.toFloat() / total else 0f
                        _ui.update { it.copy(
                            illustrating = "Drawing picture ${i + 1} of ${scenes.size} • step $step of $total • ${secs}s",
                            illustrateProgress = (i + part) / scenes.size) }
                    })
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
                updateSummary(storyId)
            } catch (c: kotlinx.coroutines.CancellationException) {
                // stopped by the user: pictures already drawn are kept
            } catch (t: Throwable) {
                toast("Picture failed: ${t.message}")
            } finally {
                _ui.update { it.copy(illustrating = null, illustrateProgress = 0f, picStoryId = null) }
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
                val sum = guarded { engine.oneShot(prompt) }.trim()
                if (sum.isNotBlank()) updateStory(storyId) { it.copy(summary = sum.take(2500), summaryUpTo = upTo) }
                detectNewCharacters(storyId, older)
            } catch (_: Throwable) {
                // Not critical: the next long story message will try again.
            }
        }
    }

    /** What the AI is about to do, so a crash can be recognised on the next start. */
    private fun aiTag(): String {
        val m = activeModel()
        return if (m.isBuiltin) "builtin|gpu=${prefs.useGpu}" else "gguf|${m.id}|ctx=${prefs.contextSize}|threads=${prefs.threads}"
    }

    /** Runs AI work with the crash marker set. */
    private suspend fun <T> guarded(block: suspend () -> T): T {
        CrashGuard.mark(getApplication(), aiTag())
        try { return block() } finally { CrashGuard.clear(getApplication()) }
    }

    /** Steps down to safer settings after the AI crashed the app. */
    private fun recoverFromCrash(what: String) {
        val msg = when {
            what.startsWith("builtin") && what.contains("gpu=true") -> {
                prefs.useGpu = false
                "The built-in AI crashed while using the phone's graphics chip (GPU). I switched it to the processor (CPU). It's a bit slower but stable. Please try again."
            }
            what.startsWith("gguf") && (Regex("ctx=(\\d+)").find(what)?.groupValues?.get(1)?.toIntOrNull() ?: 0) > 4096 -> {
                prefs.contextSize = 4096; prefs.threads = 4
                "The AI crashed with memory set to ${Regex("ctx=(\\d+)").find(what)?.groupValues?.get(1)}. I lowered it to 4096 and 4 threads, which is the setting that worked in PocketPal. Please try again."
            }
            what.startsWith("gguf") && (Regex("threads=(\\d+)").find(what)?.groupValues?.get(1)?.toIntOrNull() ?: 4) != 4 -> {
                prefs.threads = 4
                "The AI crashed. I set threads back to 4. Please try again."
            }
            what.startsWith("gguf") -> {
                prefs.activeModelId = ModelCatalog.BUILTIN_ID; prefs.useGpu = false
                "This downloaded model crashed on your phone even with safe settings. I switched back to the built-in model (Gemma 4 E2B, CPU) so you can keep writing. Please send a screenshot of Settings › About › Last crash report so it can be fixed."
            }
            else -> "The app closed while the AI was working. Please try again."
        }
        _ui.update { it.copy(crashNotice = msg, activeModelId = prefs.activeModelId, contextSize = prefs.contextSize,
            threads = prefs.threads, useGpu = prefs.useGpu) }
    }

    fun dismissCrashNotice() = _ui.update { it.copy(crashNotice = null) }

    private suspend fun ensureEngine() {
        if (engine.isLoaded) return
        val m = activeModel()
        val state = withContext(Dispatchers.IO) { modelState(m) }
        if (state !is ModelDownloader.State.Ready) error("${m.name} isn't downloaded yet (open Models).")
        guarded {
            if (m.isBuiltin) liteEngine.load(downloader.modelFile, prefs.useGpu)
            else ggufEngine.load(ggufDownloader.file(m), prefs.contextSize, prefs.threads, prefs.creativity)
        }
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
                val reply = guarded { engine.oneShot("Write one sentence about a cat.") }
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
    fun setCustomWords(n: Int) { prefs.customWords = n; _ui.update { it.copy(customWords = prefs.customWords) } }

    /** Words for this reply: a length asked for in the message wins, else the chosen setting (0 = match my idea). */
    fun wordsFor(prompt: String): Int {
        val asked = ContentFilter.askedLength(prompt)
        if (asked > 0) return asked
        return when (prefs.storyLength) {
            StoryLength.AUTO -> 0
            StoryLength.CUSTOM -> prefs.customWords
            else -> prefs.storyLength.words
        }
    }
    fun setCreativity(v: Float) {
        prefs.creativity = v
        if (!_ui.value.generating) ggufEngine.close()   // reloads with the new creativity on the next message
        engine.resetConversation()
        _ui.update { it.copy(creativity = v) }
    }
    fun setAutoIllustrate(v: Boolean) { prefs.autoIllustrate = false; _ui.update { it.copy(autoIllustrate = false) } }

    // ---------- Picture library ----------

    /** Removes a picture from its story and deletes the file. */
    fun deletePicture(storyId: String, path: String) {
        updateStory(storyId) { s ->
            s.copy(messages = s.messages.map { m -> m.copy(illustrations = m.illustrations.filterNot { it.path == path }) })
        }
        runCatching { java.io.File(path).delete() }
        toast("Picture deleted")
    }

    /** Copies a picture into the phone's Gallery (Pictures/StoryLoom). */
    fun savePictureToGallery(path: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "StoryLoom_${System.currentTimeMillis()}.jpg")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StoryLoom")
                    }
                    val uri = app.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Gallery not available")
                    app.contentResolver.openOutputStream(uri)!!.use { out -> java.io.File(path).inputStream().use { it.copyTo(out) } }
                }
                toast("Saved to Gallery › Pictures › StoryLoom")
            } catch (t: Throwable) {
                toast("Couldn't save: ${t.message}")
            }
        }
    }

    fun sharePicture(path: String) {
        runCatching {
            val app = getApplication<Application>()
            val dir = java.io.File(app.cacheDir, "exports").apply { mkdirs() }
            val f = java.io.File(dir, "StoryLoom picture.jpg")
            java.io.File(path).copyTo(f, overwrite = true)
            Exporter.shareFile(app, f, "image/jpeg")
        }.onFailure { toast("Couldn't share: ${it.message}") }
    }

    // ---------- Stop a picture ----------

    private var pictureJob: kotlinx.coroutines.Job? = null

    /** Stops the picture being drawn now (and any others queued for that scene). */
    fun stopPictures() {
        illustrator?.cancel()
        pictureJob?.cancel()
        pictureJob = null
        _ui.update { it.copy(illustrating = null, illustrateProgress = 0f, picStoryId = null) }
        toast("Picture stopped")
    }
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
            tts = newTts { ok ->
                ttsReady = ok
                if (ok) { applyVoice(tts!!); speak(key, text, fromHandsFree) } else toast("No text-to-speech voice found on this phone")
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
        applyVoice(t)
        // TextToSpeech has a length limit per call, so speak paragraph by paragraph.
        val parts = text.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
            .flatMap { it.chunked(3500) }
        parts.forEachIndexed { i, p ->
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null,
                if (i == parts.lastIndex) "last" else "p$i")
        }
        _ui.update { it.copy(speakingKey = key) }
    }

    // ---------- Story tools ----------

    /** Runs a short AI helper task with a status line; returns null on failure. */
    private suspend fun helper(label: String, prompt: String): String? {
        if (_ui.value.generating) { toast("Wait until the AI finishes writing"); return null }
        _ui.update { it.copy(busy = label) }
        return try {
            ensureEngine()
            guarded { engine.oneShot(prompt) }.trim()
        } catch (t: Throwable) {
            toast("Couldn't do that: ${t.message ?: t.javaClass.simpleName}"); null
        } finally {
            _ui.update { it.copy(busy = null) }
        }
    }

    private fun favourites(): String =
        _ui.value.stories.flatMap { it.messages }.filter { it.starred && !it.fromUser && !it.blocked }
            .sortedByDescending { it.time }.take(2).joinToString("\n---\n") { it.text.take(450) }

    /** Try again: removes the last message you sent (and anything after it) and sends it again. */
    fun retryLast() {
        val story = _ui.value.openStory ?: return
        if (_ui.value.generating) return
        val idx = story.messages.indexOfLast { it.fromUser }
        if (idx < 0) return
        val text = story.messages[idx].text
        updateStory(story.id) { it.copy(messages = it.messages.take(idx), stateUpTo = minOf(it.stateUpTo, idx)) }
        engine.resetConversation()
        send(text)
    }

    /** Edit a message you sent: everything after it is replaced by the AI's new answer. */
    fun editAndResend(idx: Int, newText: String) {
        val story = _ui.value.openStory ?: return
        if (_ui.value.generating || newText.isBlank()) return
        if (story.messages.getOrNull(idx)?.fromUser != true) return
        updateStory(story.id) { it.copy(messages = it.messages.take(idx),
            summaryUpTo = minOf(it.summaryUpTo, idx), stateUpTo = minOf(it.stateUpTo, idx)) }
        engine.resetConversation()
        send(newText.trim())
    }

    /** Rewrite / longer / shorter / mood change for the latest scene. */
    fun sceneAction(kind: String) {
        val ask = when (kind) {
            "rewrite" -> "Rewrite that last scene in a different way, keeping the same events."
            "longer" -> "Rewrite that last scene longer, with more detail, dialogue and feelings."
            "shorter" -> "Rewrite that last scene shorter and simpler."
            "simpler" -> "Rewrite that last scene using very simple everyday words and short sentences, like telling it to a friend. Keep the same events. No fancy or poetic words."
            else -> "Rewrite that last scene with a $kind mood."
        }
        send(ask)
    }

    /** Three ideas for the next scenario. */
    fun suggestNext(speakThem: Boolean = false) {
        val story = _ui.value.openStory ?: return
        viewModelScope.launch {
            val last = story.messages.lastOrNull { !it.fromUser && !it.blocked && !it.chapter }?.text?.take(3000) ?: ""
            val out = helper("Thinking of ideas…",
                "Suggest 3 different short ideas for what could happen next in this story. Each idea max 15 words, " +
                "one per line, no numbering, no extra text.\n\n" +
                (if (story.bible.isNotBlank()) "SETUP:\n${story.bible}\n\n" else "") +
                (if (story.summary.isNotBlank()) "MAIN POINTS:\n${story.summary}\n\n" else "") +
                "LATEST SCENE:\n$last") ?: return@launch
            val ideas = out.lines().map { it.trim().trimStart('-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
                .filter { it.length > 4 }.take(3)
            _ui.update { it.copy(nextIdeas = ideas) }
            if (speakThem && ideas.isNotEmpty()) {
                speak("${story.id}#ideas", "Here are some ideas. " + ideas.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString(" "), fromHandsFree = true)
            }
        }
    }

    fun clearIdeas() = _ui.update { it.copy(nextIdeas = emptyList()) }

    fun toggleStar(idx: Int) {
        val id = _ui.value.openStoryId ?: return
        updateStory(id) { s -> s.copy(messages = s.messages.mapIndexed { i, m -> if (i == idx) m.copy(starred = !m.starred) else m }) }
    }

    /** Starts a new chapter: a divider with a title (AI-made when left empty). */
    fun startChapter(title: String) {
        val story = _ui.value.openStory ?: return
        val n = story.messages.count { it.chapter } + 2
        viewModelScope.launch {
            val t = title.trim().ifBlank {
                if (story.messages.none { !it.fromUser }) "" else
                    helper("Naming the chapter…", "Give a short, exciting title (max 6 words) for the next chapter of this story. " +
                        "Only the title.\n\nMAIN POINTS:\n${story.summary}\n\nLATEST SCENE:\n" +
                        (story.messages.lastOrNull { !it.fromUser && !it.chapter }?.text?.take(2000) ?: ""))
                        ?.lines()?.firstOrNull()?.trim('"', '*', ' ', '#').orEmpty()
            }
            val label = "Chapter $n" + if (t.isNotBlank()) ": $t" else ""
            updateStory(story.id) { it.copy(messages = it.messages + ChatMessage(false, label, chapter = true)) }
        }
    }

    /** Copies the story up to scene [idx] into a new story, to try a different path. */
    fun branchFrom(idx: Int) {
        val story = _ui.value.openStory ?: return
        viewModelScope.launch {
            val newId = java.util.UUID.randomUUID().toString()
            val msgs = withContext(Dispatchers.IO) {
                val imgDir = java.io.File(getApplication<Application>().filesDir, "images/$newId").apply { mkdirs() }
                story.messages.take(idx + 1).map { m ->
                    m.copy(illustrations = m.illustrations.map { il ->
                        val src = java.io.File(il.path)
                        val dst = java.io.File(imgDir, src.name)
                        runCatching { src.copyTo(dst, overwrite = true) }
                        il.copy(path = dst.absolutePath)
                    })
                }
            }
            val copy = story.copy(id = newId, title = "${story.title} (other path)", messages = msgs, pinned = false,
                summary = if (story.summaryUpTo <= idx + 1) story.summary else "",
                summaryUpTo = if (story.summaryUpTo <= idx + 1) story.summaryUpTo else 0,
                stateUpTo = minOf(story.stateUpTo, idx + 1),
                createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
            repo.save(copy)
            refresh(openId = newId)
            toast("New path created. The original story is kept.")
        }
    }

    /** Asks the AI whether the latest scene contradicts the setup or main points. */
    fun checkConsistency() {
        val story = _ui.value.openStory ?: return
        val last = story.messages.lastOrNull { !it.fromUser && !it.blocked && !it.chapter } ?: return toast("No scene to check yet")
        viewModelScope.launch {
            val out = helper("Checking the story…",
                "Check the LATEST SCENE against the SETUP and MAIN POINTS. List any contradictions (wrong names, " +
                "a character acting against their nature, facts that don't match) in short bullet lines. " +
                "If everything matches, answer exactly: Everything is consistent.\n\n" +
                "SETUP:\n${story.bible.ifBlank { "(none)" }}\n\nMAIN POINTS:\n${story.summary.ifBlank { "(none yet)" }}\n\n" +
                "LATEST SCENE:\n${last.text.take(5000)}") ?: return@launch
            _ui.update { it.copy(info = "Consistency check" to out) }
        }
    }

    fun showMainPointsAloud() {
        val s = _ui.value.openStory ?: return
        speak("${s.id}#points", s.summary.ifBlank { "There are no main points yet." })
    }

    fun dismissInfo() = _ui.update { it.copy(info = null) }

    private fun detectNewCharacters(storyId: String, scenesText: String) {
        val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return
        viewModelScope.launch {
            val known = story.characters.joinToString(", ") { it.name }.ifBlank { "(none)" }
            val out = runCatching {
                guarded { engine.oneShot("List NEW named characters in these scenes who are not in this list: $known. " +
                    "One per line as: NAME | nature in a few words. If there are none, answer NONE.\n\nSCENES:\n${scenesText.takeLast(6000)}") }
            }.getOrNull() ?: return@launch
            val found = out.lines().map { it.trim().trimStart('-', '*', ' ') }
                .filter { it.contains("|") && !it.startsWith("NONE", true) }
                .map { val p = it.split("|"); StoryCharacter(p[0].trim(), p.getOrElse(1) { "" }.trim()) }
                .filter { c -> c.name.isNotBlank() && c.name.length < 30 && story.characters.none { it.name.equals(c.name, true) } }
                .take(3)
            if (found.isNotEmpty() && _ui.value.openStoryId == storyId) _ui.update { it.copy(suggestedChars = found) }
        }
    }

    // ---------- Story memory: looks, clothes, place, things, feelings of each character ----------

    private var memoryJob: Job? = null

    // ---------- About you: learned from what the user types, used in every chat ----------

    private var aboutJob: Job? = null

    /**
     * Every 3 of the user's own messages in a chat, the AI reads them and picks out lasting things:
     * facts/events they told, what they like or dislike in stories, and how they write.
     */
    fun learnAboutMe(storyId: String, force: Boolean = false) {
        if (!prefs.learnAboutMe && !force) return
        val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return
        val from = aboutStore.readUpTo(storyId).coerceAtMost(story.messages.size)
        val mine = story.messages.drop(from).filter { it.fromUser && !it.chapter && it.text.isNotBlank() }
        if (mine.isEmpty() || (!force && mine.size < 3)) { if (force) toast("Nothing new to learn yet"); return }
        if (aboutJob?.isActive == true) return
        val upTo = story.messages.size
        aboutJob = viewModelScope.launch {
            memoryJob?.join()
            _ui.update { it.copy(aboutBusy = true) }
            try {
                val known = _ui.value.aboutMe
                val prompt = "Read the USER MESSAGES below (what one person typed into a story app). Write down NEW lasting " +
                    "things about this person that will help write for them later. Three kinds, one per line:\n" +
                    "FACT: something they told about their life, work, people, places or events (for example: FACT: works at a school in Kerala)\n" +
                    "LIKES: what they want or don't want in stories (for example: LIKES: no flowery words; wants scenes to stay on the idea)\n" +
                    "STYLE: how they write (for example: STYLE: writes short messages in Manglish)\n" +
                    "Only things the person clearly said or clearly shows. Not story events about made-up characters. " +
                    "Short lines in simple words, at most 6 lines. Skip anything already in KNOWN. If nothing new, write NONE.\n\n" +
                    (if (known.isNotEmpty()) "KNOWN:\n" + known.takeLast(40).joinToString("\n") { "${it.kind.uppercase()}: ${it.text}" } + "\n\n" else "") +
                    "USER MESSAGES:\n" + mine.takeLast(12).joinToString("\n") { "- " + it.text.take(600) }
                ensureEngine()
                val out = guarded { engine.oneShot(prompt) }
                val list = known.toMutableList()
                var added = 0
                out.lines().forEach { raw ->
                    val line = raw.trim().trimStart('-', '*', '•', ' ').replace("**", "")
                    val kind = when {
                        line.startsWith("FACT:", true) -> AboutItem.FACT
                        line.startsWith("LIKES:", true) || line.startsWith("LIKE:", true) -> AboutItem.LIKES
                        line.startsWith("STYLE:", true) -> AboutItem.STYLE
                        else -> null
                    } ?: return@forEach
                    val text = line.substringAfter(":").trim().take(200)
                    if (text.length < 4 || text.equals("none", true) || AboutMeStore.isDuplicate(text, list)) return@forEach
                    list += AboutItem(java.util.UUID.randomUUID().toString(), kind, text)
                    added++
                }
                val trimmed = list.takeLast(AboutMeStore.MAX_ITEMS)
                if (added > 0) { aboutStore.save(trimmed); _ui.update { it.copy(aboutMe = trimmed) } }
                aboutStore.setReadUpTo(storyId, upTo)
                if (force) toast(if (added > 0) "Learned $added new things about you" else "Nothing new to learn")
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (force) toast("Couldn't learn: ${t.message}")
            } finally {
                _ui.update { it.copy(aboutBusy = false) }
            }
        }
    }

    fun setLearnAboutMe(on: Boolean) { prefs.learnAboutMe = on; _ui.update { it.copy(learnAboutMe = on) } }

    private fun saveAbout(items: List<AboutItem>) { aboutStore.save(items); _ui.update { it.copy(aboutMe = items) } }
    fun addAbout(kind: String, text: String) {
        if (text.isBlank()) return
        saveAbout(_ui.value.aboutMe + AboutItem(java.util.UUID.randomUUID().toString(), kind, text.trim()))
    }
    fun updateAbout(item: AboutItem) = saveAbout(_ui.value.aboutMe.map { if (it.id == item.id) item else it })
    fun deleteAbout(id: String) = saveAbout(_ui.value.aboutMe.filterNot { it.id == id })
    fun forgetAllAbout() = saveAbout(emptyList())

    /** Read every chat now (not only the newest messages). */
    fun learnFromAllChats() {
        viewModelScope.launch {
            for (s in _ui.value.stories) {
                learnAboutMe(s.id, force = false)
                aboutJob?.join()
            }
            toast("Finished reading your chats")
        }
    }

    /** Looks + clothes of each character, so pictures show them the same every time. */
    fun lookNotes(story: Story): String {
        val lines = story.charStates.filter { it.looks.isNotBlank() || it.wearing.isNotBlank() }
            .map { c -> "${c.name}: " + listOf(c.looks, c.wearing.takeIf { w -> w.isNotBlank() }?.let { w -> "wearing $w" })
                .filter { !it.isNullOrBlank() }.joinToString(", ") }
            .ifEmpty { story.characters.filter { it.details.isNotBlank() || it.nature.isNotBlank() }
                .map { "${it.name}: ${it.details.ifBlank { it.nature }}" } }
        return if (lines.isEmpty()) "" else lines.joinToString("\n",
            "\nWhen a character appears, always describe them with these exact looks and clothes so they look the same in every picture:\n")
    }

    /** First notes come from the story setup, so the memory is never empty for set-up characters. */
    private fun seededStates(story: Story): List<CharState> =
        if (story.charStates.isNotEmpty()) story.charStates
        else story.characters.map { CharState(it.name, who = it.nature, looks = it.details) }

    /**
     * After each scene (or every 2 scenes), the AI re-reads the newest scenes and updates the story
     * memory: who each character is, looks, clothes, where they are, what they carry, feelings…
     */
    fun updateMemory(storyId: String, force: Boolean = false) {
        val story = _ui.value.stories.firstOrNull { it.id == storyId } ?: return
        if (story.isChat) return
        val every = prefs.memoryEvery
        val newMsgs = story.messages.drop(story.stateUpTo.coerceAtMost(story.messages.size))
            .filter { !it.blocked && !it.chapter }
        val newScenes = newMsgs.count { !it.fromUser }
        if (!force && (every == 0 || newScenes < every)) return
        if (newScenes == 0) { if (force) toast("The story memory is already up to date"); return }
        if (memoryJob?.isActive == true) return
        if (_ui.value.generating) { if (force) toast("Wait until the AI finishes writing"); return }
        val upTo = story.messages.size
        memoryJob = viewModelScope.launch {
            _ui.update { it.copy(memoryBusyId = storyId) }
            try {
                val old = seededStates(story)
                val scenes = newMsgs.joinToString("\n\n") { (if (it.fromUser) "Scenario: " else "") + it.text }.takeLast(7000)
                val oldNotes = buildString {
                    val sc = story.scene
                    append("SCENE\nPlace: ${sc.place}\nTime: ${sc.time}\nWeather: ${sc.weather}\nOpen: ${sc.open}\n")
                    old.forEach { c ->
                        append("CHARACTER: ${c.name}\nSketch: ${c.who}\nLooks: ${c.looks}\nWearing: ${c.wearing}\nPlace: ${c.place}\nDoing: ${c.doing}\nLeft halfway: ${c.unfinished}\n" +
                            "Carrying: ${c.carrying}\nFeeling: ${c.feeling}\nWith others: ${c.relations}\n")
                    }
                }
                val prompt = "You keep the continuity notes of a story, so the next scene can continue correctly. " +
                    "Read the OLD NOTES and the NEW SCENES, then write the updated notes in exactly this format, " +
                    "short phrases in simple words:\n" +
                    "SCENE\nPlace: where the story is now\nTime: time of day, and which day\nWeather: weather now\n" +
                    "Open: things not finished yet (a promise, a danger, a secret, a question)\n" +
                    "CHARACTER: name\nSketch: character sketch in a few words, their nature (for example: cruel and proud / " +
                    "obedient and shy / kind but stubborn) and who they are\nLooks: age, face, hair, body\n" +
                    "Wearing: clothes and jewellery now\nPlace: where they are now\n" +
                    "Doing: what they are busy with at the end of the scene (for example: reading a book, cooking), so they can go back to it\n" +
                    "Left halfway: jobs they started earlier and did not finish, with the exact details (what, which one, where, how far done; for example: planting a mango sapling by the well, hole dug, sapling lying beside it). Keep it until the story says it is finished\nCarrying: things they hold or own now\n" +
                    "Feeling: mood now, and any injury\nWith others: how they feel about the other characters\n" +
                    "Repeat CHARACTER for each named character, at most 8, main characters first. Keep old details unless the " +
                    "new scenes change them. Leave a line empty if it is not known. Write none when something is over (a job finished, nothing carried any more). Do not invent. No other text.\n\n" +
                    (if (story.bible.isNotBlank()) "STORY SETUP:\n${story.bible}\n\n" else "") +
                    "OLD NOTES:\n$oldNotes\nNEW SCENES:\n$scenes"
                ensureEngine()
                val out = guarded { engine.oneShot(prompt) }
                val (scene, chars) = parseMemory(out, story.scene, old)
                if (chars.isEmpty() && scene == story.scene) return@launch
                updateStory(storyId) { it.copy(scene = scene, charStates = chars, stateUpTo = upTo) }
                if (force) toast("Story memory updated")
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (force) toast("Couldn't update the story memory: ${t.message}")
            } finally {
                _ui.update { it.copy(memoryBusyId = null) }
            }
        }
    }

    /** Reads the AI's notes. Anything the AI left empty keeps its old value. */
    private fun parseMemory(text: String, oldScene: SceneState, old: List<CharState>): Pair<SceneState, List<CharState>> {
        // "" = not said (keep the old value); CLEAR = the AI says it is over (job finished, nothing carried).
        val CLEAR = "\u0000"
        fun clean(v: String) = v.trim().trim('*', '-', ' ').let {
            when {
                it.isEmpty() || it.equals("unknown", true) || it.equals("n/a", true) || it.equals("not known", true) -> ""
                Regex("(?i)^(none|nothing|no|done|finished|none now)[.!]?$").matches(it) -> CLEAR
                else -> it
            }
        }.take(200)
        fun sc(v: String) = if (v == CLEAR) "" else v
        var scene = oldScene
        val found = mutableListOf<MutableMap<String, String>>()
        var inScene = false
        for (raw in text.lines()) {
            val line = raw.trim().trimStart('-', '*', '#', ' ').replace("**", "")
            if (line.isEmpty()) continue
            val key = line.substringBefore(":", "").trim().lowercase()
            val value = clean(line.substringAfter(":", ""))
            when {
                line.equals("SCENE", true) || key == "scene" -> { inScene = true }
                key == "character" -> { inScene = false; if (value.isNotBlank() && value != CLEAR) found += mutableMapOf("name" to value.take(40)) }
                inScene && value.isNotBlank() -> scene = when (key) {
                    "place" -> scene.copy(place = sc(value))
                    "time" -> scene.copy(time = sc(value))
                    "weather" -> scene.copy(weather = sc(value))
                    "open" -> scene.copy(open = sc(value))
                    else -> scene
                }
                !inScene && found.isNotEmpty() && value.isNotBlank() -> found.last()[key] = value
            }
        }
        val merged = old.toMutableList()
        found.take(10).forEach { m ->
            val name = m["name"].orEmpty()
            val i = merged.indexOfFirst { it.name.equals(name, true) }
            val base = if (i >= 0) merged[i] else CharState(name)
            fun pick(k: String, cur: String) = m[k]?.takeIf { it.isNotBlank() }?.let { if (it == CLEAR) "" else it } ?: cur
            val upd = base.copy(
                who = pick("sketch", base.who), looks = pick("looks", base.looks), wearing = pick("wearing", base.wearing),
                place = pick("place", base.place), carrying = pick("carrying", base.carrying),
                feeling = pick("feeling", base.feeling), relations = pick("with others", base.relations),
                doing = pick("doing", base.doing), unfinished = pick("left halfway", base.unfinished))
            if (i >= 0) merged[i] = upd else if (merged.size < 10) merged += upd
        }
        return scene to merged
    }

    fun saveCharState(story: Story, original: String?, c: CharState) {
        if (c.name.isBlank()) return
        updateStory(story.id) { s ->
            val list = seededStates(s).toMutableList()
            val i = list.indexOfFirst { it.name == (original ?: c.name) }
            if (i >= 0) list[i] = c.copy(name = c.name.trim()) else list += c.copy(name = c.name.trim())
            s.copy(charStates = list)
        }
    }

    fun deleteCharState(story: Story, name: String) =
        updateStory(story.id) { s -> s.copy(charStates = seededStates(s).filterNot { it.name == name }) }

    fun saveScene(story: Story, scene: SceneState) = updateStory(story.id) { it.copy(scene = scene) }

    fun setMemoryEvery(n: Int) { prefs.memoryEvery = n; _ui.update { it.copy(memoryEvery = n) } }

    /** What the story memory says, read aloud. */
    fun memoryAsSpeech(story: Story): String {
        val s = story.copy(charStates = seededStates(story))
        if (s.stateText.isBlank()) return "The story memory is empty. It fills in after the first scene."
        return s.stateText.replace(" | ", ". ").replace("- ", "").replace(":", ",")
    }

    fun acceptSuggestedChar(c: StoryCharacter) {
        addCharacter(c.name, c.nature)
        _ui.update { it.copy(suggestedChars = it.suggestedChars - c) }
    }

    fun dismissSuggestedChars() = _ui.update { it.copy(suggestedChars = emptyList()) }

    /** Opens a chat with one character of the current story. */
    fun talkToCharacter(name: String) {
        val story = _ui.value.openStory ?: return
        val c = story.characters.firstOrNull { it.name == name } ?: StoryCharacter(name)
        val s = Story(mode = Story.MODE_CHARACTER, title = "Talking to ${c.name}", characters = listOf(c),
            summary = story.summary, mainIdea = listOfNotNull(story.mainIdea.ifBlank { null }, "From the story “${story.title}”").joinToString(". "),
            genre = story.genre, setting = story.setting, setupDone = true)
        repo.save(s)
        refresh(openId = s.id)
    }

    /** Adds a translation of scene [idx] as a new message. */
    fun translate(idx: Int, language: String) {
        val story = _ui.value.openStory ?: return
        val m = story.messages.getOrNull(idx) ?: return
        viewModelScope.launch {
            val out = helper("Translating to $language…",
                "Translate this story text into $language. Keep the meaning, names and paragraphs. Only the translation.\n\n${m.text.take(6000)}")
                ?: return@launch
            updateStory(story.id) { it.copy(messages = it.messages + ChatMessage(false, out)) }
        }
    }

    // ---------- Phone check ----------

    fun recheckPhone() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PhoneCheck.run(getApplication()) }.getOrNull() }
            _ui.update { it.copy(phone = r, showPhoneCheck = r != null) }
        }
    }

    /** Applies the suggested memory size and threads, and picks (or starts downloading) the best model. */
    fun applyPhoneSuggestion() {
        val r = _ui.value.phone ?: return
        setContextSize(r.context)
        setThreads(r.threads)
        val m = allModels().firstOrNull { it.id == r.bestModelId }
        if (m != null) {
            if (ggufDownloader.isReady(m)) useModel(m.id) else {
                ggufDownloader.start(m)?.let { toast(it) } ?: toast("Downloading ${m.name}. It becomes active when ready.")
                prefs.activeModelId = m.id
                liteEngine.close(); ggufEngine.close()
                _ui.update { it.copy(activeModelId = m.id) }
            }
        }
        dismissPhoneCheck()
    }

    fun dismissPhoneCheck() {
        getApplication<Application>().getSharedPreferences("storyloom", 0).edit().putBoolean("phone_check_seen", true).apply()
        _ui.update { it.copy(showPhoneCheck = false) }
    }

    // ---------- Teach the AI ----------

    /** The taught facts / user stories that match this message (only those, so the list can grow). */
    private fun taughtFor(prompt: String, story: Story): String = runCatching {
        val lastScene = story.messages.lastOrNull { !it.fromUser && !it.blocked && !it.chapter }?.text?.takeLast(800) ?: ""
        KnowledgeStore.select(_ui.value.knowledge, "$prompt ${story.bible} ${story.title} $lastScene")
    }.getOrDefault("")

    private fun saveKnowledge(list: List<KnowledgeItem>) {
        knowledgeStore.save(list)
        _ui.update { it.copy(knowledge = list) }
    }

    fun addKnowledge(kind: String, title: String, text: String, alwaysUse: Boolean) {
        if (text.isBlank()) return toast("Write or paste something first")
        // A link pasted into the box: read the page instead of saving the link itself.
        val t = text.trim()
        if (Regex("^https?://\\S+$").matches(t)) return importKnowledgeLink(t)
        saveKnowledge(listOf(KnowledgeItem(kind = kind, title = title.trim(), text = text.trim(), alwaysUse = alwaysUse)) + _ui.value.knowledge)
        toast(if (kind == KnowledgeItem.KIND_STORY) "Story saved. The AI will learn its style." else "Saved. The AI will use this.")
    }

    fun updateKnowledge(item: KnowledgeItem) = saveKnowledge(_ui.value.knowledge.map { if (it.id == item.id) item else it })
    fun deleteKnowledge(id: String) = saveKnowledge(_ui.value.knowledge.filterNot { it.id == id })

    /**
     * Reads a shared chat or page (ChatGPT, Gemini, Grok share links…) and saves its text as a
     * note. Best effort: some share pages only show their text inside the browser.
     */
    fun importKnowledgeLink(url: String) {
        val u = url.trim()
        if (!u.startsWith("http")) return toast("Paste a link that starts with https://")
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Reading the link…") }
            try {
                val (title, text) = withContext(Dispatchers.IO) {
                    com.eduport.storyloom.ai.NetUse.during("Reading a link for Teach the AI") {
                        val c = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).apply {
                            instanceFollowRedirects = true; connectTimeout = 15_000; readTimeout = 20_000
                            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) StoryLoom")
                        }
                        val html = try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
                        val t = Regex("<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)?.trim().orEmpty()
                        val body = html
                            .replace(Regex("<(script|style|noscript)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
                            .replace(Regex("<br\\s*/?>|</p>|</div>|</li>|</h\\d>", RegexOption.IGNORE_CASE), "\n")
                            .replace(Regex("<[^>]+>"), " ")
                            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                            .replace("&lt;", "<").replace("&gt;", ">")
                            .lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.length > 1 }
                            .joinToString("\n")
                        t to body
                    }
                }
                var finalTitle = title; var finalText = text
                if (finalText.length < 300) {
                    // Page builds its text with JavaScript (Grok, ChatGPT, Gemini shares): read it like a browser.
                    _ui.update { it.copy(busy = "Opening the link like a browser… (up to 45 s)") }
                    val (t2, x2) = com.eduport.storyloom.ai.NetUse.start("Reading a link for Teach the AI").let {
                        try { com.eduport.storyloom.ai.PageReader.readRendered(getApplication(), u) }
                        finally { com.eduport.storyloom.ai.NetUse.end("Reading a link for Teach the AI") }
                    }
                    finalTitle = t2.ifBlank { title }; finalText = x2.trim()
                }
                if (finalText.length < 200) error("the page showed no chat text; it may need a login")
                saveKnowledge(listOf(KnowledgeItem(kind = KnowledgeItem.KIND_NOTE, title = finalTitle.ifBlank { "From a link" }.take(80),
                    text = finalText.take(60_000))) + _ui.value.knowledge)
                toast("Saved “${finalTitle.ifBlank { "the page" }.take(40)}”. You can open it to tidy it up.")
            } catch (t: Throwable) {
                toast("Couldn't read that link (${t.message}). Open it, copy the chat text and paste it with “Note” or “Story” instead.")
            } finally {
                _ui.update { it.copy(busy = null) }
            }
        }
    }

    /** Imports a .txt file as a story (or as facts, one per line). */
    fun importKnowledge(uri: Uri, kind: String) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val (name, text) = withContext(Dispatchers.IO) {
                    val n = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Imported"
                    val bytes = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    if (bytes.size > 3_000_000) error("File is too big (max 3 MB of text)")
                    n.substringBeforeLast('.') to String(bytes, Charsets.UTF_8)
                }
                if (text.isBlank()) error("The file is empty")
                if (kind == KnowledgeItem.KIND_FACT) {
                    val facts = text.lines().map { it.trim().trimStart('-', '*', '•', ' ') }.filter { it.length > 3 }.take(500)
                    saveKnowledge(facts.map { KnowledgeItem(kind = KnowledgeItem.KIND_FACT, text = it) } + _ui.value.knowledge)
                    toast("Added ${facts.size} facts")
                } else {
                    saveKnowledge(listOf(KnowledgeItem(kind = KnowledgeItem.KIND_STORY, title = name, text = text.trim())) + _ui.value.knowledge)
                    toast("Story “$name” added")
                }
            } catch (t: Throwable) {
                toast("Import failed: ${t.message}")
            }
        }
    }

    // ---------- In-app updates ----------

    fun checkForUpdate(manual: Boolean = true) {
        viewModelScope.launch {
            _ui.update { it.copy(checkingUpdate = true) }
            try {
                val info = updater.check()
                _ui.update { it.copy(update = info) }
                if (manual && info == null) toast("You have the latest version")
            } catch (t: Throwable) {
                if (manual) toast("Couldn't check for updates. Is the internet on?")
            } finally {
                _ui.update { it.copy(checkingUpdate = false) }
            }
        }
    }

    fun downloadUpdate() {
        val info = _ui.value.update ?: return
        updater.download(info)
        _ui.update { it.copy(updateProgress = 0f) }
        toast("Downloading StoryLoom v${info.version}…")
    }

    fun installUpdate() {
        updater.install()?.let { toast(it) }
    }

    fun dismissUpdate() = _ui.update { it.copy(update = null) }

    // ---------- Settings: language, look, lock ----------

    fun setStoryLanguage(v: String) { prefs.storyLanguage = v; engine.resetConversation(); _ui.update { it.copy(storyLanguage = v) } }
    fun setPictureStyle(v: String) { prefs.pictureStyle = v; _ui.update { it.copy(pictureStyle = v) } }
    fun setFontScale(v: Float) { prefs.fontScale = v; _ui.update { it.copy(fontScale = prefs.fontScale) } }
    fun setTheme(v: String) { prefs.theme = v; _ui.update { it.copy(theme = v) } }

    private fun hash(pin: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(("storyloom:$pin").toByteArray()).joinToString("") { "%02x".format(it) }

    fun setPin(pin: String) {
        if (pin.length < 4 || !pin.all { it.isDigit() }) return toast("Use at least 4 numbers")
        prefs.pinHash = hash(pin); _ui.update { it.copy(hasPin = true) }; toast("App lock is on")
    }

    fun removePin() { prefs.pinHash = ""; _ui.update { it.copy(hasPin = false, locked = false) }; toast("App lock is off") }

    fun unlock(pin: String): Boolean {
        val ok = hash(pin) == prefs.pinHash
        if (ok) _ui.update { it.copy(locked = false) }
        return ok
    }

    /** Called when the app goes to the background. */
    fun lockIfNeeded() {
        if (prefs.pinHash.isNotEmpty()) { stopSpeaking(); _ui.update { it.copy(locked = true) } }
    }

    // ---------- Phone care: heat and battery ----------

    /** Returns a warning when the phone is too hot or the battery too low for heavy work, else null. */
    private fun phoneTooHotOrLow(): String? {
        val b = getApplication<Application>().registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / maxOf(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100))
        val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return when {
            temp >= 44f -> "The phone is hot (${temp.toInt()}°C). Pictures are paused; let it cool down for a few minutes."
            level < 15 && !plugged -> "Battery is low ($level%). Plug in the charger to draw pictures."
            else -> null
        }
    }

    // ---------- Backup, restore and audio book ----------

    fun exportBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Saving backup…") }
            try {
                withContext(Dispatchers.IO) {
                    val files = getApplication<Application>().filesDir
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { os ->
                        java.util.zip.ZipOutputStream(os).use { zip ->
                            java.io.File(files, "about_me.json").takeIf { it.exists() }?.let { k ->
                                zip.putNextEntry(java.util.zip.ZipEntry("about_me.json"))
                                k.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                            java.io.File(files, "knowledge.json").takeIf { it.exists() }?.let { k ->
                                zip.putNextEntry(java.util.zip.ZipEntry("knowledge.json"))
                                k.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                            listOf("stories", "images").forEach { d ->
                                java.io.File(files, d).walkTopDown().filter { it.isFile }.forEach { f ->
                                    zip.putNextEntry(java.util.zip.ZipEntry(f.relativeTo(files).path))
                                    f.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                }
                            }
                        }
                    } ?: error("Couldn't open the file")
                }
                toast("Backup saved: all stories and pictures")
            } catch (t: Throwable) {
                toast("Backup failed: ${t.message}")
            } finally { _ui.update { it.copy(busy = null) } }
        }
    }

    fun importBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Restoring backup…") }
            try {
                val n = withContext(Dispatchers.IO) {
                    val files = getApplication<Application>().filesDir
                    var count = 0
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                        java.util.zip.ZipInputStream(ins).use { zip ->
                            while (true) {
                                val e = zip.nextEntry ?: break
                                val out = java.io.File(files, e.name).canonicalFile
                                // Only stories/ and images/, never outside the app folder.
                                val okRoots = listOf(java.io.File(files, "stories").canonicalPath + "/", java.io.File(files, "images").canonicalPath + "/")
                                val isKnowledge = (e.name == "knowledge.json" && out.path == java.io.File(files, "knowledge.json").canonicalPath) ||
                                    (e.name == "about_me.json" && out.path == java.io.File(files, "about_me.json").canonicalPath)
                                if (!e.isDirectory && (okRoots.any { out.path.startsWith(it) } || isKnowledge)) {
                                    out.parentFile?.mkdirs()
                                    out.outputStream().use { zip.copyTo(it) }
                                    if (e.name.endsWith(".json")) count++
                                }
                            }
                        }
                    } ?: error("Couldn't open the file")
                    count
                }
                refresh()
                _ui.update { it.copy(knowledge = knowledgeStore.load(), aboutMe = aboutStore.load()) }
                toast("Restored $n stories")
            } catch (t: Throwable) {
                toast("Restore failed: ${t.message}")
            } finally { _ui.update { it.copy(busy = null) } }
        }
    }

    /** Reads the whole story with the phone's voice into one WAV audio file and shares it. */
    fun makeAudioBook() {
        val story = _ui.value.openStory ?: return
        val parts = story.messages.filter { !it.fromUser && !it.blocked }
            .flatMap { it.text.split(Regex("\n\\s*\n")) }.map { it.trim().trimStart('#').trim() }
            .filter { it.isNotEmpty() }.flatMap { it.chunked(3500) }
        if (parts.isEmpty()) return toast("Nothing to read yet")
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Making the audio book… 0 of ${parts.size}") }
            val app = getApplication<Application>()
            val dir = java.io.File(app.cacheDir, "audiobook").apply { deleteRecursively(); mkdirs() }
            var engineTts: TextToSpeech? = null
            try {
                val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
                engineTts = newTts { ready.complete(it) }
                if (!ready.await()) error("No text-to-speech voice on this phone")
                applyVoice(engineTts)
                val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                var finished = 0
                engineTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        finished++
                        _ui.update { it.copy(busy = "Making the audio book… $finished of ${parts.size}") }
                        if (finished == parts.size) done.complete(Unit)
                    }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { done.completeExceptionally(IllegalStateException("voice error")) }
                })
                parts.forEachIndexed { i, p ->
                    if (engineTts.synthesizeToFile(p, null, java.io.File(dir, "p%04d.wav".format(i)), "a$i") != TextToSpeech.SUCCESS)
                        error("The phone's voice couldn't read part ${i + 1}")
                }
                kotlinx.coroutines.withTimeout(parts.size * 60_000L + 30_000L) { done.await() }
                val out = java.io.File(app.cacheDir, "exports/${story.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Story" }} audio book.wav")
                withContext(Dispatchers.IO) { joinWavs(parts.indices.map { java.io.File(dir, "p%04d.wav".format(it)) }, out) }
                Exporter.shareFile(app, out, "audio/wav")
            } catch (t: Throwable) {
                toast("Audio book failed: ${t.message}")
            } finally {
                engineTts?.shutdown()
                _ui.update { it.copy(busy = null) }
            }
        }
    }

    /** Joins WAV files with the same format into one WAV file, streaming (no big memory use). */
    private fun joinWavs(inputs: List<java.io.File>, out: java.io.File) {
        out.parentFile?.mkdirs()
        var headerLen = -1
        var dataLen = 0L
        java.io.RandomAccessFile(out, "rw").use { raf ->
            raf.setLength(0)
            inputs.filter { it.exists() }.forEach { f ->
                java.io.RandomAccessFile(f, "r").use { src ->
                    // Find the "data" chunk.
                    var i = 12L
                    val hdr = ByteArray(8)
                    while (i + 8 <= src.length()) {
                        src.seek(i); src.readFully(hdr)
                        val id = String(hdr, 0, 4, Charsets.US_ASCII)
                        val len = java.nio.ByteBuffer.wrap(hdr, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                        if (id == "data") {
                            if (headerLen < 0) {
                                val h = ByteArray((i + 8).toInt()); src.seek(0); src.readFully(h)
                                raf.write(h); headerLen = h.size
                            }
                            src.seek(i + 8)
                            var left = minOf(len, src.length() - i - 8)
                            val buf = ByteArray(1 shl 16)
                            while (left > 0) {
                                val n = src.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n <= 0) break
                                raf.write(buf, 0, n); left -= n; dataLen += n
                            }
                            break
                        }
                        i += 8 + len
                    }
                }
            }
            if (headerLen < 0) error("No audio was produced")
            fun le(v: Long) = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
            raf.seek(4); raf.write(le(headerLen - 8 + dataLen))
            raf.seek((headerLen - 4).toLong()); raf.write(le(dataLen))
        }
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
                val manual = !_ui.value.handsFree
                var partialBusy = false
                val audio = voice.record(
                    onLevel = { lvl -> _ui.update { it.copy(voiceLevel = lvl) } },
                    // Show the words live while talking.
                    onSnapshot = { snap ->
                        if (!partialBusy) {
                            partialBusy = true
                            viewModelScope.launch {
                                runCatching { voice.transcribe(snap) }.getOrNull()?.let { t ->
                                    if (_ui.value.listening) _ui.update { it.copy(liveText = t) }
                                }
                                partialBusy = false
                            }
                        }
                    },
                    silenceMs = if (manual) 2500 else 1400,
                )
                _ui.update { it.copy(listening = false, voiceLevel = 0f) }
                if (audio == null || audio.size < 8000) {
                    onNothingHeard(); return@launch
                }
                _ui.update { it.copy(voiceStatus = "Understanding…") }
                val text = voice.transcribe(audio)
                _ui.update { it.copy(voiceStatus = "") }
                if (text.isBlank()) { onNothingHeard(); return@launch }
                emptyListens = 0
                _ui.update { it.copy(liveText = "") }
                val st = _ui.value.openStory
                if (manual && !(st != null && !st.isChat && !st.setupDone)) {
                    // Voice typing: put the words in the text box so they can be edited before sending.
                    _ui.update { it.copy(dictation = ((it.dictation?.first ?: 0) + 1) to text) }
                } else handleVoice(text)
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

    fun dictationUsed() = _ui.update { it.copy(dictation = null) }

    fun cancelListening() {
        _ui.update { it.copy(liveText = "") }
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
        val lastAi = story?.messages?.indexOfLast { !it.fromUser && !it.blocked && !it.chapter } ?: -1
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
            t.startsWith("remember that ") || t.startsWith("remember ") -> {
                val fact = said.trim().replaceFirst(Regex("(?i)^remember( that)?\\s*"), "").trim()
                if (fact.isNotBlank()) addKnowledge(KnowledgeItem.KIND_FACT, "", fact.replaceFirstChar { it.uppercase() }, false)
                again()
            }
            t.contains("what happens next") || t.contains("give me ideas") || t == "ideas" -> {
                if (!story.isChat) suggestNext(speakThem = true) else again()
            }
            t.startsWith("new chapter") || t.startsWith("start a new chapter") || t.startsWith("start new chapter") -> {
                startChapter(said.substringAfter("chapter", "").trim(' ', ',', '.', ':')); again()
            }
            t.startsWith("check") && t.contains("story") -> { checkConsistency(); again() }
            t.startsWith("talk to ") && !story.isChat -> {
                val who = said.trim().substring(8).trim(' ', '.', '?')
                setHandsFree(false); talkToCharacter(story.characters.firstOrNull { it.name.equals(who, true) }?.name ?: who.replaceFirstChar { it.uppercase() })
            }
            t.startsWith("translate") && t.contains(" to ") -> {
                val lang = said.substringAfterLast(" to ").trim(' ', '.').replaceFirstChar { it.uppercase() }
                if (lastAi >= 0) translate(lastAi, lang); again()
            }
            t.contains("story memory") || t.contains("where is everyone") || t.contains("what are they wearing") ||
                t.contains("character sketch") -> {
                speak("${story.id}#memory", memoryAsSpeech(story), fromHandsFree = true)
            }
            t.contains("update memory") || t.contains("update the memory") -> { updateMemory(story.id, force = true); again() }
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

    // ---------- Reading voice ----------

    /** Uses Google's speech engine when installed (much more natural than many phone defaults). */
    private fun newTts(onReady: (Boolean) -> Unit): TextToSpeech {
        val app = getApplication<Application>()
        val google = "com.google.android.tts"
        val hasGoogle = runCatching { app.packageManager.getPackageInfo(google, 0) }.isSuccess
        return if (hasGoogle) TextToSpeech(app, { onReady(it == TextToSpeech.SUCCESS) }, google)
        else TextToSpeech(app) { onReady(it == TextToSpeech.SUCCESS) }
    }

    /** Offline English voices, best first. */
    private fun goodVoices(t: TextToSpeech): List<android.speech.tts.Voice> = runCatching {
        t.voices.orEmpty()
            .filter { it.locale.language == "en" && !it.isNetworkConnectionRequired &&
                !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }
                .thenByDescending { it.locale.country == "IN" }
                .thenByDescending { it.locale.country == "US" || it.locale.country == "GB" })
    }.getOrDefault(emptyList())

    private fun applyVoice(t: TextToSpeech) {
        runCatching {
            val list = goodVoices(t)
            val v = list.firstOrNull { it.name == prefs.ttsVoice } ?: list.firstOrNull()
            if (v != null) t.voice = v
            t.setSpeechRate(prefs.ttsRate)
            t.setPitch(prefs.ttsPitch)
        }
    }

    /** Fills the voice list for Settings › Talking. */
    fun loadVoices() {
        val t = tts
        if (t != null && ttsReady) {
            _ui.update { it.copy(voices = goodVoices(t).map { v -> v.name to voiceLabel(v) }) }
            return
        }
        tts = newTts { ok ->
            ttsReady = ok
            val e = tts ?: return@newTts
            if (ok) {
                applyVoice(e)
                _ui.update { it.copy(voices = goodVoices(e).map { v -> v.name to voiceLabel(v) }) }
            }
        }.also { e ->
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id != "last") return
                    _ui.update { it.copy(speakingKey = null) }
                    if (speakingForHandsFree && _ui.value.handsFree) viewModelScope.launch { startListening() }
                }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { _ui.update { it.copy(speakingKey = null) } }
            })
        }
    }

    private fun voiceLabel(v: android.speech.tts.Voice): String {
        val region = v.locale.displayCountry.ifBlank { v.locale.displayLanguage }
        val q = when {
            v.quality >= android.speech.tts.Voice.QUALITY_VERY_HIGH -> "very natural"
            v.quality >= android.speech.tts.Voice.QUALITY_HIGH -> "natural"
            else -> "basic"
        }
        val g = when {
            v.name.contains("female", true) -> " • female"
            v.name.contains("male", true) -> " • male"
            else -> ""
        }
        return "English ($region) • $q$g • ${v.name.substringAfterLast('-').take(10)}"
    }

    fun setTtsVoice(name: String) { prefs.ttsVoice = name; _ui.update { it.copy(ttsVoice = name) }; testVoice() }
    fun setTtsRate(v: Float) { prefs.ttsRate = v; _ui.update { it.copy(ttsRate = prefs.ttsRate) } }
    fun setTtsPitch(v: Float) { prefs.ttsPitch = v; _ui.update { it.copy(ttsPitch = prefs.ttsPitch) } }
    fun testVoice() = speak("voice-test-${System.nanoTime()}",
        "Sona stepped back from Arjun. She took a slow breath. The air in the small room felt thick.")

    /** Opens Android's voice settings, where better voices can be downloaded (then they work offline). */
    fun openVoiceSettings() {
        val app = getApplication<Application>()
        runCatching {
            app.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching { app.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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
