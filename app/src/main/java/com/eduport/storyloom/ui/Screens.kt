package com.eduport.storyloom.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eduport.storyloom.ai.ModelDownloader
import com.eduport.storyloom.data.ChatMessage
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.shape.CircleShape
import com.eduport.storyloom.data.Story
import com.eduport.storyloom.data.StoryCharacter
import com.eduport.storyloom.data.StoryLength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "v2.2.2 (code 7)", shown at the bottom of the home screen and Settings. */
val APP_VERSION = "v${com.eduport.storyloom.BuildConfig.VERSION_NAME} (code ${com.eduport.storyloom.BuildConfig.VERSION_CODE})"

/** Story text size chosen in Settings. */
val LocalFontScale = staticCompositionLocalOf { 1f }

val MOODS = listOf("funny", "scary", "sad", "romantic", "exciting", "calm")
val LANGUAGES = listOf("English", "Malayalam", "Hindi", "Tamil", "Kannada", "Telugu", "Arabic")
val STORY_LANGUAGES = listOf(com.eduport.storyloom.safety.ContentFilter.AUTO_LANGUAGE) + LANGUAGES

// ======================= Setup (first install) =======================

@Composable
fun SetupScreen(ui: UiState, vm: AppViewModel, onModels: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importModel(it) }
    }
    Scaffold { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.AutoStories, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("Welcome to StoryLoom", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "One-time setup: the app downloads its offline AI. After this, everything works without internet.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Spacer(Modifier.height(16.dp))

            val active = ui.models.firstOrNull { it.info.id == ui.activeModelId }?.info
            SetupCard("1. Story AI: ${active?.name ?: "Gemma 4 E2B"} (required)") {
                when (val s = ui.modelState) {
                    is ModelDownloader.State.Downloading -> {
                        LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth())
                        Text(s.detail.ifEmpty { "${s.downloadedMb} MB of ${s.totalMb} MB" })
                        Hint("Keeps going in the background")
                    }
                    is ModelDownloader.State.Failed -> {
                        Text(s.reason, color = MaterialTheme.colorScheme.error)
                        Button(onClick = { vm.downloadModel(ui.activeModelId) }) { Text("Retry download") }
                    }
                    ModelDownloader.State.Ready -> Text("Ready ✓")
                    ModelDownloader.State.Missing -> Button(onClick = { vm.downloadModel(ui.activeModelId) }) { Text("Download") }
                }
                if (ui.engineStatus.isNotEmpty()) Text(ui.engineStatus)
                if (active?.isBuiltin != false) {
                    TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Already have the .litertlm file? Import it") }
                }
                OutlinedButton(onClick = onModels) { Text("Choose a different AI model") }
            }
            Spacer(Modifier.height(12.dp))
            PictureModelsCard(ui, vm)
            Spacer(Modifier.height(24.dp))
            TextButton(onClick = vm::skipSetup) { Text("Continue to the app (finish downloads later)") }
        }
    }
}

@Composable
private fun SetupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().widthIn(max = 640.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
fun PictureModelsCard(ui: UiState, vm: AppViewModel, title: String = "2. Picture AI (optional, ~3.7 GB)") {
    SetupCard(title) {
        Text("Draws pictures in between your stories. Each picture takes about 1–3 minutes on the tablet.")
        val d = ui.pictureDownload
        var confirmAgain by remember { mutableStateOf(false) }
        when {
            ui.pictureModelsReady -> {
                Text("Ready ✓")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = vm::repairPictureModels) {
                        Icon(Icons.Default.Build, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Repair")
                    }
                    TextButton(onClick = { confirmAgain = true }) { Text("Download again") }
                }
                Hint("Pictures failing? Repair checks the files on your phone and downloads only what is missing.")
            }
            d.running -> {
                LinearProgressIndicator(progress = { d.progress }, Modifier.fillMaxWidth())
                Text("${(d.progress * 100).toInt()}% • ${d.label}")
                Hint("Keep the app open while the picture AI downloads")
            }
            else -> {
                d.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::downloadPictureModels) { Text(if (d.error != null) "Retry" else "Download picture AI") }
                    if (d.error != null) TextButton(onClick = { confirmAgain = true }) { Text("Start again from zero") }
                }
            }
        }
        if (confirmAgain) AlertDialog(
            onDismissRequest = { confirmAgain = false },
            title = { Text("Download the picture AI again?") },
            text = { Text("This deletes the picture AI files (about 3.7 GB) and downloads them fresh. Use Wi-Fi.") },
            confirmButton = { TextButton(onClick = { confirmAgain = false; vm.redownloadPictureModels() }) { Text("Download again") } },
            dismissButton = { TextButton(onClick = { confirmAgain = false }) { Text("Cancel") } },
        )
    }
}

