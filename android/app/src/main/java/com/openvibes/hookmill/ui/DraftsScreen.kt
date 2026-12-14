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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.ApiException
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.Asset
import com.openvibes.hookmill.Draft
import com.openvibes.hookmill.NewOrderSeed
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.ShareHelper
import com.openvibes.hookmill.XCounter
import com.openvibes.hookmill.buildShareSpec
import com.openvibes.hookmill.shortTime
import com.openvibes.hookmill.validateDraftAttachmentKinds
import kotlinx.coroutines.launch

@Composable
fun DraftsScreen(model: AppModel) {
    val all = model.drafts
    val draftCount = remember(all) { all.count { it.status == "draft" } }
    val readyCount = remember(all) { all.count { it.status == "ready" } }
    val postedCount = remember(all) { all.count { it.status == "posted" } }
    val skippedCount = remember(all) { all.count { it.status == "skipped" } }

    val filtered = remember(all, model.draftsTab) {
        all.filter { it.status == model.draftsTab }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            RootTopBar(
                title = "Drafts",
                model = model,
                extraActions = {
                    Button(
                        onClick = { model.openDraft(0L) },
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New draft", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        },
        bottomBar = {
            BottomNav(
                active = Screen.Drafts,
                activeOrdersCount = model.activeOrdersCount,
                onSelect = { model.switchTab(it) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SegmentedBar(
                    options = listOf(
                        "draft" to "Draft ($draftCount)",
                        "ready" to "Ready ($readyCount)",
                        "posted" to "Posted ($postedCount)",
                    ),
                    selected = if (model.draftsTab == "skipped") "" else model.draftsTab,
                    onSelect = { model.draftsTab = it },
                )
                if (skippedCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    FilterChipFlat(
                        label = "Skipped ($skippedCount)",
                        selected = model.draftsTab == "skipped",
                        onClick = { model.draftsTab = if (model.draftsTab == "skipped") "draft" else "skipped" },
                    )
                }
            }

            if (model.draftsError != null) {
                ErrorBanner(
                    message = model.draftsError!!,
                    onRetry = { model.refreshDrafts(silent = false) },
                )
            }

            if (model.loadingDrafts && all.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (filtered.isEmpty()) {
                EmptyState(
                    title = "No ${model.draftsTab} posts",
                    detail = if (model.draftsTab == "draft") "Keep an idea from Today or start a blank draft." else "",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { d ->
                        DraftListCard(model = model, draft = d, onClick = { model.openDraft(d.id) })
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun DraftListCard(
    model: AppModel,
    draft: Draft,
    onClick: () -> Unit,
) {
    val assetsById = remember(model.assets) { model.assets.associateBy { it.id } }
    val thumbs = remember(draft.assetIds, assetsById) {
        draft.assetIds.mapNotNull { assetsById[it] }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onClick)
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Pill(
                draft.status,
                color = C.draftStatusColor(draft.status),
                bg = C.draftStatusSoft(draft.status),
                border = C.line2,
            )
            if (draft.isThread) {
                Spacer(Modifier.width(6.dp))
                Pill("${draft.effectiveParts.size} parts")
            }
            if (draft.assetIds.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Pill("${draft.assetIds.size} media")
            }
            Spacer(Modifier.weight(1f))
            val firstCount = draft.chars.firstOrNull() ?: XCounter.count(draft.text)
            Text(
                if (draft.isThread) "${draft.chars.maxOrNull() ?: firstCount} max" else "$firstCount / 280",
                color = if (draft.anyOver) C.danger else C.muted,
                fontFamily = Mono,
                fontSize = 11.5.sp,
            )
        }

        Text(
            draft.text.ifBlank { "Untitled draft" },
            color = C.text,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )

        if (thumbs.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in thumbs.take(4)) {
                    HookImage(
                        model = model,
                        urlOrPath = a.thumb ?: a.url,
                        contentDescription = a.name,
                        modifier = Modifier
                            .size(width = 56.dp, height = 40.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, C.line2, RoundedCornerShape(4.dp)),
                    )
                }
            }
        }

        val footerMeta = buildList {
            draft.plannedFor?.let { add("Planned $it") }
            draft.postedAt?.let { add("Posted ${shortTime(it)}") }
            if (isEmpty() && draft.createdAt.isNotBlank()) add(shortTime(draft.createdAt))
        }.joinToString(" · ")
        if (footerMeta.isNotEmpty()) {
            Text(footerMeta, color = C.faint, fontFamily = Mono, fontSize = 11.sp)
        }
    }
}

private sealed class PostSheetState {
    data class ThreadNextParts(
        val draftId: Long,
        val remainingParts: List<String>,
        val copiedIndex: Int = 0,
    ) : PostSheetState()

    data class AskPosted(
        val draftId: Long,
        val initialUrl: String = "",
    ) : PostSheetState()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftEditorScreen(
    model: AppModel,
    initialDraftId: Long,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentDraftId by remember(initialDraftId) { mutableStateOf(initialDraftId) }
    val loaded = if (currentDraftId > 0L) model.draftDetails[currentDraftId] else null

    // Local editable state initialized once when `loaded` arrives (or immediately for a new draft),
    // and re-synced whenever revision count / restore updates the server draft.
    var syncedKey by remember(initialDraftId) { mutableStateOf("") }
    val parts = remember(initialDraftId) { mutableStateListOf("") }
    val assetIds = remember(initialDraftId) { mutableStateListOf<Long>() }
    val materialIds = remember(initialDraftId) { mutableStateListOf<Long>() }
    var status by remember(initialDraftId) { mutableStateOf("draft") }
    var plannedFor by remember(initialDraftId) { mutableStateOf("") }
    var notes by remember(initialDraftId) { mutableStateOf("") }
    var postedUrl by remember(initialDraftId) { mutableStateOf("") }

    LaunchedEffect(loaded?.id, loaded?.revisions?.size, loaded?.status, loaded?.assetIds) {
        if (loaded != null) {
            val key = "${loaded.id}|${loaded.revisions.size}|${loaded.text}|${loaded.parts.size}|${loaded.assetIds}|${loaded.status}"
            if (syncedKey.isEmpty()) {
                parts.clear()
                parts.addAll(loaded.effectiveParts)
                assetIds.clear()
                assetIds.addAll(loaded.assetIds)
                materialIds.clear()
                materialIds.addAll(loaded.materialIds)
                status = loaded.status
                plannedFor = loaded.plannedFor.orEmpty()
                notes = loaded.notes
                postedUrl = loaded.postedUrl
                syncedKey = key
            }
        }
    }

    fun applyDraftToForm(d: Draft) {
        currentDraftId = d.id
        parts.clear()
        parts.addAll(d.effectiveParts)
        assetIds.clear()
        assetIds.addAll(d.assetIds)
        materialIds.clear()
        materialIds.addAll(d.materialIds)
        status = d.status
        plannedFor = d.plannedFor.orEmpty()
        notes = d.notes
        postedUrl = d.postedUrl
        syncedKey = "${d.id}|${d.revisions.size}|${d.text}|${d.parts.size}|${d.assetIds}|${d.status}"
    }

    var saving by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var showAssetPicker by remember { mutableStateOf(false) }
    var showRevisions by remember { mutableStateOf(false) }
    var postSheet by remember { mutableStateOf<PostSheetState?>(null) }

    val assetsById = remember(model.assets) { model.assets.associateBy { it.id } }
    val attachedAssets = assetIds.mapNotNull { assetsById[it] }
    val partCounts = parts.map { XCounter.count(it) }
    val anyOver = partCounts.any { it > XCounter.LIMIT }
    val xInstalled = remember { ShareHelper.isXInstalled(context) }

    suspend fun saveDraftInternal(overrideStatus: String? = null, overridePostedUrl: String? = null): Draft? {
        val api = model.api() ?: return null
        val targetStatus = overrideStatus ?: status
        if ((targetStatus == "ready" || targetStatus == "posted") && parts.any { XCounter.isOver(it) }) {
            model.say("Each part must fit within 280 characters.")
            return null
        }
        saving = true
        return try {
            val payloadParts = if (parts.size <= 1) emptyList() else parts.toList()
            val firstText = parts.firstOrNull().orEmpty()
            val saved = if (currentDraftId > 0L) {
                api.patchDraft(
                    id = currentDraftId,
                    text = firstText,
                    parts = payloadParts,
                    assetIds = assetIds.toList(),
                    materialIds = materialIds.toList(),
                    status = targetStatus,
                    plannedFor = plannedFor.trim(),
                    clearPlannedFor = plannedFor.isBlank(),
                    postedUrl = overridePostedUrl ?: postedUrl.trim(),
                    notes = notes,
                )
            } else {
                api.createDraft(
                    text = firstText,
                    parts = payloadParts,
                    assetIds = assetIds.toList(),
                    materialIds = materialIds.toList(),
                    status = targetStatus,
                    plannedFor = plannedFor.trim().ifEmpty { null },
                    notes = notes,
                )
            }
            model.upsertDraft(saved)
            applyDraftToForm(saved)
            saved
        } catch (e: ApiException) {
            model.say(model.onApiError(e))
            null
        } finally {
            saving = false
        }
    }

    fun startShare(preferX: Boolean) {
        if (sharing) return
        if (parts.any { it.isBlank() }) {
            model.say("Give each part at least 1 character before sharing.")
            return
        }
        if (anyOver) {
            model.say("Trim parts over 280 characters before sharing.")
            return
        }
        val limitErr = validateDraftAttachmentKinds(attachedAssets.map { it.kind })
        if (limitErr != null) {
            model.say(limitErr)
            return
        }
        val api = model.api() ?: return
        sharing = true
        scope.launch {
            try {
                val saved = saveDraftInternal() ?: return@launch
                val spec = ShareHelper.prepareShareSpec(
                    context = context,
                    api = api,
                    parts = parts.toList(),
                    assets = attachedAssets,
                    preferX = preferX,
                )
                if (spec.isThread) {
                    val secondPart = spec.remainingThreadParts.first()
                    ShareHelper.copyToClipboard(context, "Hookmill part 2", secondPart)
                    postSheet = PostSheetState.ThreadNextParts(
                        draftId = saved.id,
                        remainingParts = spec.remainingThreadParts,
                        copiedIndex = 0,
                    )
                } else {
                    postSheet = PostSheetState.AskPosted(
                        draftId = saved.id,
                        initialUrl = saved.postedUrl,
                    )
                }
                ShareHelper.launchShare(context, spec)
            } catch (e: Exception) {
                model.say(e.message ?: "Couldn't prepare media for sharing")
            } finally {
                sharing = false
            }
        }
    }

    if (showAssetPicker) {
        AssetPickerSheet(
            model = model,
            alreadyAttached = assetIds.toSet(),
            existingKinds = attachedAssets.map { it.kind },
            onAttach = { asset ->
                val check = validateDraftAttachmentKinds(attachedAssets.map { it.kind } + asset.kind)
                if (check != null) {
                    model.say(check)
                } else {
                    assetIds.add(asset.id)
                    showAssetPicker = false
                }
            },
            onDismiss = { showAssetPicker = false },
        )
    }

    postSheet?.let { state ->
        when (state) {
            is PostSheetState.ThreadNextParts -> ThreadNextPartSheet(
                remainingParts = state.remainingParts,
                initialCopiedIndex = state.copiedIndex,
                onCopyPart = { idx, text ->
                    ShareHelper.copyToClipboard(context, "Hookmill part ${idx + 2}", text)
                    model.say("Copied part ${idx + 2}")
                },
                onSharePart = { text ->
                    val partSpec = buildShareSpec<android.net.Uri>(
                        parts = listOf(text),
                        attachments = emptyList(),
                        xInstalled = ShareHelper.isXInstalled(context),
                        preferX = true,
                    )
                    ShareHelper.launchShare(context, partSpec)
                },
                onDoneToPosted = {
                    postSheet = PostSheetState.AskPosted(draftId = state.draftId, initialUrl = postedUrl)
                },
                onDismiss = { postSheet = null },
            )
            is PostSheetState.AskPosted -> PostedConfirmSheet(
                initialUrl = state.initialUrl,
                busy = saving,
                onMarkPosted = { urlInput ->
                    scope.launch {
                        val updated = saveDraftInternal(
                            overrideStatus = "posted",
                            overridePostedUrl = urlInput.trim(),
                        )
                        if (updated != null) {
                            postSheet = null
                            model.say("Marked as posted")
                        }
                    }
                },
                onDismiss = { postSheet = null },
            )
        }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = if (currentDraftId == 0L) "New draft" else "Edit draft",
                subtitle = if (parts.size > 1) "${parts.size}-part thread" else status,
                onBack = { model.back() },
                actions = {
                    TextButton(
                        onClick = {
                            scope.launch {
                                if (saveDraftInternal() != null) model.say("Draft saved")
                            }
                        },
                        enabled = !saving,
                    ) {
                        Text("Save", color = C.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                },
            )
        },
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(C.surface)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                HorizontalDivider(color = C.line)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            ShareHelper.copyToClipboard(context, "Hookmill draft", parts.joinToString("\n\n"))
                            model.say("Copied text")
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CardRadius)
                            .background(C.raised)
                            .border(1.dp, C.line2, CardRadius),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy text", tint = C.text, modifier = Modifier.size(18.dp))
                    }
                    if (xInstalled) {
                        IconButton(
                            onClick = { startShare(preferX = false) },
                            enabled = !sharing,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CardRadius)
                                .background(C.raised)
                                .border(1.dp, C.line2, CardRadius),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = "Share to other app", tint = C.text, modifier = Modifier.size(18.dp))
                        }
                    }
                    Button(
                        onClick = { startShare(preferX = true) },
                        enabled = !sharing,
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        if (sharing) {
                            CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Preparing media…", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        } else {
                            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                if (parts.size > 1) "Share thread to X" else "Share to X",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (currentDraftId > 0L && loaded == null && model.loadingDraftDetail) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
            }
            return@Scaffold
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Thread parts editor cards
            parts.forEachIndexed { index, partText ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.surface)
                        .border(1.dp, if (partCounts[index] > XCounter.LIMIT) C.danger.copy(alpha = 0.65f) else C.line, CardRadius)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (parts.size > 1) "PART ${index + 1} OF ${parts.size}" else "POST TEXT",
                            color = C.muted,
                            fontFamily = Mono,
                            fontSize = 11.sp,
                            letterSpacing = 0.7.sp,
                            modifier = Modifier.weight(1f),
                        )
                        XCounterRing(count = partCounts[index])
                    }

                    OutlinedTextField(
                        value = partText,
                        onValueChange = { parts[index] = it },
                        placeholder = { Text("What did you make?", color = C.faint) },
                        minLines = 4,
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (parts.size > 1) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val tmp = parts[index - 1]
                                        parts[index - 1] = parts[index]
                                        parts[index] = tmp
                                    }
                                },
                                enabled = index > 0,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move part up", tint = if (index > 0) C.text else C.faint, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = {
                                    if (index < parts.lastIndex) {
                                        val tmp = parts[index + 1]
                                        parts[index + 1] = parts[index]
                                        parts[index] = tmp
                                    }
                                },
                                enabled = index < parts.lastIndex,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move part down", tint = if (index < parts.lastIndex) C.text else C.faint, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { parts.removeAt(index) }) {
                                Text("Remove part", color = C.danger, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { parts.add("") },
                shape = CardRadius,
                border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = C.text),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add thread part", fontSize = 13.sp)
            }

            // Attached media section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Attached media", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Up to 4 images or 1 video", color = C.muted, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            if (model.assets.isEmpty()) model.refreshAssets()
                            showAssetPicker = true
                        },
                        shape = CardRadius,
                        border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = C.accent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Attach", fontSize = 12.5.sp)
                    }
                }

                if (attachedAssets.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        attachedAssets.forEachIndexed { idx, a ->
                            Column(
                                Modifier
                                    .width(126.dp)
                                    .clip(CardRadius)
                                    .background(C.surface)
                                    .border(1.dp, C.line2, CardRadius),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(82.dp)
                                        .clickable { model.openAsset(a.id) }
                                ) {
                                    HookImage(
                                        model = model,
                                        urlOrPath = a.thumb ?: a.url,
                                        contentDescription = a.name,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (a.isVideo) {
                                        Pill(
                                            "VIDEO",
                                            color = C.accent,
                                            bg = C.bg.copy(alpha = 0.85f),
                                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                                        )
                                    }
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "←",
                                        color = if (idx > 0) C.text else C.faint,
                                        fontSize = 13.sp,
                                        modifier = Modifier
                                            .clickable(enabled = idx > 0) {
                                                val tmp = assetIds[idx - 1]
                                                assetIds[idx - 1] = assetIds[idx]
                                                assetIds[idx] = tmp
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                    Text(
                                        "×",
                                        color = C.danger,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable { assetIds.removeAt(idx) }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val saved = saveDraftInternal() ?: return@launch
                            model.openNewOrder(
                                NewOrderSeed(
                                    kind = "poster",
                                    title = "Media for ${saved.text.take(45).ifBlank { "draft" }}",
                                    brief = saved.text,
                                    materialIds = saved.materialIds,
                                    draftId = saved.id,
                                )
                            )
                        }
                    },
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = C.text),
                ) {
                    Text("Order media for this", fontSize = 13.sp)
                }
            }

            HorizontalDivider(color = C.line)

            // Status selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Kicker("Status")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (st in listOf("draft", "ready", "posted", "skipped")) {
                        FilterChipFlat(
                            label = st.replaceFirstChar { it.uppercase() },
                            selected = status == st,
                            onClick = { status = st },
                        )
                    }
                }
            }

            // Planned for & Notes
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = plannedFor,
                    onValueChange = { plannedFor = it },
                    label = { Text("Planned for (YYYY-MM-DD)") },
                    placeholder = { Text("2026-12-15", color = C.faint) },
                    singleLine = true,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.weight(1f),
                )
            }

            if (status == "posted" || postedUrl.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = postedUrl,
                        onValueChange = { postedUrl = it },
                        label = { Text("Published post URL") },
                        placeholder = { Text("https://x.com/…/status/…", color = C.faint) },
                        singleLine = true,
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                    if (postedUrl.startsWith("http")) {
                        TextButton(onClick = { openWeb(context, postedUrl) }) {
                            Text("Open ↗", color = C.accent)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes") },
                minLines = 2,
                maxLines = 4,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )

            // Revisions
            val revisions = loaded?.revisions.orEmpty()
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardRadius)
                    .background(C.surface)
                    .border(1.dp, C.line, CardRadius)
                    .padding(12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showRevisions = !showRevisions },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = C.muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Revisions (${revisions.size})", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(if (showRevisions) "Hide" else "Show", color = C.muted, fontSize = 12.5.sp)
                }
                if (showRevisions) {
                    Spacer(Modifier.height(8.dp))
                    if (revisions.isEmpty()) {
                        Text("Previous text is saved automatically when you edit a draft.", color = C.muted, fontSize = 12.5.sp)
                    } else {
                        revisions.mapIndexed { idx, rev -> idx to rev }.reversed().forEach { (idx, rev) ->
                            HorizontalDivider(color = C.line, modifier = Modifier.padding(vertical = 6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        rev.text.ifBlank { "Empty draft" },
                                        color = C.text,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(shortTime(rev.at), color = C.faint, fontFamily = Mono, fontSize = 11.sp)
                                }
                                TextButton(
                                    onClick = {
                                        val api = model.api() ?: return@TextButton
                                        scope.launch {
                                            try {
                                                val restored = api.restoreDraft(currentDraftId, idx)
                                                model.upsertDraft(restored)
                                                applyDraftToForm(restored)
                                                model.say("Revision restored")
                                            } catch (e: ApiException) {
                                                model.say(model.onApiError(e))
                                            }
                                        }
                                    }
                                ) {
                                    Text("Restore", color = C.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssetPickerSheet(
    model: AppModel,
    alreadyAttached: Set<Long>,
    existingKinds: List<String>,
    onAttach: (Asset) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val candidates = remember(model.assets, alreadyAttached) {
        model.assets.filter { it.canAttachToDraft && it.id !in alreadyAttached }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = C.surface,
        contentColor = C.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Attach media", color = C.text, fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold)
            Text("X allows up to 4 images or 1 video per post.", color = C.muted, fontSize = 12.5.sp)

            if (candidates.isEmpty()) {
                EmptyState("No attachable media", "Upload images or videos in Assets, or run an order.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(candidates, key = { it.id }) { a ->
                        val allowed = validateDraftAttachmentKinds(existingKinds + a.kind) == null
                        Column(
                            Modifier
                                .clip(CardRadius)
                                .background(C.bg)
                                .border(1.dp, if (allowed) C.line2 else C.line, CardRadius)
                                .clickable { onAttach(a) },
                        ) {
                            Box(Modifier.fillMaxWidth().height(96.dp)) {
                                HookImage(
                                    model = model,
                                    urlOrPath = a.thumb ?: a.url,
                                    contentDescription = a.name,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (a.isVideo) {
                                    Icon(
                                        Icons.Outlined.PlayCircleOutline,
                                        contentDescription = null,
                                        tint = C.accent,
                                        modifier = Modifier.align(Alignment.Center).size(28.dp),
                                    )
                                }
                            }
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    a.name,
                                    color = if (allowed) C.text else C.muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(a.kind, color = C.muted, fontFamily = Mono, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThreadNextPartSheet(
    remainingParts: List<String>,
    initialCopiedIndex: Int,
    onCopyPart: (index: Int, text: String) -> Unit,
    onSharePart: (text: String) -> Unit,
    onDoneToPosted: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var copiedIdx by remember { mutableIntStateOf(initialCopiedIndex) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = C.surface,
        contentColor = C.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Next thread parts", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Part 1 was sent to X and Part 2 is on your clipboard. Paste each reply in X one by one:",
                color = C.muted,
                fontSize = 13.sp,
                lineHeight = 18.5.sp,
            )

            remainingParts.forEachIndexed { idx, partText ->
                val partNumber = idx + 2
                val isCopied = copiedIdx == idx
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.bg)
                        .border(1.dp, if (isCopied) C.accent.copy(alpha = 0.6f) else C.line, CardRadius)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Kicker("Part $partNumber of ${remainingParts.size + 1}")
                        Spacer(Modifier.weight(1f))
                        if (isCopied) {
                            Pill("Copied", color = C.good, bg = C.goodSoft, border = C.good.copy(alpha = 0.4f))
                        }
                    }
                    Text(partText, color = C.text, fontSize = 14.sp, lineHeight = 20.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                copiedIdx = idx
                                onCopyPart(idx, partText)
                            },
                            shape = CardRadius,
                            border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = C.accent, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy part $partNumber", color = C.text, fontSize = 12.5.sp)
                        }
                        TextButton(onClick = { onSharePart(partText) }) {
                            Text("Share ↗", color = C.muted, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Text("Close", color = C.muted)
                }
                Button(
                    onClick = onDoneToPosted,
                    shape = CardRadius,
                    colors = primaryButtonColors(),
                    modifier = Modifier.weight(1.4f).height(46.dp),
                ) {
                    Text("Done · Posted?", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostedConfirmSheet(
    initialUrl: String,
    busy: Boolean,
    onMarkPosted: (url: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = C.surface,
        contentColor = C.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Posted?", color = C.text, fontSize = 18.5.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Mark this draft as posted once you've published it. Paste the X post link if you have it.",
                color = C.muted,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Published post URL (optional)") },
                placeholder = { Text("https://x.com/…/status/…", color = C.faint) },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, tint = C.muted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Not yet", color = C.muted)
                }
                Button(
                    onClick = { onMarkPosted(url) },
                    enabled = !busy,
                    shape = CardRadius,
                    colors = ButtonDefaults.buttonColors(containerColor = C.good, contentColor = C.accentInk),
                    modifier = Modifier.weight(1.4f).height(46.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(17.dp))
                    } else {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mark posted", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
