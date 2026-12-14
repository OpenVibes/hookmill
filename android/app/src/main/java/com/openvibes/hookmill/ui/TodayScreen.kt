package com.openvibes.hookmill.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.Draft
import com.openvibes.hookmill.Material
import com.openvibes.hookmill.NewOrderSeed
import com.openvibes.hookmill.Order
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.Suggestion
import com.openvibes.hookmill.formatDayLong
import com.openvibes.hookmill.formatDayShort
import com.openvibes.hookmill.shiftDay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(model: AppModel) {
    val board = model.todayBoard
    val day = model.selectedDay
    val isServerToday = day == model.serverToday
    var showAddNote by remember { mutableStateOf(false) }

    val materials = board?.material.orEmpty()
    val lead = remember(materials) { materials.firstOrNull { it.kind == "day" } ?: materials.firstOrNull() }
    val thumbs = remember(materials) { materials.filter { !it.thumb.isNullOrBlank() } }
    val notes = remember(materials, lead) { materials.filter { it.kind == "note" && it.id != lead?.id } }
    val newSuggestions = remember(board) { board?.suggestions?.filter { it.status == "new" }.orEmpty() }
    val materialsById = remember(materials) { materials.associateBy { it.id } }

    if (showAddNote) {
        AddNoteDialog(
            initialDay = day,
            onDismiss = { showAddNote = false },
            onSaved = { model.refreshToday(day = day, silent = true) },
            model = model,
        )
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            RootTopBar(
                title = if (isServerToday) "Today" else "Day journal",
                model = model,
                extraActions = {
                    if (!isServerToday) {
                        TextButton(onClick = { model.selectDayAndReload(model.serverToday) }) {
                            Text("Today", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    DaySwitcher(
                        day = day,
                        onPrev = { model.selectDayAndReload(shiftDay(day, -1)) },
                        onNext = { model.selectDayAndReload(shiftDay(day, 1)) },
                    )
                },
            )
        },
        bottomBar = {
            BottomNav(
                active = Screen.Today,
                activeOrdersCount = model.activeOrdersCount,
                onSelect = { model.switchTab(it) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Kicker(formatDayLong(day))
            }

            if (model.todayError != null) {
                item {
                    ErrorBanner(
                        message = model.todayError!!,
                        modifier = Modifier.padding(0.dp),
                        onRetry = { model.refreshToday(day = day, silent = false) },
                    )
                }
            }

            // Source material header + Add note
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Source material", color = C.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAddNote = true }) {
                        Text("+ Add note", color = C.muted, fontSize = 13.sp)
                    }
                }
            }

            // Day material card
            item {
                if (model.loadingToday && board == null) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                } else if (lead != null) {
                    DayMaterialCard(
                        model = model,
                        lead = lead,
                        thumbs = thumbs,
                        notes = notes,
                        onOpenMaterial = {
                            model.open(Screen.MaterialScreen(initialDay = day))
                            model.refreshMaterial(day = day)
                        },
                    )
                } else {
                    EmptyState(
                        title = "No material for ${formatDayShort(day)} yet",
                        detail = "Add a note, share from another app, or sync your Daytrail source.",
                    )
                }
            }

            // Generate ideas CTA + Suggested posts header
            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Suggested posts", color = C.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (model.generatingIdeas) "Generating ideas from this day's material…"
                            else "${newSuggestions.size} ${if (newSuggestions.size == 1) "idea" else "ideas"}",
                            color = if (model.generatingIdeas) C.accent else C.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Button(
                        onClick = { model.generateIdeas(day = day) },
                        enabled = !model.generatingIdeas,
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (model.generatingIdeas) {
                            CircularProgressIndicator(
                                color = C.accentInk,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Generating…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate ideas", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Suggestion cards (with swipe-to-dismiss!)
            if (newSuggestions.isEmpty() && !model.loadingToday) {
                item {
                    EmptyState(
                        title = if (model.generatingIdeas) "Milling your progress into posts…" else "No new ideas right now",
                        detail = "Tap Generate ideas to suggest posts in your voice.",
                    )
                }
            } else {
                items(newSuggestions, key = { it.id }) { suggestion ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart || value == SwipeToDismissBoxValue.StartToEnd) {
                                model.dismissSuggestion(suggestion)
                                true
                            } else {
                                false
                            }
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissState,
                        backgroundContent = {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(CardRadius)
                                    .background(C.dangerSoft)
                                    .border(1.dp, C.danger.copy(alpha = 0.35f), CardRadius)
                                    .padding(horizontal = 20.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = C.danger, modifier = Modifier.size(18.dp))
                                    Text("Dismiss", color = C.danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        },
                    ) {
                        SuggestionCard(
                            model = model,
                            suggestion = suggestion,
                            materialsById = materialsById,
                            leadTitle = lead?.title ?: day,
                            onKeep = { model.keepSuggestion(suggestion) },
                            onDismiss = { model.dismissSuggestion(suggestion) },
                            onOrderMedia = {
                                val orderKind = if (suggestion.mediaHint in Order.KINDS) suggestion.mediaHint else "poster"
                                val hintTitle = suggestion.mediaHint.ifBlank { "poster" }
                                model.openNewOrder(
                                    NewOrderSeed(
                                        kind = orderKind,
                                        title = "$hintTitle for ${lead?.title ?: day}",
                                        brief = suggestion.text,
                                        materialIds = suggestion.materialIds,
                                    )
                                )
                            },
                        )
                    }
                }
            }

            // Day's drafts & Day's orders summary
            val dayDrafts = board?.drafts.orEmpty()
            if (dayDrafts.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Day's drafts", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { model.switchTab(Screen.Drafts) }) {
                            Text("All drafts ↗", color = C.muted, fontSize = 12.5.sp)
                        }
                    }
                }
                items(dayDrafts, key = { "draft-${it.id}" }) { d ->
                    CompactDraftRow(draft = d, onClick = { model.openDraft(d.id) })
                }
            }

            val dayOrders = board?.orders.orEmpty()
            if (dayOrders.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Day's orders", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { model.switchTab(Screen.Orders) }) {
                            Text("All orders ↗", color = C.muted, fontSize = 12.5.sp)
                        }
                    }
                }
                items(dayOrders, key = { "order-${it.id}" }) { o ->
                    CompactOrderRow(order = o, onClick = { model.openOrder(o.id) })
                }
            }
        }
    }
}