// ======================= Home: list of story chats =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(ui: UiState, vm: AppViewModel, onSettings: () -> Unit, onModels: () -> Unit, onLibrary: () -> Unit = {}) {
    var query by remember { mutableStateOf("") }
    var renameId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    val list = ui.stories.filter {
        query.isBlank() || it.title.contains(query, true) || it.messages.any { m -> m.text.contains(query, true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("StoryLoom", fontWeight = FontWeight.Bold) },
                actions = {
                    FilterBadge(ui.adultFilterOn)
                    IconButton(onClick = onLibrary) { Icon(Icons.Default.PhotoLibrary, "Picture library") }
                    IconButton(onClick = onModels) { Icon(Icons.Default.Memory, "AI models") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = { vm.newStory(chatMode = true) }) {
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Forum, null); Spacer(Modifier.width(6.dp)); Text("New chat")
                    }
                }
                ExtendedFloatingActionButton(onClick = { vm.newStory() }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New story") })
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (ui.modelState !is ModelDownloader.State.Ready) DownloadBanner(ui)
            ui.update?.let { UpdateBanner(ui, vm) }
            if (ui.showPhoneCheck) Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { PhoneCheckCard(ui, vm, compact = false, firstRun = true) }
            Box(Modifier.weight(1f)) { Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text("Search stories") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AutoStories, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                        Text(if (query.isBlank()) "No stories yet. Tap “New story” to begin." else "No matches")
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = { it.id }) { s ->
                        var menu by remember { mutableStateOf(false) }
                        val cover = s.messages.flatMap { it.illustrations }.firstOrNull()?.path
                        Card(Modifier.fillMaxWidth().clickable { vm.openStory(s.id) }) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (cover != null) LocalImage(cover, Modifier.fillMaxSize())
                                    else Icon(if (s.isChat) Icons.Default.Forum else Icons.Default.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (s.pinned) Icon(Icons.Default.PushPin, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                                        Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(s.preview, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(fmtDate(s.updatedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text(if (s.pinned) "Unpin" else "Pin") }, onClick = { vm.togglePin(s.id); menu = false })
                                        DropdownMenuItem(text = { Text("Rename") }, onClick = { renameId = s.id; menu = false })
                                        DropdownMenuItem(text = { Text("Delete") }, onClick = { deleteId = s.id; menu = false })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            } }
            Text("StoryLoom $APP_VERSION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 6.dp, top = 2.dp))
        }
    }

    renameId?.let { id ->
        val story = ui.stories.firstOrNull { it.id == id }
        var name by remember(id) { mutableStateOf(story?.title ?: "") }
        AlertDialog(
            onDismissRequest = { renameId = null },
            title = { Text("Rename story") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameStory(id, name); renameId = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameId = null }) { Text("Cancel") } },
        )
    }
    deleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete this story?") },
            text = { Text("The story and its pictures will be removed from this tablet.") },
            confirmButton = { TextButton(onClick = { vm.deleteStory(id); deleteId = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DownloadBanner(ui: UiState) {
    val s = ui.modelState
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            when (s) {
                is ModelDownloader.State.Downloading -> {
                    Text("Downloading the story AI… ${(s.progress * 100).toInt()}%")
                    LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                    if (s.detail.isNotEmpty()) Text(s.detail, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
                is ModelDownloader.State.Failed -> Text("AI model download failed. Tap the chip icon (AI models) to retry.")
                else -> Text("The AI model isn't downloaded yet. Tap the chip icon (AI models) to download one.")
            }
        }
    }
}

@Composable
private fun FilterBadge(on: Boolean) {
    AssistChip(
        onClick = {},
        label = { Text(if (on) "18+ blocked" else "TEST • 18+ block off") },
        colors = if (on) AssistChipDefaults.assistChipColors() else AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.errorContainer, labelColor = MaterialTheme.colorScheme.onErrorContainer,
            leadingIconContentColor = MaterialTheme.colorScheme.onErrorContainer),
        leadingIcon = { Icon(if (on) Icons.Default.Shield else Icons.Default.RemoveModerator, null, Modifier.size(18.dp)) },
        modifier = Modifier.padding(end = 4.dp),
    )
}

// ======================= Chat: one story =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit, onSettings: () -> Unit) {
    val story = ui.openStory ?: return
    // Only show writing / picture progress in the chat it belongs to.
    val busyHere = ui.generating && ui.genStoryId == story.id
    val busyElsewhere = ui.generating && !busyHere
    val picHere = ui.illustrating != null && (ui.picStoryId == null || ui.picStoryId == story.id)
    val illustratingHere = if (picHere) ui.illustrating else null
    val ctx = LocalContext.current
    var input by remember(story.id) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var showPoints by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    // Voice typing: the words go into the box so they can be edited before sending.
    LaunchedEffect(ui.dictation?.first) {
        ui.dictation?.let { (_, t) -> input = (input.trimEnd() + " " + t).trim(); vm.dictationUsed() }
    }
    var showChapter by remember { mutableStateOf(false) }
    var showTalkTo by remember { mutableStateOf(false) }
    val withMic = rememberMicPermission(vm)
    val listState = rememberLazyListState()
    val itemCount = story.messages.size + (if (busyHere) 1 else 0)

    // Follow the writing only while you're at the bottom. If you scroll up to read, the page stays put.
    var followBottom by remember(story.id) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (moving, canGoDown) ->
            if (moving) followBottom = !canGoDown
        }
    }
    // Opening a story or sending your own message brings you to the bottom. When the AI finishes,
    // the page only moves if you were already following at the bottom: no jump if you scrolled up.
    var seenCount by remember(story.id) { mutableStateOf(-1) }
    LaunchedEffect(story.id, story.messages.size, busyHere) {
        val n = story.messages.size
        val opened = seenCount < 0
        val userSent = n > seenCount && story.messages.lastOrNull()?.fromUser == true
        seenCount = n
        if (itemCount == 0) return@LaunchedEffect
        if (opened || userSent) { followBottom = true; listState.scrollToItem(itemCount - 1, Int.MAX_VALUE / 4) }
        else if (followBottom && !listState.isScrollInProgress) listState.scrollToItem(itemCount - 1, Int.MAX_VALUE / 4)
    }
    // While writing: keep the newest words in view, a little at a time, without jumping to the start of the scene.
    LaunchedEffect(ui.streamingText.length) {
        if (busyHere && followBottom && itemCount > 0) listState.scrollToItem(itemCount - 1, Int.MAX_VALUE / 4)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Column {
                        Text(story.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val model = ui.models.firstOrNull { it.info.id == ui.activeModelId }?.info?.name ?: ""
                        Text(listOf(model, ui.lastSpeed).filter { it.isNotBlank() }.joinToString("  •  "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                    }
                },
                actions = {
                    if (!story.isChat) IconButton(onClick = { showMemory = true }) {
                        Icon(Icons.Default.Face, "Story memory: characters, looks, clothes, places")
                    }
                    IconButton(onClick = { withMic { vm.setHandsFree(!ui.handsFree) } }) {
                        Icon(if (ui.handsFree) Icons.Default.HeadsetMic else Icons.Default.Headset,
                            if (ui.handsFree) "Hands-free on" else "Hands-free",
                            tint = if (ui.handsFree) MaterialTheme.colorScheme.secondary else LocalContentColor.current)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (!story.isChat) {
                                DropdownMenuItem(text = { Text("Characters & story setup") }, leadingIcon = { Icon(Icons.Default.Groups, null) },
                                    onClick = { menu = false; vm.editSetup() })
                                DropdownMenuItem(text = { Text("Story memory (characters, looks, places)") }, leadingIcon = { Icon(Icons.Default.Face, null) },
                                    onClick = { menu = false; showMemory = true })
                                DropdownMenuItem(text = { Text("Main points (what happened)") }, leadingIcon = { Icon(Icons.Default.Checklist, null) },
                                    onClick = { menu = false; showPoints = true })
                                DropdownMenuItem(text = { Text("What happens next? (ideas)") }, leadingIcon = { Icon(Icons.Default.Lightbulb, null) },
                                    onClick = { menu = false; vm.suggestNext() })
                                DropdownMenuItem(text = { Text("Start a new chapter") }, leadingIcon = { Icon(Icons.Default.Bookmark, null) },
                                    onClick = { menu = false; showChapter = true })
                                DropdownMenuItem(text = { Text("Check the story for mistakes") }, leadingIcon = { Icon(Icons.Default.FactCheck, null) },
                                    onClick = { menu = false; vm.checkConsistency() })
                                DropdownMenuItem(text = { Text("Talk to a character") }, leadingIcon = { Icon(Icons.Default.RecordVoiceOver, null) },
                                    onClick = { menu = false; showTalkTo = true })
                            }
                            DropdownMenuItem(text = { Text("Make an audio book") }, leadingIcon = { Icon(Icons.Default.Headphones, null) },
                                onClick = { menu = false; vm.makeAudioBook() })
                            DropdownMenuItem(text = { Text("Export as PDF") }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                                onClick = { menu = false; Exporter.sharePdf(ctx, story) })
                            DropdownMenuItem(text = { Text("Export as text") }, leadingIcon = { Icon(Icons.Default.IosShare, null) },
                                onClick = { menu = false; Exporter.shareText(ctx, story) })
                            DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Default.Settings, null) },
                                onClick = { menu = false; onSettings() })
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding().navigationBarsPadding()) {
                val status = ui.engineStatus.ifEmpty { illustratingHere ?: (if (busyHere && ui.streamingText.isNotEmpty()) ui.genStatus else "") }
                if (status.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text(status, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (illustratingHere != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(progress = { ui.illustrateProgress }, Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)))
                        Spacer(Modifier.width(8.dp))
                        Text("${(ui.illustrateProgress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = vm::stopPictures) {
                            Icon(Icons.Default.Stop, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Stop")
                        }
                    }
                }
                ui.busy?.let { b ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text(b, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (ui.suggestedChars.isNotEmpty() && !story.isChat) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("New characters:", style = MaterialTheme.typography.labelMedium)
                        ui.suggestedChars.forEach { c ->
                            AssistChip(onClick = { vm.acceptSuggestedChar(c) }, leadingIcon = { Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp)) },
                                label = { Text("Add ${c.name}" + if (c.nature.isNotBlank()) " (${c.nature.take(24)})" else "") })
                        }
                        IconButton(onClick = vm::dismissSuggestedChars) { Icon(Icons.Default.Close, "Dismiss") }
                    }
                }
                if (!story.isCharacter) ChatLengthChip(ui, vm, story.isChat)
                if (!story.isChat && (!story.scene.isEmpty || ui.memoryBusyId == story.id)) {
                    Surface(onClick = { showMemory = true }, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ui.memoryBusyId == story.id) {
                                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Updating story memory…", style = MaterialTheme.typography.labelMedium)
                            } else {
                                Icon(Icons.Default.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(listOf(story.scene.place, story.scene.time, story.scene.weather).filter { it.isNotBlank() }.joinToString("  •  "),
                                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                Text("${story.charStates.size} 👤", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
                if (ui.nextIdeas.isNotEmpty() && !busyHere) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ideas for the next scene (tap one):", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = vm::clearIdeas) { Icon(Icons.Default.Close, "Close ideas") }
                        }
                        ui.nextIdeas.forEach { idea ->
                            SuggestionChip(onClick = { vm.clearIdeas(); vm.send(idea) }, label = { Text(idea) })
                        }
                    }
                }
                if (story.messages.isNotEmpty() && !busyHere && !story.isChat && ui.nextIdeas.isEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuggestionChip(onClick = { vm.send("Continue the story") }, label = { Text("Continue") })
                        SuggestionChip(onClick = { vm.suggestNext() }, label = { Text("💡 What happens next?") })
                        SuggestionChip(onClick = { vm.sceneAction("longer") }, label = { Text("Longer") })
                        SuggestionChip(onClick = { vm.sceneAction("simpler") }, label = { Text("Simpler words") })
                        SuggestionChip(onClick = { vm.sceneAction("shorter") }, label = { Text("Shorter") })
                        SuggestionChip(onClick = { vm.sceneAction("rewrite") }, label = { Text("Rewrite") })
                    }
                }
                VoiceBar(ui, vm)
                if (busyElsewhere) Text("The AI is writing in another chat. You can send here when it's done.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    // One steady bar: the same buttons in the same places whether or not you are typing.
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                            IconButton(onClick = { withMic { if (ui.listening) vm.finishListening() else vm.startListening() } },
                                enabled = !busyHere) {
                                Icon(if (ui.listening) Icons.Default.StopCircle else Icons.Default.Mic,
                                    if (ui.listening) "Stop voice typing" else "Voice typing",
                                    tint = if (ui.listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                            val shown = if (ui.listening && ui.liveText.isNotBlank()) (input.trimEnd() + " " + ui.liveText).trim() else input
                            TextField(
                                value = shown, onValueChange = { if (!ui.listening) input = it },
                                readOnly = ui.listening,
                                placeholder = { Text(when {
                                    ui.listening -> "Listening… speak now"
                                    story.isCharacter -> "Say something to ${story.characters.firstOrNull()?.name ?: "them"}…"
                                    story.isChat -> "Ask anything…"
                                    story.messages.isEmpty() -> "Describe the first scenario…"
                                    else -> "Next scenario, or ask for a change…"
                                }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                ),
                                modifier = Modifier.weight(1f), maxLines = 6,
                            )
                            IconButton(onClick = { vm.createImage(input); input = "" },
                                enabled = input.isNotBlank() && !busyHere && illustratingHere == null && ui.pictureModelsReady) {
                                Icon(Icons.Default.Image, "Make a picture of this")
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (busyHere) {
                        FilledIconButton(onClick = vm::stop, modifier = Modifier.size(52.dp)) { Icon(Icons.Default.Stop, "Stop") }
                    } else {
                        FilledIconButton(onClick = { vm.send(input); input = "" }, enabled = input.isNotBlank() && !ui.listening && !busyElsewhere,
                            modifier = Modifier.size(52.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send")
                        }
                    }
                }
            }
        },
    ) { pad ->
        val scope = rememberCoroutineScope()
        Box(Modifier.padding(pad).fillMaxSize()) {
        if (listState.canScrollForward && itemCount > 2) {
            SmallFloatingActionButton(
                onClick = { scope.launch { listState.animateScrollToItem(maxOf(0, itemCount - 1)) } },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).zIndex(1f),
            ) { Icon(Icons.Default.KeyboardArrowDown, "Jump to the latest") }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (story.messages.isEmpty() && !busyHere) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.secondary)
                        if (story.isChat && !story.isCharacter && ui.pictureModelsReady) {
                            Text("Tip: type “create a portrait of an old fisherman” (or tap the picture button) to get a picture.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(bottom = 8.dp))
                        }
                        if (story.isCharacter) {
                            Text("You're talking to ${story.characters.firstOrNull()?.name}.", style = MaterialTheme.typography.titleMedium)
                            Text("Ask how they feel, what they remember, or what they'll do next.")
                        } else if (story.isChat) {
                            Text("Ask me anything. Everything stays on this phone.", style = MaterialTheme.typography.titleMedium)
                        } else {
                            Text("Tell the story one scenario at a time.", style = MaterialTheme.typography.titleMedium)
                            Text("I'll turn each one into a full scene and keep the story going.")
                            Text("“A boy finds a talking kite on a rainy day in Kochi”", fontStyle = FontStyle.Italic)
                        }
                    }
                }
            }
            val lastAi = story.messages.indexOfLast { !it.fromUser && !it.blocked && !it.chapter }
            itemsIndexed(story.messages) { idx, m ->
                val speakKey = "${story.id}#$idx"
                if (m.chapter) ChapterDivider(m.text)
                else MessageItem(m, onIllustrate = if (!m.fromUser && !m.blocked && ui.pictureModelsReady && illustratingHere == null && !story.isChat)
                    ({ vm.illustrate(story.id, idx) }) else null,
                    speaking = ui.speakingKey == speakKey,
                    onSpeak = { vm.speak(speakKey, m.text) },
                    sceneTools = if (!m.fromUser && !m.blocked && !busyHere) SceneTools(
                        isLast = idx == lastAi && !story.isChat,
                        isStory = !story.isChat,
                        onStar = { vm.toggleStar(idx) },
                        onAction = vm::sceneAction,
                        onTranslate = { lang -> vm.translate(idx, lang) },
                        onBranch = { vm.branchFrom(idx) },
                    ) else null,
                    onRetry = if (m.blocked && idx == story.messages.lastIndex && !busyHere &&
                        story.messages.any { it.fromUser }) ({ vm.retryLast() }) else null,
                    onEdit = if (m.fromUser && !busyHere) ({ t: String -> vm.editAndResend(idx, t) }) else null)
            }
            if (busyHere) {
                item {
                    // Same card, padding and footer height as the finished scene, so nothing moves when it ends.
                    AiCard {
                        if (ui.streamingText.isEmpty()) {
                            Text("…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline)
                        } else StoryText(ui.streamingText, emptyList(), typing = true)
                        val words = ui.streamingText.split(Regex("\\s+")).count { it.isNotBlank() }
                        if (words > 40) Text("$words words", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(top = 6.dp))
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(ui.genStatus.ifEmpty { "Writing…" }, style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        }
    }

    if (showPoints) MainPointsDialog(story.summary, onSave = vm::setMainPoints, onDismiss = { showPoints = false })
    if (showMemory) StoryMemorySheet(story, ui, vm, onDismiss = { showMemory = false })
    if (showChapter) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChapter = false },
            title = { Text("Start a new chapter") },
            text = { OutlinedTextField(title, { title = it }, label = { Text("Chapter title (or leave empty for an AI title)") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.startChapter(title); showChapter = false }) { Text("Start") } },
            dismissButton = { TextButton(onClick = { showChapter = false }) { Text("Cancel") } },
        )
    }
    if (showTalkTo) {
        var other by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTalkTo = false },
            title = { Text("Talk to a character") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    story.characters.forEach { c ->
                        OutlinedButton(onClick = { showTalkTo = false; vm.talkToCharacter(c.name) }, modifier = Modifier.fillMaxWidth()) {
                            Text(c.name + if (c.nature.isNotBlank()) " — ${c.nature.take(30)}" else "")
                        }
                    }
                    OutlinedTextField(other, { other = it }, label = { Text("Or type a name") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { showTalkTo = false; vm.talkToCharacter(other.trim()) }, enabled = other.isNotBlank()) { Text("Talk") } },
            dismissButton = { TextButton(onClick = { showTalkTo = false }) { Text("Cancel") } },
        )
    }
    ui.info?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = vm::dismissInfo,
            title = { Text(title) },
            text = { SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = { TextButton(onClick = vm::dismissInfo) { Text("OK") } },
        )
    }
}

@Composable
private fun ChapterDivider(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f))
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp))
        HorizontalDivider(Modifier.weight(1f))
    }
}

