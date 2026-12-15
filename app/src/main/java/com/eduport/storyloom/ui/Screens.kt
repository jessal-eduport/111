package com.eduport.storyloom.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.eduport.storyloom.data.StoryCharacter
import com.eduport.storyloom.data.StoryLength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
                        Text("${s.downloadedMb} MB of ${if (s.totalMb > 0) "${s.totalMb} MB" else "…"}  •  keeps going in the background")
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
fun PictureModelsCard(ui: UiState, vm: AppViewModel) {
    SetupCard("2. Picture AI (optional, ~3.7 GB)") {
        Text("Draws pictures in between your stories. Each picture takes about 1–3 minutes on the tablet.")
        val d = ui.pictureDownload
        when {
            ui.pictureModelsReady -> Text("Ready ✓")
            d.running -> {
                LinearProgressIndicator(progress = { d.progress }, Modifier.fillMaxWidth())
                Text("${d.label}  ${(d.progress * 100).toInt()}%  (keep the app open)")
            }
            else -> {
                d.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = vm::downloadPictureModels) { Text(if (d.error != null) "Retry" else "Download picture AI") }
            }
        }
    }
}

// ======================= Home: list of story chats =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(ui: UiState, vm: AppViewModel, onSettings: () -> Unit, onModels: () -> Unit) {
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
        label = { Text(if (on) "18+ blocked" else "18+ allowed") },
        leadingIcon = { Icon(if (on) Icons.Default.Shield else Icons.Default.RemoveModerator, null, Modifier.size(18.dp)) },
        modifier = Modifier.padding(end = 4.dp),
    )
}

