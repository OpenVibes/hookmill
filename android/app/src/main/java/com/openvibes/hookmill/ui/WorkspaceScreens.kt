package com.openvibes.hookmill.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.ApiException
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.BuildConfig
import com.openvibes.hookmill.LiveService
import com.openvibes.hookmill.Material
import com.openvibes.hookmill.Notify
import com.openvibes.hookmill.Source
import com.openvibes.hookmill.Suggestion
import com.openvibes.hookmill.relativeTime
import com.openvibes.hookmill.shortTime
import com.openvibes.hookmill.todayUtc
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Material Screen

@Composable
fun MaterialScreen(
    model: AppModel,
    initialDay: String = "",
) {
    var kindFilter by remember { mutableStateOf("") }
    var dayFilter by remember(initialDay) { mutableStateOf(initialDay) }
    var search by remember { mutableStateOf("") }
    var showAddNote by remember { mutableStateOf(false) }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            model.uploadMaterialFromUris(uris, day = dayFilter.ifBlank { model.selectedDay })
        }
    }

    if (showAddNote) {
        AddNoteDialog(
            initialDay = dayFilter.ifBlank { model.selectedDay },
            onDismiss = { showAddNote = false },
            onSaved = { model.refreshMaterial(day = dayFilter.ifBlank { null }, silent = true) },
            model = model,
        )
    }

    val filtered = remember(model.allMaterial, kindFilter, dayFilter, search) {
        model.allMaterial.filter { m ->
            (kindFilter.isEmpty() || m.kind == kindFilter) &&
                (dayFilter.isBlank() || m.day == dayFilter.trim()) &&
                (search.isBlank() || (m.title + " " + m.text + " " + m.project).contains(search.trim(), ignoreCase = true))
        }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = "Material",
                subtitle = if (dayFilter.isNotBlank()) dayFilter else "${filtered.size} items",
                onBack = { model.back() },
                actions = {
                    IconButtonChip(
                        label = "Upload",
                        icon = { Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        onClick = { uploadPicker.launch("*/*") },
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = { showAddNote = true },
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Note", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val kinds = listOf("", "day", "project", "artifact", "commit", "session", "note", "upload", "agent")
                for (k in kinds) {
                    FilterChipFlat(
                        label = if (k.isEmpty()) "All kinds" else k,
                        selected = kindFilter == k,
                        onClick = { kindFilter = k },
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter material…", color = C.faint) },
                    singleLine = true,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.weight(1f),
                )
                if (dayFilter.isNotBlank()) {
                    FilterChipFlat(
                        label = "$dayFilter ×",
                        selected = true,
                        onClick = {
                            dayFilter = ""
                            model.refreshMaterial(day = null)
                        },
                    )
                }
            }

            if (model.materialError != null) {
                ErrorBanner(model.materialError!!, onRetry = { model.refreshMaterial() })
            }

            if (model.loadingMaterial && model.allMaterial.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
                }
            } else if (filtered.isEmpty()) {
                EmptyState("No material matches these filters", modifier = Modifier.padding(horizontal = 16.dp))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.id }) { m ->
                        MaterialRowCard(model = model, item = m)
                    }
                }
            }
        }
    }
}

@Composable
private fun IconButtonChip(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shape = CardRadius,
        border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = C.text),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    ) {
        icon()
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.5.sp)
    }
}