class SceneTools(
    val isLast: Boolean,
    val isStory: Boolean,
    val onStar: () -> Unit,
    val onAction: (String) -> Unit,
    val onTranslate: (String) -> Unit,
    val onBranch: () -> Unit,
)

@Composable
private fun MainPointsDialog(text: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Main points (story memory)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The AI reads these before every scene. They update by themselves after a few scenes. " +
                    "You can fix them or add your own notes, like “Meera is afraid of water”.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp),
                    placeholder = { Text("Nothing yet. Main points appear after a few scenes, or write your own.") })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(t); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows "Listening…" with a loudness bar, or what the voice is doing. */
@Composable
private fun VoiceBar(ui: UiState, vm: AppViewModel) {
    if (!ui.listening && ui.voiceStatus.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(ui.voiceStatus.ifEmpty { "Listening…" }, style = MaterialTheme.typography.bodyMedium)
                if (ui.listening) LinearProgressIndicator(progress = { ui.voiceLevel }, Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            if (ui.listening) {
                TextButton(onClick = vm::finishListening) { Text("Done") }
                TextButton(onClick = vm::cancelListening) { Text("Cancel") }
            }
        }
    }
}

/** Runs [action] once microphone permission is granted (asks the first time). */
@Composable
fun rememberMicPermission(vm: AppViewModel): ((() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.invoke()
        else vm.toast("Microphone permission is needed to talk. You can allow it in Settings › Apps › StoryLoom › Permissions.")
        pending = null
    }
    return { action ->
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else { pending = action; launcher.launch(Manifest.permission.RECORD_AUDIO) }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun MessageItem(
    m: ChatMessage, onIllustrate: (() -> Unit)?, speaking: Boolean, onSpeak: () -> Unit, sceneTools: SceneTools? = null,
    onRetry: (() -> Unit)? = null, onEdit: ((String) -> Unit)? = null,
) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    when {
        m.fromUser -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                    modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { menu = true })) {
                    Text(m.text, Modifier.padding(12.dp).widthIn(max = 520.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (onEdit != null) DropdownMenuItem(text = { Text("Edit and send again") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menu = false; editing = true })
                    DropdownMenuItem(text = { Text("Copy") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = { menu = false; clipboard.setText(androidx.compose.ui.text.AnnotatedString(m.text)) })
                }
            }
        }
        m.blocked -> Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Block, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(8.dp)); Text(m.text, color = MaterialTheme.colorScheme.onErrorContainer)
                }
                if (onRetry != null) {
                    FilledTonalButton(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Try again")
                    }
                }
            }
        }
        else -> AiCard {
            run {
                StoryText(m.text, m.illustrations)
                val words = remember(m.text) { m.text.split(Regex("\\s+")).count { it.isNotBlank() } }
                if (words > 40) Text("$words words", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onSpeak) {
                        Icon(if (speaking) Icons.Default.Stop else Icons.Default.VolumeUp, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (speaking) "Stop" else "Read aloud")
                    }
                    sceneTools?.let { t ->
                        IconButton(onClick = t.onStar) {
                            Icon(if (m.starred) Icons.Default.Star else Icons.Default.StarBorder,
                                if (m.starred) "Favourite" else "Mark as favourite",
                                tint = if (m.starred) MaterialTheme.colorScheme.secondary else LocalContentColor.current)
                        }
                        var more by remember { mutableStateOf(false) }
                        var sub by remember { mutableStateOf("") }
                        Box {
                            IconButton(onClick = { more = true; sub = "" }) { Icon(Icons.Default.MoreHoriz, "Scene options") }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                when (sub) {
                                    "mood" -> MOODS.forEach { mood ->
                                        DropdownMenuItem(text = { Text(mood.replaceFirstChar { it.uppercase() }) }, onClick = { more = false; t.onAction(mood) })
                                    }
                                    "lang" -> LANGUAGES.forEach { l ->
                                        DropdownMenuItem(text = { Text(l) }, onClick = { more = false; t.onTranslate(l) })
                                    }
                                    else -> {
                                        if (t.isLast) {
                                            DropdownMenuItem(text = { Text("Rewrite") }, onClick = { more = false; t.onAction("rewrite") })
                                            DropdownMenuItem(text = { Text("Make longer") }, onClick = { more = false; t.onAction("longer") })
                                            DropdownMenuItem(text = { Text("Make shorter") }, onClick = { more = false; t.onAction("shorter") })
                                            DropdownMenuItem(text = { Text("Simpler words") }, onClick = { more = false; t.onAction("simpler") })
                                            DropdownMenuItem(text = { Text("Change mood…") }, onClick = { sub = "mood" })
                                        }
                                        DropdownMenuItem(text = { Text("Translate…") }, onClick = { sub = "lang" })
                                        if (t.isStory) DropdownMenuItem(text = { Text("Try another path from here") }, onClick = { more = false; t.onBranch() })
                                    }
                                }
                            }
                        }
                    }
                    if (onIllustrate != null) {
                        TextButton(onClick = onIllustrate) {
                            Icon(Icons.Default.Brush, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(if (m.illustrations.isEmpty()) "Add pictures" else "Add more pictures")
                        }
                    }
                }
            }
        }
    }
    if (editing && onEdit != null) EditMessageDialog(m.text, onEdit) { editing = false }
}

