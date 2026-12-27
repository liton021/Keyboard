@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.example.keyboard

import android.Manifest
import android.content.pm.PackageManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat

@Composable
internal fun SettingsApp(model: SettingsViewModel, initialPage: String) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var editDefault by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = context as MainActivity
    var enabled by remember { mutableStateOf(ImePlatform.isEnabled(context)) }
    var selected by remember { mutableStateOf(ImePlatform.isSelected(context)) }
    var mic by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabled = ImePlatform.isEnabled(context)
                selected = ImePlatform.isSelected(context)
                mic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    val snackbar = remember { SnackbarHostState() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val typingPanel = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    // On some Android versions the IME resizes the activity window (adjustResize)
    // instead of reporting IME insets to Compose. Track the content height as well
    // as the insets so both paths hide the bottom bar and expose the preview.
    // Reset the height baseline when orientation changes so a landscape window
    // is never mistaken for a portrait window shrunk by the keyboard.
    val orientation = LocalConfiguration.current.orientation
    var viewportHeight by remember(orientation) { mutableStateOf(0) }
    var fullViewportHeight by remember(orientation) { mutableStateOf(0) }
    val keyboardThreshold = with(density) { 80.dp.roundToPx() }
    val keyboardResized = viewportHeight > 0 && fullViewportHeight > 0 &&
        viewportHeight < fullViewportHeight - keyboardThreshold
    val imeBottom = WindowInsets.ime.getBottom(density)
    val imeVisible = imeBottom > 0 || keyboardResized
    val firstPage = remember { mutableStateOf(true) }
    LaunchedEffect(page) {
        if (firstPage.value) firstPage.value = false else scrollState.scrollTo(0)
    }
    LaunchedEffect(imeVisible) {
        android.util.Log.d("LipiswarSettings",
            "imeVisible=$imeVisible imeBottom=$imeBottom viewport=$viewportHeight/$fullViewportHeight")
    }
    LaunchedEffect(imeVisible, imeBottom, viewportHeight, page) {
        if (imeVisible && page == "home") {
            // Wait for the bottom bar/layout update, then keep the preview above the keyboard.
            withFrameNanos { }
            typingPanel.bringIntoView()
        }
    }
    LaunchedEffect(message) {
        if (message.isNotEmpty()) {
            snackbar.showSnackbar(message, duration = SnackbarDuration.Long)
            model.dismissMessage()
        }
    }
    BackHandler(enabled = page != "home") { page = "home" }
    KeyboardAppTheme(settings.theme) {
        val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding().onSizeChanged { size ->
                if (size.height > fullViewportHeight) fullViewportHeight = size.height
                viewportHeight = size.height
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!imeVisible) NavigationBar {
                    listOf(
                        Triple("home", "Home", Icons.Outlined.Keyboard),
                        Triple("voice", "Voice", Icons.Outlined.MicNone),
                        Triple("keyboard", "Keyboard", Icons.Outlined.Tune),
                    ).forEach { (id, label, icon) ->
                        NavigationBarItem(selected = page == id, onClick = { keyboardController?.hide(); page = id },
                            icon = { Icon(icon, null) }, label = { Text(label) },
                            modifier = Modifier.testTag("nav_$id"))
                    }
                }
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(PaddingValues(20.dp, 20.dp, 20.dp, 28.dp))
                        .testTag("settings_list"),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page != "home") IconButton(onClick = { page = "home" }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Home")
                        }
                        Column(Modifier.weight(1f)) {
                            Text(when (page) { "voice" -> "Voice input"; "keyboard" -> "Your keyboard"; else -> "Lipiswar" },
                                style = MaterialTheme.typography.headlineLarge)
                            Hint(when (page) { "voice" -> "Your keys. Your choice of AI."; "keyboard" -> "Make typing feel right."; else -> "লিপিস্বর · English & বাংলা" })
                        }
                        if (page == "home") Icon(Icons.Outlined.GraphicEq, null,
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    }
                    when (page) {
                        "home" -> {
                            Panel {
                                Text(if (selected) "Ready to type" else if (enabled) "Choose your keyboard" else "Set up Lipiswar",
                                    style = MaterialTheme.typography.titleLarge)
                                Hint(if (selected) "Your keyboard is on. Try a few words below."
                                    else "Enable Lipiswar in Android settings, then select it.")
                                FilledTonalButton(onClick = { ImePlatform.openSettings(activity) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (enabled) "Android keyboard settings" else "Enable keyboard")
                                }
                                OutlinedButton(onClick = { ImePlatform.showPicker(context) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Select keyboard")
                                }
                            }
                            Panel(Modifier.bringIntoViewRequester(typingPanel).testTag("typing_panel")) {
                                Text("Try typing", style = MaterialTheme.typography.titleMedium)
                                Hint("Tap the globe on the keyboard for বাংলা. Type ami → আমি.")
                                val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
                                val hintColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
                                AndroidView(factory = { ctx -> EditText(ctx).apply {
                                    hint = "Type or dictate here"
                                    contentDescription = "Typing preview"
                                    minLines = 3
                                    gravity = android.view.Gravity.TOP
                                    textSize = 18f
                                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                    setPadding(12, 12, 12, 12)
                                } }, update = { it.setTextColor(foreground); it.setHintTextColor(hintColor) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 128.dp))
                            }
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Speak in your own language", style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text("Optional voice input uses your own AI keys. Typing and word suggestions work offline.",
                                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    TextButton(onClick = { page = "voice" }) { Text("Set up voice input") }
                                }
                            }
                            Hint("Hold a letter on the top row for its number. Hold the globe to switch keyboards.")
                        }
                        "voice" -> {
                            Panel {
                                Text("Microphone", style = MaterialTheme.typography.titleMedium)
                                Hint(if (mic) "Microphone access is allowed. Recordings start only when you tap the mic."
                                    else "Allow microphone access to record a voice message.")
                                OutlinedButton(onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) }) {
                                    Icon(Icons.Outlined.MicNone, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                    Text(if (mic) "Microphone allowed" else "Allow microphone")
                                }
                            }
                            Panel(Modifier.testTag("voice_mode_panel")) {
                                Text("Mic behavior", style = MaterialTheme.typography.titleMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VoiceMode.entries.forEach { mode ->
                                        FilterChip(selected = settings.voiceMode == mode,
                                            onClick = { model.update { it.copy(voiceMode = mode) } },
                                            label = { Text(mode.label) }, modifier = Modifier.testTag("voice_mode_${mode.id}"))
                                    }
                                }
                                Hint(if (settings.voiceMode == VoiceMode.LIVE)
                                    "Live writes the words directly into the input field as you speak. Tap ✓ to finish; Cancel removes the live text. Leaving the field keeps the visible words."
                                else "Record keeps audio on your phone until you tap Send, then asks a recording model to transcribe it.")
                                Hint("One mic on the keyboard uses this choice. Tap Record / Live beside the mic to change it.")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Your AI chain", style = MaterialTheme.typography.titleLarge)
                                    Hint(AiFailover.statusLine(settings.ai, System.currentTimeMillis(), true))
                                }
                                IconButton(onClick = { editId = null; editor = true }, modifier = Modifier.testTag("add_ai")) {
                                    Icon(Icons.Outlined.Add, "Add an AI")
                                }
                            }
                            if (settings.ai.backends.isEmpty()) Hint("No AI yet. Add a model and API key to start dictating.")
                            settings.ai.backends.forEachIndexed { index, backend ->
                                BackendPanel(backend, index, settings.ai, busy.isNotEmpty(),
                                    edit = { editId = backend.id; editor = true },
                                    test = { model.test(setOf(backend.id)) },
                                    first = { model.useForVoice(backend.id) },
                                    up = { model.move(backend.id, -1) }, down = { model.move(backend.id, 1) },
                                    toggle = { model.toggle(backend.id) }, remove = { model.remove(backend.id) })
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { editId = null; editor = true }) { Text("Add an AI") }
                                OutlinedButton(onClick = { model.test() }, enabled = busy.isEmpty()) {
                                    Text(if (busy.isEmpty()) "Test all connections" else "Testing…")
                                }
                            }
                            Hint("Connection checks test text replies or a Live connection handshake. They do not test microphone transcription.")
                            val plan = settings.voiceMode.plan(settings.ai, System.currentTimeMillis())
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Next ${settings.voiceMode.label.lowercase()} input", style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text(if (plan.isEmpty()) "Enable a ${settings.voiceMode.label} model with an API key above." else plan.joinToString(" → ") { it.displayName },
                                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text("${settings.ai.attemptsPerBackend} tries per AI, within this mode. If all fail, no text is inserted.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                            Panel {
                                Text("Default API key", style = MaterialTheme.typography.titleMedium)
                                Hint(if (settings.defaultApiKey.isBlank()) "Optional: use one key for models from the same provider."
                                    else "Saved on this device. Individual AI keys can override it.")
                                OutlinedButton(onClick = { editDefault = true }) { Text("Change default key") }
                            }
                            Panel {
                                Text("When an AI fails", style = MaterialTheme.typography.titleMedium)
                                ToggleRow("Switch to the next AI", "Retry the same recording on the next available AI.", settings.ai.failoverEnabled) {
                                    checked -> model.updateAi { it.copy(failoverEnabled = checked) }
                                }
                                NumberChoices("Tries per AI", settings.ai.attemptsPerBackend, 3) { n -> model.updateAi { it.copy(attemptsPerBackend = n) } }
                                NumberChoices("AIs to try at most", settings.ai.maxAttempts, 5) { n -> model.updateAi { it.copy(maxAttempts = n) } }
                                Text("Cooldown after failure", style = MaterialTheme.typography.titleSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(30_000L to "30 sec", 120_000L to "2 min", 600_000L to "10 min", 1_800_000L to "30 min").forEach { (ms, label) ->
                                        FilterChip(selected = settings.ai.cooldownMs == ms,
                                            onClick = { model.updateAi { it.copy(cooldownMs = ms) } }, label = { Text(label) })
                                    }
                                }
                                Hint("Repeated failures increase the wait up to an hour. A working AI is remembered for the next message.")
                                TextButton(onClick = { model.updateAi(AiFailover::clearHealth) }) { Text("Reset AI health") }
                            }
                            Hint("Live and Record use separate model chains. Live streams while the mic is on; Record uploads after Send. Both stop after three minutes. Audio already sent cannot be recalled.")
                        }
                        else -> {
                            Panel {
                                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                                Hint("The same theme applies to the app and keyboard.")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (id, title) ->
                                        FilterChip(selected = settings.theme == id, onClick = { model.update { it.copy(theme = id) } },
                                            label = { Text(title) }, modifier = Modifier.testTag("theme_$id"))
                                    }
                                }
                            }
                            Panel {
                                Text("Key feedback", style = MaterialTheme.typography.titleMedium)
                                ToggleRow("Haptic feedback", "Vibrate on key press", settings.haptics) { value -> model.update { it.copy(haptics = value) } }
                                HorizontalDivider()
                                ToggleRow("Key sound", "Click on each key", settings.sound) { value -> model.update { it.copy(sound = value) } }
                            }
                            Panel {
                                Text("Typing language", style = MaterialTheme.typography.titleMedium)
                                Hint("The globe switches between English and বাংলা while typing.")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("en" to "English", "bn" to "বাংলা").forEach { (id, title) ->
                                        FilterChip(selected = settings.language == id,
                                            onClick = { model.update { it.copy(language = id) } }, label = { Text(title) })
                                    }
                                }
                                Hint("বাংলা uses phonetic input: ami → আমি, bangla → বাংলা. Case matters: t → ত, T → ট.")
                            }
                            Panel {
                                Text("Suggestions & emoji", style = MaterialTheme.typography.titleMedium)
                                ToggleRow("Learn my typing", "Learn completed words, word combinations and the emoji you use with them. Stored on this device.", settings.learnTyping) {
                                    value -> model.update { it.copy(learnTyping = value) }
                                }
                                ToggleRow("Remember recent emoji", "Keep your recently used emoji in the picker.", settings.rememberEmoji) {
                                    value -> model.update { it.copy(rememberEmoji = value) }
                                }
                                TextButton(onClick = { model.clearTypingData("learning") }, modifier = Modifier.testTag("clear_learning")) { Text("Clear learned words & emoji associations") }
                                TextButton(onClick = { model.clearTypingData("emoji") }, modifier = Modifier.testTag("clear_emoji")) { Text("Clear recent emoji") }
                                Hint("Hold a suggestion to remove it. Hold comma on the keyboard to open emoji.")
                            }
                            Panel {
                                Text("Clipboard", style = MaterialTheme.typography.titleMedium)
                                ToggleRow("Clipboard history", "Save copied text and images. Pinned clips stay after a restart.", settings.clipboardHistory) {
                                    value -> model.update { it.copy(clipboardHistory = value) }
                                }
                                Text("Expire older clips after", style = MaterialTheme.typography.titleSmall)
                                Hint("The latest 7 unpinned clips stay available.")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(1 to "1 hour", 24 to "24 hours", 0 to "Until removed").forEach { (hours, label) ->
                                        FilterChip(selected = settings.clipboardRetentionHours == hours,
                                            onClick = { model.update { it.copy(clipboardRetentionHours = hours) } }, label = { Text(label) })
                                    }
                                }
                                TextButton(onClick = { model.clearTypingData("clipboard") }, modifier = Modifier.testTag("clear_clipboard")) { Text("Clear clipboard including pinned clips") }
                            }
                            Panel {
                                Text("On your device", style = MaterialTheme.typography.titleMedium)
                                Hint("Typing, predictions, clipboard and emoji work offline. Private fields turn off personal learning. Clearing app data or uninstalling removes saved words, emoji and clips.")
                                Text("Lipiswar ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge)
                                Hint("Native Android · Kotlin & Java")
                            }
                        }
                    }
                }
            }
        }
        if (editor) BackendEditor(settings.ai.backend(editId.orEmpty()), settings.defaultApiKey,
            onDismiss = { editor = false }, onSave = { draft -> model.saveBackend(editId, draft); editor = false })
        if (editDefault) DefaultKeyEditor(settings.defaultApiKey, { editDefault = false }) {
            model.setDefaultKey(it); editDefault = false
        }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Hint(text: String) { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
private fun ToggleRow(title: String, detail: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge); Hint(detail)
        }
        Switch(checked = value, onCheckedChange = onChange, modifier = Modifier.testTag(title))
    }
}