// ======================= Chat: one story =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit, onSettings: () -> Unit) {
    val story = ui.openStory ?: return
    val ctx = LocalContext.current
    var input by remember(story.id) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var showPoints by remember { mutableStateOf(false) }
    val withMic = rememberMicPermission(vm)
    val listState = rememberLazyListState()
    val itemCount = story.messages.size + (if (ui.generating) 1 else 0)

    LaunchedEffect(itemCount, ui.streamingText.length / 200) {
        if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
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
                                DropdownMenuItem(text = { Text("Main points (story memory)") }, leadingIcon = { Icon(Icons.Default.Checklist, null) },
                                    onClick = { menu = false; showPoints = true })
                            }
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
                val status = ui.engineStatus.ifEmpty { ui.illustrating ?: (if (ui.generating && ui.streamingText.isNotEmpty()) ui.genStatus else "") }
                if (status.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text(status, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (ui.illustrating != null) {
                    LinearProgressIndicator(progress = { ui.illustrateProgress }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
                if (story.messages.isNotEmpty() && !ui.generating && !story.isChat) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Continue the story", "Make that scene longer", "Rewrite that scene").forEach { q ->
                            SuggestionChip(onClick = { vm.send(q) }, label = { Text(q) })
                        }
                    }
                }
                VoiceBar(ui, vm)
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { withMic { if (ui.listening) vm.finishListening() else vm.startListening() } },
                        enabled = !ui.generating) {
                        Icon(if (ui.listening) Icons.Default.MicOff else Icons.Default.Mic, "Speak",
                            tint = if (ui.listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    }
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        placeholder = { Text(when {
                            story.isChat -> "Ask anything…"
                            story.messages.isEmpty() -> "Describe the first scenario…"
                            else -> "Next scenario, or ask for a change…"
                        }) },
                        modifier = Modifier.weight(1f), maxLines = 5,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (ui.generating) {
                        FilledIconButton(onClick = vm::stop) { Icon(Icons.Default.Stop, "Stop") }
                    } else {
                        FilledIconButton(onClick = { vm.send(input); input = "" }, enabled = input.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send")
                        }
                    }
                }
            }
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (story.messages.isEmpty() && !ui.generating) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.secondary)
                        if (story.isChat) {
                            Text("Ask me anything. Everything stays on this phone.", style = MaterialTheme.typography.titleMedium)
                        } else {
                            Text("Tell the story one scenario at a time.", style = MaterialTheme.typography.titleMedium)
                            Text("I'll turn each one into a full scene and keep the story going.")
                            Text("“A boy finds a talking kite on a rainy day in Kochi”", fontStyle = FontStyle.Italic)
                        }
                    }
                }
            }
            itemsIndexed(story.messages) { idx, m ->
                val speakKey = "${story.id}#$idx"
                MessageItem(m, onIllustrate = if (!m.fromUser && !m.blocked && ui.pictureModelsReady && ui.illustrating == null && !story.isChat)
                    ({ vm.illustrate(story.id, idx) }) else null,
                    speaking = ui.speakingKey == speakKey,
                    onSpeak = { vm.speak(speakKey, m.text) })
            }
            if (ui.generating) {
                item {
                    if (ui.streamingText.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp)); Text(ui.genStatus.ifEmpty { "Writing…" })
                        }
                    } else StoryText(ui.streamingText, emptyList())
                }
            }
        }
    }

    if (showPoints) MainPointsDialog(story.summary, onSave = vm::setMainPoints, onDismiss = { showPoints = false })
}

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
private fun MessageItem(m: ChatMessage, onIllustrate: (() -> Unit)?, speaking: Boolean, onSpeak: () -> Unit) {
    when {
        m.fromUser -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)) {
                Text(m.text, Modifier.padding(12.dp).widthIn(max = 520.dp))
            }
        }
        m.blocked -> Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Block, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp)); Text(m.text, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        else -> Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(20.dp)) {
                StoryText(m.text, m.illustrations)
                Row {
                    TextButton(onClick = onSpeak) {
                        Icon(if (speaking) Icons.Default.Stop else Icons.Default.VolumeUp, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (speaking) "Stop" else "Read aloud")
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
}

/** Story text with pictures placed in between the paragraphs. */
@Composable
private fun StoryText(text: String, illustrations: List<com.eduport.storyloom.data.Illustration>) {
    val paras = text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            paras.forEachIndexed { i, p ->
                val isTitle = i == 0 && p.length < 80 && !p.trim().endsWith(".")
                Text(
                    p.trim().removePrefix("#").removePrefix("#").trim().removeSurrounding("**"),
                    style = if (isTitle) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                    fontWeight = if (isTitle) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = if (isTitle) FontFamily.Default else FontFamily.Serif,
                )
                illustrations.filter { it.afterParagraph == i }.forEach { il ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        LocalImage(il.path, Modifier.fillMaxWidth(0.8f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
                        Text(il.caption, style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.8f))
                    }
                }
            }
        }
    }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(ui: UiState, vm: AppViewModel, onBack: () -> Unit, onModels: () -> Unit) {
    var confirmOff by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(ui.modelUrl) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importModel(it) } }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Settings") },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

            SettingsCard("Content") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Block 18+ content", style = MaterialTheme.typography.titleSmall)
                        Text(if (ui.adultFilterOn) "On: adult and sexual content is blocked in stories and pictures."
                             else "Off: no 18+ restriction.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = ui.adultFilterOn, onCheckedChange = { if (it) vm.setAdultFilter(true) else confirmOff = true })
                }
                Text("Sexual content involving minors is always blocked and can't be switched off.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }

            SettingsCard("Story") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoryLength.entries.forEach { l ->
                        FilterChip(selected = ui.storyLength == l, onClick = { vm.setLength(l) }, label = { Text("${l.label} (~${l.words} words)") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Simple English", style = MaterialTheme.typography.titleSmall)
                        Text("Short sentences and everyday words", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = ui.simpleEnglish, onCheckedChange = vm::setSimpleEnglish)
                }
                Text("Length of each scene")
                Text("Creativity: ${"%.1f".format(ui.creativity)}")
                Slider(value = ui.creativity, onValueChange = vm::setCreativity, valueRange = 0.3f..1.3f)
            }

            SettingsCard("Pictures") {
                if (ui.pictureModelsReady) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Add pictures in between stories automatically", Modifier.weight(1f))
                        Switch(checked = ui.autoIllustrate, onCheckedChange = vm::setAutoIllustrate)
                    }
                    Text("Pictures per story: ${ui.picturesPerStory}")
                    Slider(value = ui.picturesPerStory.toFloat(), onValueChange = { vm.setPicturesPerStory(it.toInt()) },
                        valueRange = 1f..4f, steps = 2)
                }
            }
            PictureModelsCard(ui, vm)

            SettingsCard("AI model") {
                val active = ui.models.firstOrNull { it.info.id == ui.activeModelId }?.info
                Text("In use: ${active?.name ?: "-"}", style = MaterialTheme.typography.titleSmall)
                Button(onClick = onModels) { Icon(Icons.Default.Memory, null); Spacer(Modifier.width(6.dp)); Text("Download or switch AI models") }
                Text("Running on: ${ui.backend}", style = MaterialTheme.typography.bodySmall)
                Button(onClick = vm::testAi) { Text("Test the AI") }
                ui.testResult?.let {
                    SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }

            SettingsCard("Speed (downloaded GGUF models)") {
                Text("Context size: ${ui.contextSize}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2048, 4096, 8192, 16384).forEach { c ->
                        FilterChip(selected = ui.contextSize == c, onClick = { vm.setContextSize(c) },
                            label = { Text(if (c == 4096) "$c (best)" else "$c") })
                    }
                }
                Text("Bigger remembers more but is slower. 4096 is the sweet spot; use 8192 or 16384 for very long stories.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                Text("CPU threads: ${ui.threads}")
                Slider(value = ui.threads.toFloat(), onValueChange = { vm.setThreads(it.toInt()) }, valueRange = 2f..8f, steps = 5)
                Text("4 is usually fastest (the phone's 4 fast cores).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }

            SettingsCard("Talking (offline voice)") {
                Text("Speak your scenarios and commands. Hands-free mode (headset icon in a story) listens, writes, reads the reply aloud and listens again.",
                    style = MaterialTheme.typography.bodySmall)
                when (val v = ui.voiceModelState) {
                    ModelDownloader.State.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Voice model ready ✓", Modifier.weight(1f)); TextButton(onClick = vm::deleteVoiceModel) { Text("Delete") }
                    }
                    is ModelDownloader.State.Downloading -> {
                        LinearProgressIndicator(progress = { v.progress }, Modifier.fillMaxWidth())
                        Text("${v.downloadedMb} of ${v.totalMb} MB")
                    }
                    is ModelDownloader.State.Failed -> {
                        Text(v.reason, color = MaterialTheme.colorScheme.error)
                        Button(onClick = vm::downloadVoiceModel) { Text("Retry") }
                    }
                    ModelDownloader.State.Missing -> Button(onClick = vm::downloadVoiceModel) { Text("Download voice model (148 MB)") }
                }
                Text("Say things like: “make it longer”, “read it again”, “add a picture”, “what are the main points”, " +
                    "“add character Ravi, a funny shopkeeper”, “stop”, “stop listening”, “new story”.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }

            SettingsCard("Built-in model (Gemma 4 E2B)") {
                val s = ui.models.firstOrNull { it.info.isBuiltin }?.state ?: ModelDownloader.State.Missing
                Text(when (s) {
                    ModelDownloader.State.Ready -> "Downloaded ✓"
                    is ModelDownloader.State.Downloading -> "Downloading ${(s.progress * 100).toInt()}%"
                    is ModelDownloader.State.Failed -> s.reason
                    ModelDownloader.State.Missing -> "Not downloaded"
                })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use GPU (faster on some tablets, may hang on others)", Modifier.weight(1f))
                    Switch(checked = ui.useGpu, onCheckedChange = vm::setUseGpu)
                }
                OutlinedTextField(url, { url = it }, label = { Text("Model download link") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.setModelUrl(url); vm.startModelDownload() }) { Text("Download again") }
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import file") }
                    TextButton(onClick = vm::deleteStoryModel) { Text("Delete") }
                }
                if (ui.engineStatus.isNotEmpty()) Text(ui.engineStatus)
            }
            Text("StoryLoom ${com.eduport.storyloom.BuildConfig.VERSION_NAME} • works offline after setup", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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
    var deleteId by remember { mutableStateOf<String?>(null) }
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
                Text("Download as many as you like and switch any time. Each one works fully offline once downloaded.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (active) AssistChip(onClick = {}, label = { Text("In use") },
                                leadingIcon = { Icon(Icons.Default.CheckCircle, null, Modifier.size(18.dp)) })
                        }
                        Text(listOf(if (m.sizeMb > 0) "%.1f GB".format(m.sizeMb / 1024.0) else "", m.note)
                            .filter { it.isNotBlank() }.joinToString("  •  "), style = MaterialTheme.typography.bodySmall)
                        when (val s = row.state) {
                            is ModelDownloader.State.Downloading -> {
                                LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth())
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${s.downloadedMb} of ${if (s.totalMb > 0) s.totalMb else "…"} MB • continues in the background",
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

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = vm::skipStorySetup) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Story setup") },
                actions = { TextButton(onClick = vm::skipStorySetup) { Text("Skip") } },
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
                Text("Give each character a name and their nature, so they act the same in every scene.",
                    style = MaterialTheme.typography.bodySmall)
                chars.forEachIndexed { i, c ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(c.name, { chars[i] = c.copy(name = it) }, label = { Text("Name") },
                                    singleLine = true, modifier = Modifier.weight(1f))
                                IconButton(onClick = { chars.removeAt(i) }) { Icon(Icons.Default.Delete, "Remove") }
                            }
                            OutlinedTextField(c.nature, { chars[i] = c.copy(nature = it) }, label = { Text("Nature (brave, shy, funny…)") },
                                modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(c.details, { chars[i] = c.copy(details = it) },
                                label = { Text("Age, looks or relation (optional)") }, modifier = Modifier.fillMaxWidth())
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