@Composable
private fun EditMessageDialog(text: String, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit your message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                Text("The AI's answer to this message (and anything after it) will be written again.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        },
        confirmButton = { TextButton(onClick = { onSend(t); onDismiss() }, enabled = t.isNotBlank()) { Text("Send") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The AI's card: the same while writing and when finished, so the screen doesn't change shape. */
@Composable
private fun AiCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp), content = content)
    }
}

/** Story text with pictures placed in between the paragraphs. [typing] adds a blinking cursor at the end. */
@Composable
private fun StoryText(text: String, illustrations: List<com.eduport.storyloom.data.Illustration>, typing: Boolean = false) {
    val paras = text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
    val blink = if (typing) {
        val t = rememberInfiniteTransition(label = "cursor")
        t.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "cursor").value
    } else 0f
    val cursorColor = MaterialTheme.colorScheme.primary
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            paras.forEachIndexed { i, p ->
                val isTitle = i == 0 && p.length < 80 && !p.trim().endsWith(".")
                val clean = p.trim().removePrefix("#").removePrefix("#").trim().removeSurrounding("**")
                Text(
                    if (typing && i == paras.lastIndex) buildAnnotatedString {
                        append(clean)
                        withStyle(SpanStyle(color = cursorColor.copy(alpha = blink))) { append(" ▍") }
                    } else androidx.compose.ui.text.AnnotatedString(clean),
                    style = (if (isTitle) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp))
                        .let { st -> val k = LocalFontScale.current; st.copy(fontSize = st.fontSize * k, lineHeight = st.lineHeight * k) },
                    fontWeight = if (isTitle) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = if (isTitle) FontFamily.Default else FontFamily.Serif,
                )
                illustrations.filter { it.afterParagraph == i }.forEach { il ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        LocalImageFit(il.path, Modifier.fillMaxWidth(0.8f).clip(RoundedCornerShape(14.dp)))
                        Text(il.caption, style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.8f))
                    }
                }
            }
        }
    }
}

/** Shows a saved picture in its own shape (square, portrait or landscape). */
@Composable
fun LocalImageFit(path: String, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val b = bmp
    if (b != null) Image(b, null, modifier.aspectRatio(b.width.toFloat() / b.height.coerceAtLeast(1)), contentScale = ContentScale.Fit)
    else Box(modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
fun LocalImage(path: String, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    bmp?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
        ?: Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}

// ======================= Settings =======================

/** Settings sections. Phone: a list that opens each section. Tablet: list and section side by side. */
enum class SettingsPage(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    MODELS("AI model & speed", Icons.Default.Memory),
    WRITING("Story writing", Icons.Default.EditNote),
    TEACH("Teach the AI", Icons.Default.School),
    VOICE("Talking", Icons.Default.RecordVoiceOver),
    PICTURES("Pictures", Icons.Default.Image),
    SAFETY("Safety & app lock", Icons.Default.Shield),
    LOOK("Look", Icons.Default.Palette),
    BACKUP("Backup & restore", Icons.Default.Backup),
    ABOUT("About", Icons.Default.Info),
}

private fun SettingsPage.subtitle(ui: UiState): String = when (this) {
    SettingsPage.MODELS -> (ui.models.firstOrNull { it.info.id == ui.activeModelId }?.info?.name ?: "-") +
        " • context ${ui.contextSize} • ${ui.threads} threads"
    SettingsPage.WRITING -> "${lengthLabel(ui)} • ${ui.storyLanguage}" + if (ui.simpleEnglish) " • simple words" else ""
    SettingsPage.VOICE -> when (ui.voiceModelState) {
        ModelDownloader.State.Ready -> "Voice ready • hands-free and voice commands"
        is ModelDownloader.State.Downloading -> "Downloading voice model…"
        else -> "Voice model not downloaded"
    }
    SettingsPage.PICTURES -> if (ui.pictureModelsReady) "Ready • ${ui.picturesPerStory} per scene" +
        "" else "Picture AI not downloaded"
    SettingsPage.SAFETY -> (if (ui.adultFilterOn) "18+ blocked" else "18+ allowed") + if (ui.hasPin) " • PIN lock on" else " • no lock"
    SettingsPage.LOOK -> "Text ${(ui.fontScale * 100).toInt()}% • " + when (ui.theme) { "light" -> "Light"; "dark" -> "Dark"; else -> "Phone setting" }
    SettingsPage.BACKUP -> "Save or restore all stories and pictures"
    SettingsPage.TEACH -> ui.knowledge.let { k ->
        val f = k.count { it.kind != com.eduport.storyloom.data.KnowledgeItem.KIND_STORY }
        val st = k.size - f
        if (k.isEmpty()) "Add facts and your own stories" else "$f facts • $st stories"
    }
    SettingsPage.ABOUT -> "StoryLoom $APP_VERSION" + (ui.update?.let { " • update v${it.version} available" } ?: "")
}

/** True on tablets and big screens (and phones in landscape). */
@Composable
fun isWideScreen(minDp: Int = 720): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= minDp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit, onModels: () -> Unit) {
    val wide = isWideScreen()
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val shown = page ?: if (wide) SettingsPage.MODELS else null

    if (!wide && page != null) androidx.activity.compose.BackHandler { page = null }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { if (!wide && page != null) page = null else onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            },
            title = { Text(if (!wide && page != null) page!!.title else "Settings") },
        )
    }) { pad ->
        if (wide) {
            Row(Modifier.padding(pad).fillMaxSize()) {
                SettingsList(ui, shown, Modifier.width(340.dp).fillMaxHeight()) { page = it }
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    shown?.let { SettingsPageContent(it, ui, vm, onModels) }
                }
            }
        } else {
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (shown == null) SettingsList(ui, null, Modifier.fillMaxSize()) { page = it }
                else SettingsPageContent(shown, ui, vm, onModels)
            }
        }
    }
}

