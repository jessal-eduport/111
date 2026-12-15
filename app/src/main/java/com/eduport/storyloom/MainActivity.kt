package com.eduport.storyloom

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eduport.storyloom.ai.ModelDownloader
import com.eduport.storyloom.ui.AppViewModel
import com.eduport.storyloom.ui.ChatScreen
import com.eduport.storyloom.ui.EmptyStoryPane
import com.eduport.storyloom.ui.isWideScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eduport.storyloom.ui.HomeScreen
import com.eduport.storyloom.ui.LocalFontScale
import com.eduport.storyloom.ui.LockScreen
import com.eduport.storyloom.ui.LibraryScreen
import com.eduport.storyloom.ui.ModelsScreen
import com.eduport.storyloom.ui.SettingsScreen
import com.eduport.storyloom.ui.SetupScreen
import com.eduport.storyloom.ui.StorySetupScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.eduport.storyloom.ai.CrashGuard.installHandler(applicationContext)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContent {
            val ui by vm.ui.collectAsStateWithLifecycle()
            val dark = when (ui.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            StoryLoomTheme(dark) { CompositionLocalProvider(LocalFontScale provides ui.fontScale) { Root(vm) } }
        }
    }

    override fun onStop() {
        super.onStop()
        // Lock again when the app goes to the background (only if a PIN is set).
        if (!isChangingConfigurations) vm.lockIfNeeded()
    }
}

private val Plum = Color(0xFF5B3A8E)
private val Gold = Color(0xFFE0A93B)

@Composable
fun StoryLoomTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark)
        darkColorScheme(primary = Color(0xFFCBB6F2), secondary = Gold, tertiary = Gold)
    else
        lightColorScheme(primary = Plum, secondary = Gold, tertiary = Color(0xFF9A6B12),
            background = Color(0xFFFBF8F3), surface = Color(0xFFFBF8F3))
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun Root(vm: AppViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    val ctx = LocalContext.current

    LaunchedEffect(ui.toast) {
        ui.toast?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); vm.toastShown() }
    }

    val needsSetup = ui.modelState !is ModelDownloader.State.Ready && !ui.skippedSetup

    ui.crashNotice?.let { msg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::dismissCrashNotice,
            title = { androidx.compose.material3.Text("The AI crashed last time") },
            text = { androidx.compose.material3.Text(msg + if (ui.lastCrash.isNotBlank()) "\n\nDetails:\n" + ui.lastCrash.take(600) else "") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = vm::dismissCrashNotice) { androidx.compose.material3.Text("OK") } },
        )
    }

    // A strip at the top while the internet is in use; otherwise everything is offline.
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
    if (ui.netUse.isNotEmpty()) {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.tertiaryContainer) {
            androidx.compose.material3.Text(
                "🌐 Using the internet: " + ui.netUse.distinct().joinToString(", "),
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                modifier = Modifier.fillMaxWidth().statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
    // The lock covers the screens instead of replacing them, so file pickers and typed text survive it.
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().weight(1f)
        .then(if (ui.netUse.isNotEmpty()) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
    when {
        showLibrary -> {
            BackHandler { showLibrary = false }
            LibraryScreen(ui, vm, onBack = { showLibrary = false })
        }
        showModels -> {
            BackHandler { showModels = false }
            ModelsScreen(ui, vm, onBack = { showModels = false })
        }
        showSettings -> {
            BackHandler { showSettings = false }
            SettingsScreen(ui, vm, onBack = { showSettings = false }, onModels = { showModels = true })
        }
        needsSetup -> SetupScreen(ui, vm, onModels = { showModels = true })
        ui.openStory?.let { !it.isChat && !it.setupDone } == true -> {
            BackHandler { vm.skipStorySetup() }
            StorySetupScreen(ui, vm)
        }
        // Tablets / big screens: story list on the left, the open story on the right.
        isWideScreen(840) -> Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(380.dp).fillMaxHeight()) {
                HomeScreen(ui, vm, onSettings = { showSettings = true }, onModels = { showModels = true }, onLibrary = { showLibrary = true })
            }
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (ui.openStory != null) {
                    BackHandler { vm.openStory(null) }
                    ChatScreen(ui, vm, onBack = { vm.openStory(null) }, onSettings = { showSettings = true })
                } else EmptyStoryPane()
            }
        }
        ui.openStory != null -> {
            BackHandler { vm.openStory(null) }
            ChatScreen(ui, vm, onBack = { vm.openStory(null) }, onSettings = { showSettings = true })
        }
        else -> HomeScreen(ui, vm, onSettings = { showSettings = true }, onModels = { showModels = true }, onLibrary = { showLibrary = true })
    }
    if (ui.locked) LockScreen(vm)
    }
    }
}