@Composable
private fun MaterialRowCard(model: AppModel, item: Material) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable { expanded = !expanded }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!item.thumb.isNullOrBlank()) {
                HookImage(
                    model = model,
                    urlOrPath = item.thumb,
                    contentDescription = item.title,
                    modifier = Modifier
                        .size(width = 48.dp, height = 38.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else {
                Box(
                    Modifier
                        .size(width = 42.dp, height = 36.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(C.raised),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (item.kind) {
                            "day" -> "DAY"
                            "commit" -> "GIT"
                            "artifact" -> "ART"
                            "note" -> "NTE"
                            "upload" -> "UPL"
                            "agent" -> "MCP"
                            else -> item.kind.take(3).uppercase()
                        },
                        color = C.muted,
                        fontFamily = Mono,
                        fontSize = 10.sp,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(item.title, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = if (expanded) 4 else 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(item.day, item.project.takeIf { it.isNotBlank() }, item.kind).joinToString(" · ")
                Text(meta, color = C.muted, fontFamily = Mono, fontSize = 11.sp)
            }
            if (item.usedCount > 0) {
                Pill("${item.usedCount}x")
            }
        }

        if (expanded) {
            if (item.cleanStory.isNotBlank()) {
                Text(item.cleanStory, color = C.text, fontSize = 13.5.sp, lineHeight = 19.5.sp)
            }
            if (!item.thumb.isNullOrBlank()) {
                HookImage(
                    model = model,
                    urlOrPath = item.thumb,
                    contentDescription = item.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(ChipRadius),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Voice Screen (read and edit)

@Composable
fun VoiceScreen(model: AppModel) {
    val scope = rememberCoroutineScope()
    val loaded = model.voice

    var profile by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("English") }
    var maxEmoji by remember { mutableStateOf("1") }
    var hashtags by remember { mutableStateOf(false) }
    var initialized by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var testIdeas by remember { mutableStateOf<List<Suggestion>?>(null) }

    LaunchedEffect(loaded) {
        if (loaded != null && !initialized) {
            profile = loaded.profile
            language = loaded.language
            maxEmoji = loaded.maxEmoji.toString()
            hashtags = loaded.hashtags
            initialized = true
        }
    }

    if (testIdeas != null) {
        AlertDialog(
            onDismissRequest = { testIdeas = null },
            containerColor = C.surface,
            titleContentColor = C.text,
            textContentColor = C.text,
            title = { Text("Voice test", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val items = testIdeas.orEmpty()
                    if (items.isEmpty()) {
                        Text("Add material for today to test this voice.", color = C.muted, fontSize = 13.5.sp)
                    } else {
                        for (s in items) {
                            Text("• ${s.text}", color = C.text, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { testIdeas = null }) {
                    Text("Done", color = C.accent)
                }
            },
        )
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = "Voice",
                onBack = { model.back() },
            )
        },
    ) { padding ->
        if (model.loadingVoice && loaded == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
            }
            return@Scaffold
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (model.voiceError != null) {
                ErrorBanner(model.voiceError!!, modifier = Modifier.padding(0.dp), onRetry = { model.refreshVoice() })
            }

            OutlinedTextField(
                value = profile,
                onValueChange = { profile = it },
                label = { Text("Rules and example posts") },
                minLines = 9,
                maxLines = 18,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = language,
                    onValueChange = { language = it },
                    label = { Text("Default language") },
                    singleLine = true,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.weight(1.3f),
                )
                OutlinedTextField(
                    value = maxEmoji,
                    onValueChange = { maxEmoji = it },
                    label = { Text("Max emoji") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CardRadius)
                    .background(C.surface)
                    .border(1.dp, C.line, CardRadius)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Allow hashtags", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Include hashtags in generated suggestions", color = C.muted, fontSize = 12.sp)
                }
                Switch(checked = hashtags, onCheckedChange = { hashtags = it }, colors = switchColors())
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (saving) return@Button
                        val api = model.api() ?: return@Button
                        val emojiCount = maxEmoji.toIntOrNull()?.coerceIn(0, 100) ?: 1
                        saving = true
                        scope.launch {
                            try {
                                val updated = api.patchVoice(
                                    profile = profile,
                                    language = language.trim().ifEmpty { "English" },
                                    maxEmoji = emojiCount,
                                    hashtags = hashtags,
                                )
                                model.voice = updated
                                model.say("Voice saved")
                            } catch (e: ApiException) {
                                model.say(model.onApiError(e))
                            } finally {
                                saving = false
                            }
                        }
                    },
                    enabled = !saving,
                    shape = CardRadius,
                    colors = primaryButtonColors(),
                    modifier = Modifier.weight(1.3f).height(46.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(17.dp))
                    } else {
                        Text("Save voice", fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = {
                        val api = model.api() ?: return@OutlinedButton
                        val emojiCount = maxEmoji.toIntOrNull()?.coerceIn(0, 100) ?: 1
                        scope.launch {
                            try {
                                model.voice = api.patchVoice(
                                    profile = profile,
                                    language = language.trim().ifEmpty { "English" },
                                    maxEmoji = emojiCount,
                                    hashtags = hashtags,
                                )
                                model.generateIdeas(day = todayUtc(), count = 3, angle = "one-liner") { ids ->
                                    scope.launch {
                                        try {
                                            val all = api.suggestions(day = todayUtc())
                                            testIdeas = all.filter { it.id in ids }
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                            } catch (e: ApiException) {
                                model.say(model.onApiError(e))
                            }
                        }
                    },
                    enabled = !model.generatingIdeas,
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Text(if (model.generatingIdeas) "Testing…" else "Test 3 ideas", color = C.text, fontSize = 13.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Sources Screen (read-only list with Sync now)

@Composable
fun SourcesScreen(model: AppModel) {
    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = "Sources",
                onBack = { model.back() },
            )
        },
    ) { padding ->
        if (model.loadingSources && model.sources.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
            }
            return@Scaffold
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (model.sourcesError != null) {
                ErrorBanner(model.sourcesError!!, modifier = Modifier.padding(0.dp), onRetry = { model.refreshSources() })
            }

            if (model.sources.isEmpty()) {
                EmptyState("No sources configured", "Configure Daytrail connections in the web app.")
            } else {
                for (s in model.sources) {
                    SourceCard(
                        source = s,
                        syncing = model.syncingSourceId == s.id,
                        onSyncNow = { model.syncSourceNow(s.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceCard(
    source: Source,
    syncing: Boolean,
    onSyncNow: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(source.name, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill(source.kind)
        }

        if (source.kind == "manual") {
            Text("Notes, phone share-sheet items, file uploads, and MCP agent contributions.", color = C.muted, fontSize = 13.sp)
        } else {
            Text(
                "${source.url} · ····${source.keyLast4}",
                color = C.muted,
                fontFamily = Mono,
                fontSize = 12.sp,
            )
            val syncText = buildString {
                append(if (source.enabled) "Automatic sync enabled" else "Automatic sync paused")
                append(" · ")
                append(if (source.lastSync != null) "Last synced ${relativeTime(source.lastSync)}" else "Awaiting first sync")
            }
            Text(syncText, color = C.text, fontSize = 13.sp)

            if (source.lastError.isNotBlank()) {
                Text(source.lastError, color = C.danger, fontSize = 12.5.sp)
            }

            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onSyncNow,
                enabled = !syncing,
                shape = CardRadius,
                colors = primaryButtonColors(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (syncing) {
                    CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Syncing…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync now", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Settings Screen

@Composable
fun SettingsScreen(model: AppModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveStatus by LiveService.status.collectAsState()
    val notificationsEnabled = Notify.allowed(context)
    var displayName by remember { mutableStateOf(model.store.name) }
    var savingName by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = "Settings",
                onBack = { model.back() },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Account & server
            SettingsCard("Account & Server") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("Display name") },
                        singleLine = true,
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                    if (displayName.trim() != model.store.name) {
                        TextButton(
                            enabled = !savingName,
                            onClick = {
                                val api = model.api() ?: return@TextButton
                                savingName = true
                                scope.launch {
                                    try {
                                        val u = api.patchMe(displayName.trim())
                                        model.store.name = u.name
                                        displayName = u.name
                                        model.say("Name saved")
                                    } catch (e: ApiException) {
                                        model.say(model.onApiError(e))
                                    } finally {
                                        savingName = false
                                    }
                                }
                            }
                        ) {
                            Text("Save", color = C.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                HorizontalDivider(color = C.line)
                SettingsInfoRow("Email", model.store.email.ifBlank { "—" })
                HorizontalDivider(color = C.line)
                SettingsInfoRow("Role", model.store.role.ifBlank { "—" })
                HorizontalDivider(color = C.line)
                SettingsInfoRow("Server", model.store.server.trimEnd('/'), mono = true)
            }

            if (!notificationsEnabled) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.accentSoft)
                        .border(1.dp, C.accent.copy(alpha = 0.4f), CardRadius)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "System notifications are turned off for Hookmill.",
                        color = C.text,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            try { context.startActivity(i) } catch (_: Exception) {}
                        }
                    ) {
                        Text("Enable", color = C.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Notifications & Live mode
            SettingsCard("Notifications") {
                SettingsSwitchRow(
                    title = "Orders",
                    detail = "Notify with preview image when an order finishes, or alert immediately if it fails",
                    checked = model.notifyOrders,
                    onCheckedChange = { model.setNotifyOrdersPref(it) },
                )
                HorizontalDivider(color = C.line)
                SettingsSwitchRow(
                    title = "Ideas",
                    detail = "Quiet notice when new post suggestions are generated",
                    checked = model.notifyIdeas,
                    onCheckedChange = { model.setNotifyIdeasPref(it) },
                )
                HorizontalDivider(color = C.line)
                SettingsSwitchRow(
                    title = "Live mode",
                    detail = if (model.liveMode) "Foreground SSE stream · $liveStatus" else "Hold SSE stream open in the background for instant alerts (otherwise polls every 15 min)",
                    checked = model.liveMode,
                    onCheckedChange = { model.setLive(it) },
                )
            }

            model.prefs?.takeIf { it.cleanDays != null }?.let { p ->
                SettingsCard("Clean up") {
                    DaysRow("Move completed posts to the trash after", p.cleanDays ?: 0) { model.setDays("clean_days", it) }
                    HorizontalDivider(color = C.line)
                    DaysRow("Delete from the trash after", p.trashDays ?: 0) { model.setDays("trash_days", it) }
                }
            }

            // Active runners
            if (model.runners.isNotEmpty()) {
                SettingsCard("Online runners") {
                    model.runners.forEachIndexed { idx, r ->
                        if (idx > 0) HorizontalDivider(color = C.line)
                        SettingsInfoRow(
                            label = r.name,
                            value = "${r.agents.joinToString(" · ")} · ${shortTime(r.lastSeen)}",
                            mono = true,
                        )
                    }
                }
            }

            // Sign out
            OutlinedButton(
                onClick = { model.signOut() },
                shape = CardRadius,
                border = androidx.compose.foundation.BorderStroke(1.dp, C.danger.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = C.danger),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Text("Sign out", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
            }

            Text(
                "Hookmill Android v${BuildConfig.VERSION_NAME}",
                color = C.faint,
                fontFamily = Mono,
                fontSize = 11.5.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Kicker(title, modifier = Modifier.padding(start = 2.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(CardRadius)
                .background(C.surface)
                .border(1.dp, C.line, CardRadius)
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String, mono: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = C.muted, fontSize = 13.5.sp)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            color = C.text,
            fontSize = if (mono) 12.sp else 13.5.sp,
            fontFamily = if (mono) Mono else null,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(detail, color = C.muted, fontSize = 12.sp, lineHeight = 16.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = switchColors())
    }
}