@Composable
private fun SettingsList(ui: UiState, selected: SettingsPage?, modifier: Modifier, onOpen: (SettingsPage) -> Unit) {
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
        items(SettingsPage.entries) { p ->
            val isSel = p == selected
            ListItem(
                headlineContent = { Text(p.title, fontWeight = FontWeight.Medium) },
                supportingContent = { Text(p.subtitle(ui), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leadingContent = {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center) {
                        Icon(p.icon, null, tint = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                },
                trailingContent = { if (selected == null) Icon(Icons.Default.ChevronRight, null) },
                colors = if (isSel) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
                modifier = Modifier.clickable { onOpen(p) }.padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)),
            )
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)

@Composable
private fun SettingsPageContent(page: SettingsPage, ui: UiState, vm: AppViewModel, onModels: () -> Unit) {
    var confirmOff by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (page) {
                SettingsPage.MODELS -> {
                    PhoneCheckCard(ui, vm, compact = false)
                    SettingsCard("AI model") {
                        val active = ui.models.firstOrNull { it.info.id == ui.activeModelId }?.info
                        Text("In use: ${active?.name ?: "-"}", style = MaterialTheme.typography.titleSmall)
                        Text("Running on: ${ui.backend}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onModels) { Icon(Icons.Default.Memory, null); Spacer(Modifier.width(6.dp)); Text("Download or switch") }
                            OutlinedButton(onClick = vm::testAi) { Text("Test the AI") }
                        }
                        ui.testResult?.let {
                            SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                        }
                    }
                    SettingsCard("Speed") {
                        Text("Memory (context size): ${ui.contextSize}")
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2048, 4096, 8192, 16384).forEach { c ->
                                FilterChip(selected = ui.contextSize == c, onClick = { vm.setContextSize(c) },
                                    label = { Text(if (c == 4096) "$c (best)" else "$c") })
                            }
                        }
                        Hint("Bigger remembers more but is slower. Use 8192 or 16384 for very long stories.")
                        Text("CPU threads: ${ui.threads}")
                        Slider(value = ui.threads.toFloat(), onValueChange = { vm.setThreads(it.toInt()) }, valueRange = 2f..8f, steps = 5)
                        Hint("4 is usually fastest. These apply to downloaded (GGUF) models.")
                    }
                    BuiltInModelCard(ui, vm)
                }
                SettingsPage.WRITING -> {
                    SettingsCard("Scenes") {
                        Text("Length of each scene")
                        LengthChoices(ui, vm)
                        SettingRow("Simple words", "Normal everyday words and short sentences, nothing fancy", ui.simpleEnglish, vm::setSimpleEnglish)
                        Text("Creativity: ${"%.1f".format(ui.creativity)}")
                        Slider(value = ui.creativity, onValueChange = vm::setCreativity, valueRange = 0.3f..1.3f)
                        Hint("Lower = safer and more predictable. Higher = more surprising.")
                    }
                    SettingsCard("Language") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            STORY_LANGUAGES.forEach { l -> FilterChip(selected = ui.storyLanguage == l, onClick = { vm.setStoryLanguage(l) }, label = { Text(l) }) }
                        }
                        Hint("“Same as I type” (recommended): type plain English and it answers in plain English; type Malayalam " +
                            "or Manglish and it answers the same way. Other languages work best with Gemma 3 4B or Qwen3 4B.")
                    }
                }
                SettingsPage.TEACH -> TeachPage(ui, vm)
                SettingsPage.VOICE -> SettingsCard("Offline voice") {
                    Text("Speak your scenarios and commands. Hands-free mode (headset icon in a story) listens, writes, reads the reply aloud and listens again.",
                        style = MaterialTheme.typography.bodySmall)
                    when (val v = ui.voiceModelState) {
                        ModelDownloader.State.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
                            Text("Voice model ready", Modifier.weight(1f)); TextButton(onClick = vm::deleteVoiceModel) { Text("Delete") }
                        }
                        is ModelDownloader.State.Downloading -> {
                            LinearProgressIndicator(progress = { v.progress }, Modifier.fillMaxWidth())
                            Text(v.detail.ifEmpty { "${v.downloadedMb} of ${v.totalMb} MB" }, style = MaterialTheme.typography.bodySmall)
                        }
                        is ModelDownloader.State.Failed -> {
                            Text(v.reason, color = MaterialTheme.colorScheme.error)
                            Button(onClick = vm::downloadVoiceModel) { Text("Retry") }
                        }
                        ModelDownloader.State.Missing -> Button(onClick = vm::downloadVoiceModel) { Text("Download voice model (148 MB)") }
                    }
                    HorizontalDivider()
                    ReadingVoiceSection(ui, vm)
                    HorizontalDivider()
                    Text("Things you can say", style = MaterialTheme.typography.titleSmall)
                    listOf("“make it longer” / “rewrite that scene”", "“what happens next”", "“read it again”", "“add a picture”",
                        "“what are the main points”", "“add character Ravi, a funny shopkeeper”", "“new chapter”", "“talk to Arun”",
                        "“translate to Malayalam”", "“stop” / “stop listening”", "“new story” / “new chat”").forEach { Hint("•  $it") }
                }
                SettingsPage.PICTURES -> {
                    PictureModelsCard(ui, vm, "Picture AI (~3.7 GB)")
                    SettingsCard("Picture style") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PICTURE_STYLES.forEach { (name, _) ->
                                FilterChip(selected = ui.pictureStyle == name, onClick = { vm.setPictureStyle(name) },
                                    label = { Text(if (name == "Auto") "Auto (matches the story)" else name) })
                            }
                        }
                        Hint("Auto picks a style that fits each story's mood, for example dark for horror or soft for romance.")
                    }
                    if (ui.pictureModelsReady) SettingsCard("Pictures per scene") {
                        Text("Pictures per scene: ${ui.picturesPerStory}")
                        Slider(value = ui.picturesPerStory.toFloat(), onValueChange = { vm.setPicturesPerStory(it.toInt()) }, valueRange = 1f..4f, steps = 2)
                        Hint("Pictures are drawn only when you tap “Add pictures” or ask for one. Each takes 1–3 minutes, and you can stop it any time. Pictures pause when the phone is hot or the battery is low.")
                    }
                }
                SettingsPage.SAFETY -> {
                    SettingsCard("Content") {
                        SettingRow("Block 18+ content",
                            if (ui.adultFilterOn) "On: adult and sexual content is blocked in stories and pictures." else "Off: no 18+ restriction.",
                            ui.adultFilterOn) { if (it) vm.setAdultFilter(true) else confirmOff = true }
                        Hint("Sexual content involving minors is always blocked and can't be switched off.")
                    }
                    SettingsCard("App lock") {
                        var pin by remember { mutableStateOf("") }
                        if (ui.hasPin) {
                            Text("StoryLoom asks for your PIN when you open it.")
                            OutlinedButton(onClick = vm::removePin) { Text("Turn off app lock") }
                        } else {
                            Hint("Lock StoryLoom with a PIN (useful when the 18+ block is off).")
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("New PIN") }, singleLine = true,
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                                    modifier = Modifier.weight(1f))
                                Button(onClick = { vm.setPin(pin); pin = "" }, enabled = pin.length >= 4) { Text("Set") }
                            }
                        }
                    }
                }
                SettingsPage.LOOK -> SettingsCard("Look") {
                    Text("Story text size: ${(ui.fontScale * 100).toInt()}%")
                    Slider(value = ui.fontScale, onValueChange = vm::setFontScale, valueRange = 0.8f..1.6f, steps = 7)
                    Text("The sun went down. The village was quiet.", fontFamily = FontFamily.Serif,
                        style = MaterialTheme.typography.bodyLarge.let { it.copy(fontSize = it.fontSize * ui.fontScale) })
                    HorizontalDivider()
                    Text("Theme")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "Phone setting", "light" to "Light", "dark" to "Dark").forEach { (k, label) ->
                            FilterChip(selected = ui.theme == k, onClick = { vm.setTheme(k) }, label = { Text(label) })
                        }
                    }
                }
                SettingsPage.BACKUP -> SettingsCard("Backup & restore") {
                    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(vm::exportBackup) }
                    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importBackup) }
                    Text("Save all stories and pictures to one file, for a new phone or before uninstalling. AI models are not included.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { saveLauncher.launch("StoryLoom backup ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.zip") }) {
                            Icon(Icons.Default.Save, null); Spacer(Modifier.width(6.dp)); Text("Save backup")
                        }
                        OutlinedButton(onClick = { openLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                            Icon(Icons.Default.Restore, null); Spacer(Modifier.width(6.dp)); Text("Restore")
                        }
                    }
                    ui.busy?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                SettingsPage.ABOUT -> SettingsCard("About StoryLoom") {
                    Text("Version $APP_VERSION", style = MaterialTheme.typography.titleSmall)
                    if (ui.update != null) UpdateBanner(ui, vm)
                    else OutlinedButton(onClick = { vm.checkForUpdate() }, enabled = !ui.checkingUpdate) {
                        if (ui.checkingUpdate) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.SystemUpdate, null)
                        Spacer(Modifier.width(6.dp)); Text("Check for updates")
                    }
                    Text("Your own offline story and chat AI. After the AI models are downloaded, everything runs on this device; nothing is sent to the internet.",
                        style = MaterialTheme.typography.bodySmall)
                    if (ui.lastCrash.isNotBlank()) {
                        HorizontalDivider()
                        Text("Last crash report", style = MaterialTheme.typography.titleSmall)
                        SelectionContainer { Text(ui.lastCrash, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                    }
                    Hint("Models: Gemma (Gemma Terms of Use), Llama 3.2 (Llama Community Licence), Qwen (Qwen licence), FLUX.2 Klein, Whisper (MIT). Runtimes: LiteRT-LM, llmedge / llama.cpp / whisper.cpp / stable-diffusion.cpp.")
                }
            }
        }
    }

    if (confirmOff) {
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Turn off the 18+ block?") },
            text = { Text("Stories and pictures will no longer be restricted for adult content. Only use this for adult testing.") },
            confirmButton = { TextButton(onClick = { vm.setAdultFilter(false); confirmOff = false }) { Text("Turn off") } },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Keep on") } },
        )
    }
}

@Composable
private fun BuiltInModelCard(ui: UiState, vm: AppViewModel) {
    var url by remember { mutableStateOf(ui.modelUrl) }
    var open by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importModel(it) } }
    SettingsCard("Built-in model (Gemma 4 E2B)") {
        val s = ui.models.firstOrNull { it.info.isBuiltin }?.state ?: ModelDownloader.State.Missing
        Text(when (s) {
            ModelDownloader.State.Ready -> "Downloaded ✓"
            is ModelDownloader.State.Downloading -> "Downloading ${(s.progress * 100).toInt()}%"
            is ModelDownloader.State.Failed -> s.reason
            ModelDownloader.State.Missing -> "Not downloaded"
        })
        SettingRow("Use GPU", "Faster on some devices, may hang on others", ui.useGpu, vm::setUseGpu)
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide advanced" else "Advanced: download link, import, delete") }
        if (open) {
            OutlinedTextField(url, { url = it }, label = { Text("Model download link") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setModelUrl(url); vm.startModelDownload() }) { Text("Download again") }
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import file") }
                TextButton(onClick = vm::deleteStoryModel) { Text("Delete") }
            }
        }
        if (ui.engineStatus.isNotEmpty()) Text(ui.engineStatus)
    }
}

/** Right-hand side on tablets when no story is open. */
@Composable
fun EmptyStoryPane() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.AutoStories, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Text("Open a story, or start a new one", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

private fun fmtDate(t: Long): String = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(t))