@Composable
private fun DaySwitcher(
    day: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        Modifier
            .clip(ChipRadius)
            .background(C.surface)
            .border(1.dp, C.line, ChipRadius),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous day", tint = C.text, modifier = Modifier.size(18.dp))
        }
        Text(
            formatDayShort(day),
            color = C.text,
            fontFamily = Mono,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.ChevronRight, contentDescription = "Next day", tint = C.text, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun DayMaterialCard(
    model: AppModel,
    lead: Material,
    thumbs: List<Material>,
    notes: List<Material>,
    onOpenMaterial: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onOpenMaterial)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(18.dp).height(2.dp).background(C.accent))
            Kicker(if (lead.kind == "day") "Day digest" else "From your material")
            Spacer(Modifier.weight(1f))
            val project = lead.project.ifBlank { thumbs.firstOrNull()?.project.orEmpty() }
            if (project.isNotBlank()) {
                Pill(project)
            }
        }

        Text(
            lead.title,
            color = C.text,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            lineHeight = 24.sp,
        )

        val story = lead.cleanStory
        if (story.isNotBlank() && story != lead.title) {
            Text(
                story,
                color = C.muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }

        if (thumbs.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (m in thumbs) {
                    Column(
                        Modifier
                            .width(124.dp)
                            .clip(ChipRadius)
                            .background(C.raised)
                            .border(1.dp, C.line2, ChipRadius),
                    ) {
                        HookImage(
                            model = model,
                            urlOrPath = m.thumb,
                            contentDescription = m.title,
                            modifier = Modifier.fillMaxWidth().height(74.dp),
                        )
                        Text(
                            m.title,
                            color = C.muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        if (notes.isNotEmpty()) {
            HorizontalDivider(color = C.line)
            for (n in notes.take(3)) {
                Text(
                    "${n.title}: ${n.text}",
                    color = C.muted,
                    fontSize = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text("View material ↗", color = C.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SuggestionCard(
    model: AppModel,
    suggestion: Suggestion,
    materialsById: Map<Long, Material>,
    leadTitle: String,
    onKeep: () -> Unit,
    onDismiss: () -> Unit,
    onOrderMedia: () -> Unit,
) {
    val linkedThumbs = remember(suggestion.materialIds, materialsById) {
        suggestion.materialIds.mapNotNull { materialsById[it] }.filter { !it.thumb.isNullOrBlank() }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header: angle chip + model
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Pill(
                text = suggestion.angle,
                color = C.accent,
                bg = C.accentSoft,
                border = C.accent.copy(alpha = 0.35f),
            )
            if (suggestion.parts.size > 1) {
                Spacer(Modifier.width(6.dp))
                Pill("${suggestion.parts.size} parts")
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (suggestion.model == "template") "Template" else suggestion.model,
                color = C.muted,
                fontFamily = Mono,
                fontSize = 11.sp,
            )
        }

        // Post text
        if (suggestion.parts.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestion.parts.forEachIndexed { idx, part ->
                    Text(
                        "${idx + 1}. $part",
                        color = C.text,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                    )
                }
            }
        } else {
            Text(
                suggestion.text,
                color = C.text,
                fontSize = 16.sp,
                lineHeight = 22.5.sp,
                letterSpacing = (-0.2).sp,
            )
        }

        // Why rationale
        if (suggestion.why.isNotBlank()) {
            Text(
                suggestion.why,
                color = C.muted,
                fontSize = 13.sp,
                lineHeight = 18.5.sp,
            )
        }

        // Material thumbnails + Media hint + "Order it"
        if (linkedThumbs.isNotEmpty() || suggestion.mediaHint.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(ChipRadius)
                    .background(C.bg)
                    .border(1.dp, C.line, ChipRadius)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (m in linkedThumbs.take(3)) {
                    HookImage(
                        model = model,
                        urlOrPath = m.thumb,
                        contentDescription = m.title,
                        modifier = Modifier
                            .size(width = 36.dp, height = 26.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
                Text(
                    suggestion.mediaHint.ifBlank { "media" },
                    color = C.muted,
                    fontSize = 12.sp,
                    fontFamily = Mono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Order it ↗",
                    color = C.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onOrderMedia)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }

        HorizontalDivider(color = C.line)

        // Keep & Dismiss actions
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onKeep,
                shape = CardRadius,
                colors = primaryButtonColors(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text("+ Keep as draft", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onDismiss,
                shape = CardRadius,
                border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = C.muted),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text("Dismiss", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CompactDraftRow(draft: Draft, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Pill(
            draft.status,
            color = C.draftStatusColor(draft.status),
            bg = C.draftStatusSoft(draft.status),
            border = C.line2,
        )
        Text(
            draft.text.ifBlank { "Untitled draft" },
            color = C.text,
            fontSize = 13.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (draft.isThread) "${draft.effectiveParts.size} parts" else "${draft.chars.firstOrNull() ?: 0}/280",
            color = if (draft.anyOver) C.danger else C.muted,
            fontFamily = Mono,
            fontSize = 11.5.sp,
        )
    }
}

@Composable
private fun CompactOrderRow(order: Order, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusDot(color = C.orderStatusColor(order.status), pulsing = order.isActive)
        Column(Modifier.weight(1f)) {
            Text(order.title, color = C.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(order.kind, color = C.muted, fontSize = 11.sp, fontFamily = Mono)
        }
        Pill(
            order.status,
            color = C.orderStatusColor(order.status),
            bg = C.orderStatusSoft(order.status),
            border = C.line2,
        )
    }
}
