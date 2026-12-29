package com.openvibes.hookmill.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.ApiException
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.Draft
import com.openvibes.hookmill.Media
import com.openvibes.hookmill.PostApp
import com.openvibes.hookmill.PostTab
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.filmLength
import com.openvibes.hookmill.plannedWords
import com.openvibes.hookmill.postsFor
import kotlinx.coroutines.launch

/** The list to work through: every post with its app and its film, and a tick for when it is out. */
@Composable
fun DraftsScreen(model: AppModel) {
    val tab = model.draftsTab
    val rows = remember(tab, model.drafts, model.trash) { postsFor(tab, model.drafts, model.trash) }
    val used = remember(rows) { rows.map { it.app?.id ?: 0L }.toSet() }
    val only = model.draftsApp?.takeIf { it in used }
    val shown = if (only == null) rows else rows.filter { (it.app?.id ?: 0L) == only }
    var sure by remember { mutableStateOf<List<Long>>(emptyList()) }

    if (sure.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { sure = emptyList() },
            containerColor = C.raised,
            title = { Text(if (sure.size == 1) "Delete this post for good?" else "Delete ${sure.size} posts for good?", fontFamily = Head, fontSize = 20.sp) },
            text = { Text("This can't be undone. Films and pictures stay in Assets.", color = C.muted, fontSize = 15.sp) },
            confirmButton = {
                TextButton(onClick = { model.purgeDrafts(sure); sure = emptyList() }) {
                    Text("Delete", color = C.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(onClick = { sure = emptyList() }) { Text("Keep", color = C.text) } },
        )
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            RootTopBar(
                title = "Posts",
                model = model,
                extraActions = {
                    Button(
                        onClick = { model.openDraft(0L) },
                        shape = ChipRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("New", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        },
        bottomBar = {
            BottomNav(active = Screen.Drafts, activeOrdersCount = model.activeOrdersCount, onSelect = { model.switchTab(it) })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (t in PostTab.entries) {
                    val on = t == tab
                    Row(
                        Modifier
                            .clip(ChipRadius)
                            .background(if (on) C.raised else Color.Transparent)
                            .clickable(role = Role.Tab) { model.draftsTab = t; model.draftsApp = null }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t.label, color = if (on) C.text else C.muted, fontFamily = Head, fontSize = 16.sp)
                        val n = when (t) {
                            PostTab.TO_POST -> model.drafts.count { !it.isDone }
                            PostTab.COMPLETED -> model.drafts.count { it.isDone }
                            PostTab.TRASH -> model.trash.size
                        }
                        Text("$n", color = C.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            val apps = model.apps.filter { it.id in used }
            if (used.size > 1 && apps.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(apps, key = { it.id }) { a ->
                        val on = only == a.id
                        Row(
                            Modifier
                                .clip(ChipRadius)
                                .background(if (on) C.raised else Color.Transparent)
                                .clickable { model.draftsApp = if (on) null else a.id }
                                .padding(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppMark(model, a, 30.dp, dim = only != null && !on)
                            if (on) Text(a.name, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    }
                }
            } else Spacer(Modifier.height(8.dp))

            model.prefs?.let { p ->
                if (tab == PostTab.COMPLETED && p.cleanDays != null)
                    Strip("Clear after", p.cleanDays, { model.setDays("clean_days", it) }, "Trash all", rows.isNotEmpty()) { model.trashDrafts(rows.map { it.id }) }
                if (tab == PostTab.TRASH && p.trashDays != null && rows.isNotEmpty())
                    Strip("Empty after", p.trashDays, { model.setDays("trash_days", it) }, "Empty now", true) { sure = rows.map { it.id } }
            }

            model.draftsError?.let { ErrorBanner(message = it, onRetry = { model.refreshDrafts(silent = false) }) }

            if (model.loadingDrafts && model.drafts.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (shown.isEmpty()) {
                val (title, detail) = when (tab) {
                    PostTab.TO_POST -> "Nothing waiting." to "Write a post, or keep one of today's ideas."
                    PostTab.COMPLETED -> "Nothing completed yet." to "Tick a post once it's on X and it moves here."
                    PostTab.TRASH -> "The trash is empty." to "What you throw away can be brought back from here."
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = 72.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(title, color = C.text, fontFamily = Head, fontSize = 20.sp)
                    Text(detail, color = C.muted, fontSize = 14.5.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 20.dp)) {
                    items(shown, key = { "$tab-${it.id}" }) { d ->
                        Box(Modifier.animateItem()) {
                            when (tab) {
                                PostTab.TRASH -> PostRow(model, d, tab, onDelete = { sure = listOf(d.id) })
                                else -> SwipeAway(model, d) { PostRow(model, d, tab) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Strip(label: String, days: Int, onDays: (Int) -> Unit, action: String, enabled: Boolean, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(CardRadius).background(C.surface).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = C.muted, fontSize = 14.sp)
        DaysButton(days, onDays)
        Spacer(Modifier.weight(1f))
        if (enabled) TextButton(onClick = onAction) { Text(action, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
}

private val DAYS = listOf(0, 7, 30, 90)
private fun daysWords(n: Int) = if (n == 0) "Never" else "$n days"

/** Each tap goes to the next choice. */
@Composable
private fun DaysButton(days: Int, onDays: (Int) -> Unit) {
    TextButton(onClick = { onDays(DAYS.firstOrNull { it > days } ?: 0) }) {
        Text(daysWords(days), color = C.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DaysRow(title: String, days: Int, onDays: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (n in (DAYS + days).distinct()) FilterChipFlat(daysWords(n), selected = n == days, onClick = { onDays(n) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeAway(model: AppModel, d: Draft, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) model.trashDrafts(listOf(d.id))
            it == SwipeToDismissBoxValue.EndToStart
        },
        positionalThreshold = { it * 0.42f },
    )
    LaunchedEffect(model.trashFailed) { if (state.currentValue != SwipeToDismissBoxValue.Settled) state.reset() }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(Modifier.fillMaxSize().clip(CardRadius).background(C.dangerSoft).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Move to trash", tint = C.danger)
            }
        },
    ) { Box(Modifier.background(C.bg)) { content() } }
}

@Composable
private fun PostRow(model: AppModel, d: Draft, tab: PostTab, onDelete: () -> Unit = {}) {
    val quiet = tab != PostTab.TO_POST
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .clickable(enabled = tab != PostTab.TRASH) { model.openDraft(d.id) }
            .padding(start = if (tab == PostTab.TRASH) 10.dp else 4.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab != PostTab.TRASH) Tick(done = d.isDone) { model.completeDraft(d, it) }
        MediaStill(model, d.media, Modifier.width(118.dp), dim = quiet)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppMark(model, d.app, 20.dp)
                Text(
                    d.app?.name ?: "No app",
                    color = if (d.app == null) C.muted else C.text,
                    fontFamily = Head,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                When(d, tab, model.serverToday)
            }
            Text(
                d.text.replace(Regex("\\s+"), " ").ifBlank { "Nothing written yet." },
                color = if (quiet) C.muted else C.text.copy(alpha = 0.8f),
                fontSize = 14.sp,
                lineHeight = 19.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (tab == PostTab.TRASH) {
            IconButton(onClick = { model.restoreDrafts(listOf(d.id)) }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Restore", tint = C.text, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete for good", tint = C.muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun When(d: Draft, tab: PostTab, today: String) {
    val (words, color) = when {
        tab == PostTab.TRASH -> return
        tab == PostTab.COMPLETED -> (d.postedAt?.let { plannedWords(it.take(10), today).first } ?: return) to C.muted
        d.plannedFor != null -> plannedWords(d.plannedFor, today).let { (w, n) -> w to (if (n < 0) C.danger else if (n == 0) C.accent else C.muted) }
        d.status == "ready" -> "Ready" to C.good
        d.status == "skipped" -> "Skipped" to C.muted
        else -> return
    }
    Text(words, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** The round box that completes a post. It answers at once; the row leaves when the server has said yes. */
@Composable
fun Tick(done: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember(done) { mutableStateOf(done) }
    val fill by animateColorAsState(if (on) C.accent else Color.Transparent, label = "tick")
    val grow by animateFloatAsState(if (on) 1f else 0.4f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "check")
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, interactionSource = remember { MutableInteractionSource() }, indication = null) {
                on = !on
                onChange(on)
            }
            .semantics { contentDescription = if (on) "Not completed after all" else "Mark as completed" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(27.dp).clip(CircleShape).background(fill).border(2.dp, if (on) C.accent else C.faint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = C.accentInk, modifier = Modifier.size(19.dp).scale(grow))
        }
    }
}

/** The app's icon, or its first letter. */
@Composable
fun AppMark(model: AppModel, app: PostApp?, size: Dp, dim: Boolean = false) {
    val shape = RoundedCornerShape(percent = 24)
    val alpha = if (dim) 0.38f else 1f
    if (app?.icon != null) {
        HookImage(model, app.icon, null, Modifier.size(size).clip(shape).then(if (dim) Modifier.alpha(alpha) else Modifier))
        return
    }
    val name = app?.name.orEmpty()
    val hue = name.fold(7) { n, c -> (n * 31 + c.code) % 360 }
    Box(
        Modifier.size(size).clip(shape).background(if (name.isEmpty()) C.raised else Color.hsl(hue.toFloat(), 0.42f, 0.34f, alpha)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase().ifEmpty { "·" }, color = if (name.isEmpty()) C.muted else Color.White, fontFamily = Head, fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.52f).sp)
    }
}

/** What is attached to a post, as one picture: a still with the film's length, or up to four pictures. */
@Composable
fun MediaStill(model: AppModel, media: List<Media>, modifier: Modifier = Modifier, corner: Dp = 9.dp, dim: Boolean = false) {
    val shown = media.filter { it.thumb != null }.take(4)
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(corner)).background(C.surface), contentAlignment = Alignment.Center) {
        if (shown.isEmpty()) {
            Text("Aa", color = C.faint, fontFamily = Head, fontSize = 22.sp)
            return@Box
        }
        Row(Modifier.fillMaxSize().then(if (dim) Modifier.alpha(0.72f) else Modifier), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (column in shown.chunked(if (shown.size == 4) 2 else 1).let { if (shown.size == 3) listOf(shown.take(1), shown.drop(1)) else it }) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (m in column) HookImage(model, m.thumb, m.name, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        val film = shown.firstOrNull { it.isVideo }
        val words = film?.let { it.duration?.let(::filmLength) ?: "Film" } ?: if (shown.size > 1) "${shown.size}" else null
        if (words != null) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xD10A0A09)).padding(horizontal = 5.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (film != null) Icon(Icons.Filled.PlayArrow, contentDescription = "Film", tint = C.accent, modifier = Modifier.size(12.dp))
                Text(words, color = Color.White, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun AppPickRow(model: AppModel, app: PostApp?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CardRadius).background(C.surface).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        AppMark(model, app, 30.dp)
        Text(app?.name ?: "Which app is this about?", color = if (app == null) C.muted else C.text, fontFamily = Head, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text("Change", color = C.muted, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerSheet(model: AppModel, current: PostApp?, onPick: (PostApp?) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val word = q.trim()
    val found = model.apps.filter { it.name.contains(word, ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = C.surface) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Which app is this about?", color = C.text, fontFamily = Head, fontSize = 20.sp)
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("Find or add an app", color = C.muted) },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.heightIn(max = 420.dp)) {
                items(found, key = { it.id }) { a ->
                    Row(
                        Modifier.clip(ChipRadius).clickable { onPick(a) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppMark(model, a, 30.dp)
                        Text(a.name, color = if (a.id == current?.id) C.accent else C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (word.isNotEmpty() && model.apps.none { it.name.equals(word, ignoreCase = true) }) {
                TextButton(onClick = {
                    val api = model.api() ?: return@TextButton
                    scope.launch {
                        try {
                            onPick(api.addApp(word))
                        } catch (e: ApiException) {
                            model.say(model.onApiError(e))
                        }
                    }
                }) { Text("Add “$word”", color = C.accent, fontWeight = FontWeight.SemiBold) }
            } else if (current != null) {
                TextButton(onClick = { onPick(null) }) { Text("No app", color = C.muted) }
            }
        }
    }
}