// ======================= AI models =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importAnyModel) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var repairId by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("AI models") },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Add from Hugging Face") })
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Download as many as you like and switch any time. Each one works fully offline once downloaded. " +
                    "★ Recommended is the best for stories on this phone.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                PhoneCheckCard(ui, vm, compact = true)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }, enabled = ui.busy == null) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Import a model file from this phone")
                }
                ui.busy?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
            }
            items(ui.models, key = { it.info.id }) { row ->
                val m = row.info
                val active = m.id == ui.activeModelId
                Card(
                    Modifier.fillMaxWidth(),
                    colors = if (active) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                             else CardDefaults.cardColors(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (m.badge.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Surface(color = if (m.badge == "Recommended") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp)) {
                                    Text(if (m.badge == "Recommended") "★ Recommended" else m.badge,
                                        color = if (m.badge == "Recommended") MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (active) AssistChip(onClick = {}, label = { Text("In use") },
                                leadingIcon = { Icon(Icons.Default.CheckCircle, null, Modifier.size(18.dp)) })
                        }
                        Text(listOf(if (m.sizeMb > 0) "%.1f GB".format(m.sizeMb / 1024.0) else "", m.note)
                            .filter { it.isNotBlank() }.joinToString("  •  "), style = MaterialTheme.typography.bodySmall)
                        ui.phone?.let { ph ->
                            if (!ph.fits(m.sizeMb)) Text("⚠ May be too big for this phone's memory (${ph.ramGb.toInt()} GB)",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            else if (m.id == ph.bestModelId) Text("✓ Best fit for this phone",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        when (val s = row.state) {
                            is ModelDownloader.State.Downloading -> {
                                LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth())
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.detail.ifEmpty { "${s.downloadedMb} of ${s.totalMb} MB" },
                                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { vm.cancelModelDownload(m.id) }) { Text("Cancel") }
                                }
                            }
                            is ModelDownloader.State.Failed -> {
                                Text(s.reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { vm.downloadModel(m.id) }) { Text("Retry") }
                                    if (m.custom) TextButton(onClick = { vm.removeCustomModel(m.id) }) { Text("Remove") }
                                }
                            }
                            ModelDownloader.State.Missing -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.downloadModel(m.id) }) {
                                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text("Download")
                                }
                                if (!active) OutlinedButton(onClick = { vm.useModel(m.id) }) { Text("Use") }
                                if (m.custom) TextButton(onClick = { vm.removeCustomModel(m.id) }) { Text("Remove") }
                            }
                            ModelDownloader.State.Ready -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!active) Button(onClick = { vm.useModel(m.id) }) { Text("Use this model") }
                                else Text("Ready ✓", modifier = Modifier.align(Alignment.CenterVertically))
                                TextButton(onClick = { repairId = m.id }) { Text("Repair") }
                                TextButton(onClick = { deleteId = m.id }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var link by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add a model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("On huggingface.co open the model, go to Files, tap the .gguf file you want (Q4_K_M or Q4_0 is a good size), and copy its link.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(link, { link = it }, label = { Text("Link to the .gguf file") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Tip: models up to about 4 GB run well on 12 GB RAM.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            },
            confirmButton = { TextButton(onClick = { vm.addCustomModel(link, name); showAdd = false }, enabled = link.isNotBlank()) { Text("Download") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
    deleteId?.let { id ->
        val m = ui.models.firstOrNull { it.info.id == id }?.info
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete ${m?.name}?") },
            text = { Text("This frees the storage. Your stories and chats are kept. You can download it again later.") },
            confirmButton = { TextButton(onClick = { vm.deleteModel(id); deleteId = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } },
        )
    }
    repairId?.let { id ->
        val m = ui.models.firstOrNull { it.info.id == id }?.info
        AlertDialog(
            onDismissRequest = { repairId = null },
            title = { Text("Repair ${m?.name}?") },
            text = { Text("Use this if this AI crashes, gives errors or writes nonsense. It deletes the file and downloads it again" +
                (m?.let { if (it.sizeMb > 0) " (%.1f GB)".format(it.sizeMb / 1024.0) else "" } ?: "") + ". Your stories and chats are kept. Use Wi-Fi.") },
            confirmButton = { TextButton(onClick = { vm.redownloadModel(id); repairId = null }) { Text("Download again") } },
            dismissButton = { TextButton(onClick = { repairId = null }) { Text("Cancel") } },
        )
    }
}

// ======================= Story setup: characters and their nature =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorySetupScreen(ui: UiState, vm: AppViewModel) {
    val story = ui.openStory ?: return
    val withMic = rememberMicPermission(vm)
    val chars = remember(story.id) {
        mutableStateListOf<StoryCharacter>().apply { addAll(story.characters); if (isEmpty()) add(StoryCharacter("")) }
    }
    var genre by remember(story.id) { mutableStateOf(story.genre) }
    var idea by remember(story.id) { mutableStateOf(story.mainIdea) }
    var setting by remember(story.id) { mutableStateOf(story.setting) }
    var describe by remember(story.id) { mutableStateOf("") }

    // When the AI fills the setup from a description, copy it into the fields.
    LaunchedEffect(ui.setupDraft?.n) {
        val d = ui.setupDraft ?: return@LaunchedEffect
        if (d.characters.isNotEmpty()) {
            chars.removeAll { it.name.isBlank() }
            d.characters.forEach { c -> if (chars.none { it.name.equals(c.name, true) }) chars.add(c) }
        }
        if (d.genre.isNotBlank()) genre = d.genre
        if (d.idea.isNotBlank()) idea = d.idea
        if (d.setting.isNotBlank()) setting = d.setting
    }

    // Back / Done keep what you typed (earlier versions threw it away unless you pressed Save).
    val leave = {
        val typed = chars.any { it.name.isNotBlank() } || genre.isNotBlank() || idea.isNotBlank() || setting.isNotBlank()
        if (typed) vm.saveSetup(chars.toList(), genre, idea, setting) else vm.skipStorySetup()
    }
    androidx.activity.compose.BackHandler { leave() }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Story setup") },
                actions = { TextButton(onClick = leave) { Text(if (chars.any { it.name.isNotBlank() }) "Done" else "Skip") } },
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding()) {
                VoiceBar(ui, vm)
                Button(
                    onClick = { vm.saveSetup(chars.toList(), genre, idea, setting) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Icon(Icons.Default.AutoStories, null); Spacer(Modifier.width(8.dp)); Text("Save and start the story") }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsCard("Quick fill: just describe it") {
                Text("Say or type your characters and idea, and the AI fills in everything below. For example: " +
                    "“Arun is brave and curious, Meera is his clever sister. A fantasy story in Kochi about a magic kite.”",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(describe, { describe = it }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
                    placeholder = { Text("Describe your story…") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = { withMic { if (ui.listening) vm.finishListening() else vm.startListening() } }) {
                        Icon(if (ui.listening) Icons.Default.MicOff else Icons.Default.Mic, null); Spacer(Modifier.width(6.dp))
                        Text(if (ui.listening) "Done" else "Speak")
                    }
                    Button(onClick = { vm.fillSetupFromText(describe) }, enabled = describe.isNotBlank() && !ui.setupBusy) {
                        Text("Fill for me")
                    }
                    if (ui.setupBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }

            SettingsCard("Characters") {
                Text("Give each character a name and a short character sketch (cruel, obedient, brave, funny…), so they act the same in every scene. " +
                    "As the story goes on, StoryLoom also remembers their looks, clothes and where they are (see Story memory in the chat).",
                    style = MaterialTheme.typography.bodySmall)
                chars.forEachIndexed { i, c ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(c.name, { chars[i] = c.copy(name = it) }, label = { Text("Name") },
                                    singleLine = true, modifier = Modifier.weight(1f))
                                IconButton(onClick = { chars.removeAt(i) }) { Icon(Icons.Default.Delete, "Remove") }
                            }
                            OutlinedTextField(c.nature, { chars[i] = c.copy(nature = it) }, label = { Text("Character sketch / nature (cruel, obedient, brave…)") },
                                modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(c.details, { chars[i] = c.copy(details = it) },
                                label = { Text("Age, looks, clothes or relation (optional)") }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                OutlinedButton(onClick = { chars.add(StoryCharacter("")) }) {
                    Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(6.dp)); Text("Add character")
                }
            }

            SettingsCard("Story basics (optional)") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Fantasy", "Adventure", "Family", "Comedy", "Mystery", "Horror", "Romance", "Kids").forEach { g ->
                        FilterChip(selected = genre.equals(g, true), onClick = { genre = if (genre.equals(g, true)) "" else g }, label = { Text(g) })
                    }
                }
                OutlinedTextField(genre, { genre = it }, label = { Text("Genre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(idea, { idea = it }, label = { Text("Main idea") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                OutlinedTextField(setting, { setting = it }, label = { Text("Place and time") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// ======================= App lock =======================

@Composable
fun LockScreen(vm: AppViewModel) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Scaffold { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("StoryLoom is locked", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8); wrong = false }, label = { Text("PIN") }, singleLine = true,
                isError = wrong, supportingText = { if (wrong) Text("Wrong PIN") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword))
            Button(onClick = { if (!vm.unlock(pin)) { wrong = true; pin = "" } }, enabled = pin.length >= 4) { Text("Unlock") }
        }
    }
}

// ======================= In-app update =======================

@Composable
fun UpdateBanner(ui: UiState, vm: AppViewModel) {
    val u = ui.update ?: return
    var notes by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Update available: v${u.version}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("You have v${com.eduport.storyloom.BuildConfig.VERSION_NAME} • ${u.sizeMb} MB • stories and models are kept",
                        style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = vm::dismissUpdate) { Icon(Icons.Default.Close, "Later") }
            }
            val p = ui.updateProgress
            if (p != null && p < 1f) {
                LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth())
                if (ui.updateDetail.isNotEmpty()) Text(ui.updateDetail, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    p == 1f -> Button(onClick = vm::installUpdate) { Text("Install now") }
                    p != null -> Text("Downloading… ${(p * 100).toInt()}%", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterVertically))
                    else -> Button(onClick = vm::downloadUpdate) { Text("Update") }
                }
                if (u.notes.isNotBlank()) TextButton(onClick = { notes = true }) { Text("What's new") }
            }
        }
    }
    if (notes) {
        AlertDialog(
            onDismissRequest = { notes = false },
            title = { Text("What's new in v${u.version}") },
            text = { Text(u.notes.replace("**", ""), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { notes = false }) { Text("OK") } },
        )
    }
}

// ======================= Phone check =======================