@Composable
private fun NumberChoices(title: String, value: Int, max: Int, onChange: (Int) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..max).forEach { n -> FilterChip(selected = value == n, onClick = { onChange(n) },
                label = { Text("$n") }, modifier = Modifier.testTag("$title-$n")) }
        }
    }
}

@Composable
private fun BackendPanel(
    backend: AiBackend, index: Int, settings: AiSettings, busy: Boolean,
    edit: () -> Unit, test: () -> Unit, first: () -> Unit,
    up: () -> Unit, down: () -> Unit, toggle: () -> Unit, remove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f).clickable(onClick = edit)) {
                Text(backend.displayName, style = MaterialTheme.typography.titleMedium)
                Hint("${if (backend.isLiveTranscription) "Gemini Live" else backend.kind.label} · ${backend.model}")
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Options for ${backend.displayName}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    listOf(
                        "Edit" to edit,
                        (if (backend.isLiveTranscription) "Use Live" else "Use Record") to first,
                        (if (backend.enabled) "Skip this AI" else "Include this AI") to toggle,
                        "Remove" to remove,
                    ).forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() }) }
                    if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; up() })
                    if (index < settings.backends.lastIndex) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; down() })
                }
            }
        }
        val status = when {
            !backend.enabled -> "Disabled"
            !backend.isConfigured -> "Needs a model and API key"
            !backend.acceptsAudio -> "Text only · skipped for dictation"
            backend.isParked(System.currentTimeMillis()) -> "Cooling down · ${backend.lastErrorKind.lowercase().replace('_', ' ')}"
            else -> backend.healthLine
        }
        Text(status, style = MaterialTheme.typography.bodySmall,
            color = if (backend.failures > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (settings.preferredId == backend.id && backend.isConfigured) Text(
            "Asked first in ${if (backend.isLiveTranscription) "Live" else "Record"}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = first, enabled = backend.model.isNotBlank() && backend.apiKey.isNotBlank(),
                modifier = Modifier.testTag("use_voice_${backend.id}")) {
                val mode = if (backend.isLiveTranscription) "Live" else "Record"
                Text(if (!backend.enabled || !backend.acceptsAudio) "Enable & use $mode" else "Use $mode")
            }
            TextButton(onClick = edit) { Text("Edit") }
            TextButton(onClick = test, enabled = !busy && backend.isConfigured) { Text("Test connection") }
        }
    }
}