@Composable
fun PhoneCheckCard(ui: UiState, vm: AppViewModel, compact: Boolean, firstRun: Boolean = false) {
    val r = ui.phone
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PhoneAndroid, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(if (firstRun) "I checked your phone" else "Your phone", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (firstRun) IconButton(onClick = vm::dismissPhoneCheck) { Icon(Icons.Default.Close, "Close") }
            }
            if (r == null) { Text("Checking…"); return@Column }
            Text("${r.ramGb.toInt()} GB memory (RAM) • ${r.cores} cores (${r.fastCores} fast) • %.0f GB free".format(r.freeGb) +
                if (r.chip.isNotBlank()) " • ${r.chip}" else "", style = MaterialTheme.typography.bodyMedium)
            Text("Best for you: ${r.bestModelName} • memory ${r.context} • ${r.threads} threads",
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (!compact) r.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            val applied = ui.activeModelId == r.bestModelId && ui.contextSize == r.context && ui.threads == r.threads
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (applied) Text("✓ You're using the best settings", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.CenterVertically))
                else Button(onClick = vm::applyPhoneSuggestion) { Text("Apply best settings") }
                if (!firstRun) TextButton(onClick = vm::recheckPhone) { Text("Check again") }
                else if (!applied) TextButton(onClick = vm::dismissPhoneCheck) { Text("Not now") }
            }
        }
    }
}


// ======================= Teach the AI =======================

@Composable
private fun TeachPage(ui: UiState, vm: AppViewModel) {
    val K = com.eduport.storyloom.data.KnowledgeItem
    var adding by remember { mutableStateOf<String?>(null) }   // kind being added
    var editing by remember { mutableStateOf<com.eduport.storyloom.data.KnowledgeItem?>(null) }
    var filter by remember { mutableStateOf("all") }
    val linkOpenState = remember { mutableStateOf(false) }
    val importStory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importKnowledge(it, K.KIND_STORY) } }
    val importFacts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importKnowledge(it, K.KIND_FACT) } }

    AboutMeCard(ui, vm)
    SettingsCard("Teach the AI") {
        Text("Add facts and your own stories. While writing, the AI uses the ones that match the scene, " +
            "so you can add as many as you like. Stories you add teach it your style.", style = MaterialTheme.typography.bodySmall)
        Hint("Example fact: “Laterite stone: one block weighs about 40 kg. Workers carry it on their head at construction sites.”")
        Hint("You can also say in hands-free mode: “remember that …”.")
        // All ways to teach, as one clear list.
        @Composable
        fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
            OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), enabled = ui.busy == null) {
                Icon(icon, null); Spacer(Modifier.width(8.dp)); Text(label, Modifier.weight(1f))
            }
        }
        Action(Icons.Default.Lightbulb, "Add a fact") { adding = K.KIND_FACT }
        Action(Icons.Default.MenuBook, "Add a story (write or paste)") { adding = K.KIND_STORY }
        Action(Icons.Default.StickyNote2, "Add a note") { adding = K.KIND_NOTE }
        Action(Icons.Default.Link, "Learn from a link (Grok, ChatGPT, Gemini…)") { linkOpenState.value = true }
        Action(Icons.Default.FileOpen, "Import a story file (.txt)") { importStory.launch(arrayOf("text/*")) }
        Action(Icons.Default.FileOpen, "Import facts file (.txt, one per line)") { importFacts.launch(arrayOf("text/*")) }
        var linkOpen by linkOpenState
        ui.busy?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (linkOpen) {
            var link by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { linkOpen = false },
                title = { Text("Learn from a link") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(link, { link = it }, label = { Text("Shared chat or page link") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth())
                        Hint("Uses the internet once. StoryLoom opens the page like a browser and copies the chat text " +
                            "(takes up to 45 s). If the page needs a login, open it, copy the chat and paste it as a Story or Note.")
                    }
                },
                confirmButton = { TextButton(onClick = { vm.importKnowledgeLink(link); linkOpen = false }, enabled = link.isNotBlank()) { Text("Read it") } },
                dismissButton = { TextButton(onClick = { linkOpen = false }) { Text("Cancel") } },
            )
        }
    }

    if (ui.knowledge.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "All (${ui.knowledge.size})", K.KIND_FACT to "Facts", K.KIND_STORY to "Stories", K.KIND_NOTE to "Notes").forEach { (k, l) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
            }
        }
    }
    ui.knowledge.filter { filter == "all" || it.kind == filter }.forEach { item ->
        Card(Modifier.fillMaxWidth().clickable { editing = item }) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(when (item.kind) { K.KIND_STORY -> Icons.Default.MenuBook; K.KIND_NOTE -> Icons.Default.StickyNote2; else -> Icons.Default.Lightbulb },
                    null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title.ifBlank { item.text.take(60) }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (item.alwaysUse) "★ Always used • " else "") + (if (item.kind == K.KIND_STORY) "${item.text.length / 5} words" else item.text.take(90)),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = item.enabled, onCheckedChange = { vm.updateKnowledge(item.copy(enabled = it)) })
            }
        }
    }

    adding?.let { kind ->
        KnowledgeDialog(null, kind, onSave = { t, x, a -> vm.addKnowledge(kind, t, x, a) }, onDelete = null) { adding = null }
    }
    editing?.let { item ->
        KnowledgeDialog(item, item.kind, onSave = { t, x, a -> vm.updateKnowledge(item.copy(title = t.trim(), text = x.trim(), alwaysUse = a)) },
            onDelete = { vm.deleteKnowledge(item.id) }) { editing = null }
    }
}

@Composable
private fun KnowledgeDialog(
    item: com.eduport.storyloom.data.KnowledgeItem?, kind: String,
    onSave: (String, String, Boolean) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(item?.title ?: "") }
    var text by remember { mutableStateOf(item?.text ?: "") }
    var always by remember { mutableStateOf(item?.alwaysUse ?: false) }
    val what = when (kind) { "story" -> "story"; "note" -> "note"; else -> "fact" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null) "Add a $what" else "Edit $what") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(if (kind == "story") "Story name" else "Topic (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(text, { text = it }, label = { Text(when (kind) {
                    "story" -> "Paste or write your story (or paste a link)"
                    "note" -> "Note (style wishes, things to avoid…)"
                    else -> "The fact, e.g. a laterite stone weighs about 40 kg"
                }) }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 360.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = always, onCheckedChange = { always = it })
                    Text(if (kind == "story") "Always use this as my style example" else "Always use (not only when it matches)",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, text, always); onDismiss() }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = { onDelete(); onDismiss() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ======================= Picture library =======================

private data class LibraryPicture(val storyId: String, val storyTitle: String, val path: String, val caption: String, val time: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val pics = remember(ui.stories) {
        ui.stories.flatMap { s ->
            s.messages.flatMap { m -> m.illustrations.map { LibraryPicture(s.id, s.title, it.path, it.caption, m.time) } }
        }.filter { java.io.File(it.path).exists() }.sortedByDescending { it.time }
    }
    var open by remember { mutableStateOf<LibraryPicture?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryPicture?>(null) }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Picture library (${pics.size})") },
        )
    }) { pad ->
        if (pics.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                    Text("No pictures yet", style = MaterialTheme.typography.titleMedium)
                    Text("Pictures you make in stories and chats appear here.", color = MaterialTheme.colorScheme.outline)
                }
            }
        } else {
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(118.dp),
                modifier = Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(pics.size, key = { pics[it].path }) { i ->
                    val p = pics[i]
                    LocalImage(p.path, Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable { open = p })
                }
            }
        }
    }
    open?.let { p ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { open = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth(0.95f), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocalImageFit(p.path, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)))
                    Text(p.storyTitle, style = MaterialTheme.typography.titleSmall)
                    if (p.caption.isNotBlank()) Text(p.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    Text(fmtDate(p.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { vm.savePictureToGallery(p.path) }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(4.dp)); Text("Save") }
                        OutlinedButton(onClick = { vm.sharePicture(p.path) }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(4.dp)); Text("Share") }
                        OutlinedButton(onClick = { open = null; onBack(); vm.openStory(p.storyId) }) { Text("Open story") }
                        TextButton(onClick = { confirmDelete = p; open = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this picture?") },
            text = { Text("It will be removed from “${p.storyTitle}” too. This can't be undone.") },
            confirmButton = { TextButton(onClick = { vm.deletePicture(p.storyId, p.path); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ReadingVoiceSection(ui: UiState, vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadVoices() }
    var open by remember { mutableStateOf(false) }
    Text("Reading voice", style = MaterialTheme.typography.titleSmall)
    val current = ui.voices.firstOrNull { it.first == ui.ttsVoice }?.second
        ?: ui.voices.firstOrNull()?.second?.let { "Automatic: $it" } ?: "Phone default"
    Box {
        OutlinedButton(onClick = { open = true }, enabled = ui.voices.isNotEmpty()) {
            Text(current, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ui.voices.forEach { (name, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; vm.setTtsVoice(name) },
                    leadingIcon = { if (name == ui.ttsVoice) Icon(Icons.Default.Check, null) })
            }
        }
    }
    Text("Speed: ${"%.2f".format(ui.ttsRate)}")
    Slider(value = ui.ttsRate, onValueChange = vm::setTtsRate, valueRange = 0.6f..1.4f)
    Text("Pitch: ${"%.2f".format(ui.ttsPitch)}")
    Slider(value = ui.ttsPitch, onValueChange = vm::setTtsPitch, valueRange = 0.7f..1.3f)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = vm::testVoice) { Icon(Icons.Default.VolumeUp, null); Spacer(Modifier.width(4.dp)); Text("Test") }
        OutlinedButton(onClick = vm::openVoiceSettings) { Text("Get more natural voices") }
    }
    Hint("For the most natural sound: tap “Get more natural voices”, choose Speech Services by Google, then " +
        "Install voice data › English (India) or English (US), and download the high-quality voice. It then works offline.")
}


// ======================= Story memory =======================

/** Characters' sketch, looks, clothes, place, things and feelings + where and when the story is now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryMemorySheet(story: Story, ui: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val chars = story.charStates.ifEmpty { story.characters.map { com.eduport.storyloom.data.CharState(it.name, who = it.nature, looks = it.details) } }
    var editing by remember { mutableStateOf<Pair<String?, com.eduport.storyloom.data.CharState>?>(null) }
    var editScene by remember { mutableStateOf(false) }
    val busy = ui.memoryBusyId == story.id
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text("Story memory", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("The AI remembers each character's nature, looks, clothes and where they are, so every scene continues correctly. " +
                    "Tap a card to change anything.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.updateMemory(story.id, force = true) }, enabled = !busy && !ui.generating) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                        else Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (busy) "Updating…" else "Update now")
                    }
                    IconButton(onClick = { vm.speak("${story.id}#memory", vm.memoryAsSpeech(story)) }) {
                        Icon(Icons.Default.VolumeUp, "Read aloud")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Update by itself:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf(1 to "After every scene", 2 to "Every 2 scenes", 0 to "Only when I tap").forEach { (n, label) ->
                        FilterChip(selected = ui.memoryEvery == n, onClick = { vm.setMemoryEvery(n) }, label = { Text(label) })
                    }
                }
                Text("After every scene is the most accurate. On a slow phone, it adds a short wait after each scene.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            item {
                Card(onClick = { editScene = true }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Place, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text("Where and when now", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.Edit, "Edit", Modifier.size(18.dp))
                        }
                        if (story.scene.isEmpty) Text("Fills in after the first scene.", style = MaterialTheme.typography.bodySmall)
                        MemoryLine("Place", story.scene.place); MemoryLine("Time", story.scene.time)
                        MemoryLine("Weather", story.scene.weather); MemoryLine("Not finished yet", story.scene.open)
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Characters (${chars.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { editing = null to com.eduport.storyloom.data.CharState("") }) {
                        Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Add")
                    }
                }
                if (chars.isEmpty()) Text("No characters yet. They are found after the first scene, or add one yourself.",
                    style = MaterialTheme.typography.bodySmall)
            }
            items(chars) { c ->
                Card(onClick = { editing = c.name to c }) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center) {
                                Text(c.name.take(1).uppercase(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (c.who.isNotBlank()) Text(c.who, style = MaterialTheme.typography.bodySmall, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                            }
                            Icon(Icons.Default.Edit, "Edit", Modifier.size(18.dp))
                        }
                        MemoryLine("Looks", c.looks); MemoryLine("Wearing", c.wearing); MemoryLine("Now at", c.place); MemoryLine("Doing", c.doing); MemoryLine("Left halfway", c.unfinished)
                        MemoryLine("Carrying", c.carrying); MemoryLine("Feeling", c.feeling); MemoryLine("With others", c.relations)
                    }
                }
            }
        }
    }

    editing?.let { (original, c) ->
        var f by remember(original, c) { mutableStateOf(c) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (original == null) "Add character" else "Edit ${c.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(f.name, { f = f.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.who, { f = f.copy(who = it) }, label = { Text("Character sketch (cruel, obedient, brave…)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.looks, { f = f.copy(looks = it) }, label = { Text("Age and looks") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.wearing, { f = f.copy(wearing = it) }, label = { Text("Wearing now") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.place, { f = f.copy(place = it) }, label = { Text("Where they are now") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.doing, { f = f.copy(doing = it) }, label = { Text("Doing now (reading a book…)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.unfinished, { f = f.copy(unfinished = it) }, label = { Text("Left halfway (planting a mango tree by the well…)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.carrying, { f = f.copy(carrying = it) }, label = { Text("Carrying / owns") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.feeling, { f = f.copy(feeling = it) }, label = { Text("Feeling now / injuries") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(f.relations, { f = f.copy(relations = it) }, label = { Text("With others (loves, fears, hates…)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { vm.saveCharState(story, original, f); editing = null }, enabled = f.name.isNotBlank()) { Text("Save") } },
            dismissButton = {
                Row {
                    if (original != null) TextButton(onClick = { vm.deleteCharState(story, original); editing = null }) { Text("Remove") }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }

    if (editScene) {
        var sc by remember { mutableStateOf(story.scene) }
        AlertDialog(
            onDismissRequest = { editScene = false },
            title = { Text("Where and when now") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(sc.place, { sc = sc.copy(place = it) }, label = { Text("Place") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(sc.time, { sc = sc.copy(time = it) }, label = { Text("Time (evening, day 2…)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(sc.weather, { sc = sc.copy(weather = it) }, label = { Text("Weather") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(sc.open, { sc = sc.copy(open = it) }, label = { Text("Not finished yet (secrets, dangers…)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { vm.saveScene(story, sc); editScene = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editScene = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MemoryLine(label: String, value: String) {
    if (value.isBlank()) return
    Text(buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("$label: ") }
        append(value)
    }, style = MaterialTheme.typography.bodySmall)
}


// ======================= Length of replies =======================

fun lengthLabel(ui: UiState): String = when (ui.storyLength) {
    StoryLength.AUTO -> "Match my idea"
    StoryLength.CUSTOM -> "${ui.customWords} words"
    else -> "${ui.storyLength.label} (~${ui.storyLength.words} words)"
}

/** All length options, plus a slider for your own number of words. */
@Composable
fun LengthChoices(ui: UiState, vm: AppViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StoryLength.entries.forEach { l ->
            FilterChip(selected = ui.storyLength == l, onClick = { vm.setLength(l) }, label = {
                Text(when (l) { StoryLength.AUTO -> "Match my idea"; StoryLength.CUSTOM -> "My words"; else -> "${l.label} (~${l.words})" })
            })
        }
    }
    if (ui.storyLength == StoryLength.CUSTOM) {
        var w by remember(ui.customWords) { mutableStateOf(ui.customWords.toFloat()) }
        Text("About ${w.toInt()} words")
        Slider(value = w, onValueChange = { w = (it / 50).toInt() * 50f }, onValueChangeFinished = { vm.setCustomWords(w.toInt()) },
            valueRange = 100f..1500f)
    }
    Hint("Match my idea: a short idea gets a well-described short scene, a detailed idea is written in full. " +
        "The AI adds detail, never new events you didn't ask for. You can also say \"short\", \"long\" or \"in 200 words\" in any message.")
}

/** Small length button above the typing box, so the length can be changed inside the chat. */
@Composable
fun ChatLengthChip(ui: UiState, vm: AppViewModel, chatMode: Boolean) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistChip(onClick = { open = true },
            label = { Text((if (chatMode) "Answers: " else "Scenes: ") + lengthLabel(ui), style = MaterialTheme.typography.labelMedium) },
            leadingIcon = { Icon(Icons.Default.Straighten, null, Modifier.size(16.dp)) })
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(if (chatMode) "Length of answers" else "Length of scenes") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { LengthChoices(ui, vm) } },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Done") } },
    )
}


// ======================= About you (learned from your chats) =======================

@Composable
fun AboutMeCard(ui: UiState, vm: AppViewModel) {
    val A = com.eduport.storyloom.data.AboutItem
    var editing by remember { mutableStateOf<com.eduport.storyloom.data.AboutItem?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var confirmForget by remember { mutableStateOf(false) }
    SettingsCard("About you") {
        Text("StoryLoom remembers what you tell it in every chat and story: things about you and your world, what you " +
            "like and don't like in stories, and how you type. Every new scene and chat uses this.",
            style = MaterialTheme.typography.bodySmall)
        SettingRow("Learn about me", "Reads your own messages after every 3 you send", ui.learnAboutMe, vm::setLearnAboutMe)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = vm::learnFromAllChats, enabled = !ui.aboutBusy && !ui.generating) {
                if (ui.aboutBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text(if (ui.aboutBusy) "Learning…" else "Learn from all my chats")
            }
        }
        if (ui.aboutMe.isEmpty()) Hint("Nothing learned yet. It fills in as you write, or tap Learn from all my chats.")
        listOf(A.LIKES, A.STYLE, A.FACT).forEach { kind ->
            val items = ui.aboutMe.filter { it.kind == kind }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text(A.LABELS[kind] ?: kind, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { adding = kind }) { Text("Add") }
            }
            items.forEach { item ->
                Surface(onClick = { editing = item }, shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                        IconButton(onClick = { vm.deleteAbout(item.id) }) { Icon(Icons.Default.Close, "Forget this") }
                    }
                }
            }
        }
        if (ui.aboutMe.isNotEmpty()) TextButton(onClick = { confirmForget = true }) { Text("Forget everything about me") }
    }

    editing?.let { item ->
        var t by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit") },
            text = { OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { vm.updateAbout(item.copy(text = t.trim())); editing = null }, enabled = t.isNotBlank()) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.deleteAbout(item.id); editing = null }) { Text("Forget") }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
    adding?.let { kind ->
        var t by remember(kind) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text(A.LABELS[kind] ?: "Add") },
            text = {
                OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text(when (kind) {
                    A.LIKES -> "e.g. No weather at the start of a scene"
                    A.STYLE -> "e.g. I type short messages in Manglish"
                    else -> "e.g. I work at a school in Kerala"
                }) })
            },
            confirmButton = { TextButton(onClick = { vm.addAbout(kind, t); adding = null }, enabled = t.isNotBlank()) { Text("Add") } },
            dismissButton = { TextButton(onClick = { adding = null }) { Text("Cancel") } },
        )
    }
    if (confirmForget) AlertDialog(
        onDismissRequest = { confirmForget = false },
        title = { Text("Forget everything about you?") },
        text = { Text("All learned lines are deleted. Your stories, chats and Teach the AI items are kept.") },
        confirmButton = { TextButton(onClick = { vm.forgetAllAbout(); confirmForget = false }) { Text("Forget all") } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
    )
}