@Composable
private fun DefaultKeyEditor(initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var key by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text("Default API key") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint("Updates blank keys and AIs still using the previous default. Clearing it keeps existing AI keys.")
            OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.testTag("default_key"))
        } },
        confirmButton = { TextButton(onClick = { save(key) }) { Text("Save key") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun BackendEditor(initial: AiBackend?, defaultKey: String, onDismiss: () -> Unit, onSave: (AiBackend) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(initial?.kind?.name ?: AiKind.GEMINI.name) }
    var name by rememberSaveable { mutableStateOf(initial?.label.orEmpty()) }
    var model by rememberSaveable { mutableStateOf(initial?.model.orEmpty()) }
    var key by rememberSaveable { mutableStateOf(initial?.apiKey.orEmpty()) }
    var base by rememberSaveable { mutableStateOf(initial?.baseUrl.orEmpty()) }
    var audio by rememberSaveable { mutableStateOf(initial?.acceptsAudio ?: true) }
    var enabled by rememberSaveable { mutableStateOf(initial?.enabled ?: true) }
    var useDefault by rememberSaveable { mutableStateOf(initial == null && defaultKey.isNotBlank()) }
    var error by rememberSaveable { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(16.dp).widthIn(max = 560.dp)) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.imePadding().testTag("ai_editor")) {
                item { Text(if (initial == null) "Add an AI" else "Edit this AI", style = MaterialTheme.typography.titleLarge) }
                item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiKind.entries.forEach { value -> FilterChip(kind == value.name, { kind = value.name }, label = { Text(value.label) }) }
                } }
                item { OutlinedTextField(model, { model = it }, label = { Text("Model id") }, singleLine = true,
                    placeholder = { Text(if (kind == "GEMINI") AiSettings.DEFAULT_GEMINI_MODEL else "Your audio-capable model") },
                    modifier = Modifier.fillMaxWidth().testTag("model_id")) }
                if (kind == AiKind.GEMINI.name) item {
                    FilterChip(selected = model == "gemini-transcribe-live-1",
                        onClick = { model = "gemini-transcribe-live-1"; audio = true },
                        label = { Text("Transcribe Live 1") }, modifier = Modifier.testTag("live_stable_preset"))
                    FilterChip(selected = model == "gemini-3.5-transcribe-live",
                        onClick = { model = "gemini-3.5-transcribe-live"; audio = true },
                        label = { Text("3.5 Transcribe Live") }, modifier = Modifier.testTag("live_model_preset"))
                    if (model in listOf("gemini-3.5-transcribe-live", "gemini-transcribe-live-1")) {
                        Hint("For Live mode. Writes into the active input field as you speak; ✓ finishes and keeps the final text.")
                    }
                }
                item { OutlinedTextField(name, { name = it }, label = { Text("Label (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ai_name")) }
                item { ToggleRow("Use default API key", if (defaultKey.isBlank()) "No default key saved yet." else "Use the key saved in voice settings.", useDefault) { useDefault = it && defaultKey.isNotBlank() } }
                if (!useDefault) item { OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().testTag("api_key")) }
                item { OutlinedTextField(base, { base = it }, label = { Text("Base URL (optional)") }, singleLine = true,
                    placeholder = { Text(AiKind.valueOf(kind).defaultBaseUrl) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("base_url")) }
                item { ToggleRow("Can listen to audio", "Text-only AIs are skipped when dictating.", audio) { audio = it } }
                item { ToggleRow("Include this AI", "Available in the chain when enabled.", enabled) { enabled = it } }
                if (error.isNotEmpty()) item { Text(error, color = MaterialTheme.colorScheme.error) }
                item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(onClick = {
                        val chosenKey = if (useDefault) defaultKey else key.trim()
                        val uri = runCatching { java.net.URI(base.trim()) }.getOrNull()
                        error = when {
                            model.isBlank() -> "Enter a model id."
                            !Regex("^[a-zA-Z0-9._:/-]+$").matches(model.trim()) -> "The model id contains invalid characters."
                            chosenKey.isBlank() -> "Enter an API key or use a saved default key."
                            base.isNotBlank() && (uri?.scheme !in listOf("http", "https") || uri?.host.isNullOrBlank()) -> "Enter a valid http:// or https:// base URL."
                            else -> ""
                        }
                        if (error.isEmpty()) onSave(AiBackend(initial?.id ?: "new", name.trim().ifBlank { AiConfigStore.prettyModelId(model.trim()) },
                            AiKind.valueOf(kind), model.trim(), chosenKey, base.trim().trimEnd('/'), audio, enabled))
                    }, modifier = Modifier.weight(1f).testTag("save_ai")) { Text("Save AI") }
                } }
            }
        }
    }
}
