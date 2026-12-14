package com.openvibes.hookmill.ui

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.ApiException
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.Asset
import com.openvibes.hookmill.MediaStoreHelper
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.formatSize
import com.openvibes.hookmill.validateDraftAttachmentKinds
import kotlinx.coroutines.launch

@Composable
fun AssetsScreen(model: AppModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            model.uploadAssetsFromUris(uris)
        }
    }

    val all = model.assets
    val filtered = remember(all, model.assetsKindFilter) {
        if (model.assetsKindFilter.isEmpty()) all
        else all.filter { it.kind == model.assetsKindFilter }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            RootTopBar(
                title = "Assets",
                model = model,
                extraActions = {
                    Button(
                        onClick = { picker.launch("*/*") },
                        enabled = !model.uploadingAsset,
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (model.uploadingAsset) {
                            CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Uploading…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Upload", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
            )
        },
        bottomBar = {
            BottomNav(
                active = Screen.Assets,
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
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val kinds = listOf("" to "All", "image" to "Images", "video" to "Videos", "audio" to "Audio", "text" to "Text", "file" to "Files")
                for ((key, label) in kinds) {
                    FilterChipFlat(
                        label = label,
                        selected = model.assetsKindFilter == key,
                        onClick = { model.assetsKindFilter = key },
                    )
                }
            }

            if (model.assetsError != null) {
                ErrorBanner(
                    message = model.assetsError!!,
                    onRetry = { model.refreshAssets(silent = false) },
                )
            }

            if (model.loadingAssets && all.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (filtered.isEmpty()) {
                EmptyState(
                    title = "No assets found",
                    detail = "Upload images or videos from your phone, or run a media order.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { a ->
                        AssetGridTile(model = model, asset = a, onClick = { model.openAsset(a.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AssetGridTile(
    model: AppModel,
    asset: Asset,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(C.raised),
            contentAlignment = Alignment.Center,
        ) {
            if (!asset.thumb.isNullOrBlank() || asset.isImage) {
                HookImage(
                    model = model,
                    urlOrPath = asset.thumb ?: asset.url,
                    contentDescription = asset.name,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    asset.kind.uppercase(),
                    color = C.muted,
                    fontFamily = Mono,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (asset.isVideo) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CardRadius)
                        .background(C.bg.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.PlayCircleOutline, contentDescription = "Video", tint = C.accent, modifier = Modifier.size(22.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                asset.name,
                color = C.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                add(asset.kind)
                if (asset.width != null && asset.height != null) add("${asset.width}×${asset.height}")
                else if (asset.duration != null) add("${asset.duration.toInt()}s")
                else add(formatSize(asset.size))
            }.joinToString(" · ")
            Text(meta, color = C.muted, fontFamily = Mono, fontSize = 10.5.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetViewerScreen(
    model: AppModel,
    assetId: Long,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val asset = model.assetDetails[assetId] ?: model.assets.firstOrNull { it.id == assetId }

    var downloading by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var textContent by remember(assetId) { mutableStateOf<String?>(null) }

    LaunchedEffect(asset?.id, asset?.kind) {
        if (asset != null && asset.isText && textContent == null) {
            val api = model.api() ?: return@LaunchedEffect
            try {
                textContent = api.downloadBytes(asset.url, maxBytes = 2L shl 20).toString(Charsets.UTF_8)
            } catch (_: Exception) {
                textContent = "Couldn't preview text file."
            }
        }
    }

    if (showAttachSheet && asset != null) {
        AttachAssetToDraftSheet(
            model = model,
            asset = asset,
            onDismiss = { showAttachSheet = false },
        )
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = asset?.name ?: "Asset #$assetId",
                subtitle = asset?.let { a ->
                    buildList {
                        add(a.kind)
                        if (a.width != null && a.height != null) add("${a.width}×${a.height}")
                        add(formatSize(a.size))
                    }.joinToString(" · ")
                } ?: "",
                onBack = { model.back() },
            )
        },
        bottomBar = {
            if (asset != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(C.surface)
                        .navigationBarsPadding(),
                ) {
                    HorizontalDivider(color = C.line)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (downloading) return@OutlinedButton
                                val api = model.api() ?: return@OutlinedButton
                                downloading = true
                                scope.launch {
                                    try {
                                        val msg = MediaStoreHelper.saveAssetToMediaStore(context, api, asset)
                                        model.say(msg)
                                    } catch (e: ApiException) {
                                        model.say(model.onApiError(e))
                                    } finally {
                                        downloading = false
                                    }
                                }
                            },
                            enabled = !downloading,
                            shape = CardRadius,
                            border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            if (downloading) {
                                CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Outlined.Download, contentDescription = null, tint = C.text, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save to phone", color = C.text, fontSize = 13.5.sp)
                            }
                        }

                        if (asset.canAttachToDraft) {
                            Button(
                                onClick = {
                                    if (model.drafts.isEmpty()) model.refreshDrafts(silent = true)
                                    showAttachSheet = true
                                },
                                shape = CardRadius,
                                colors = primaryButtonColors(),
                                modifier = Modifier.weight(1.2f).height(44.dp),
                            ) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Attach to draft", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(C.bg),
            contentAlignment = Alignment.Center,
        ) {
            when {
                asset == null -> CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
                asset.isImage -> PinchZoomImage(
                    model = model,
                    urlOrPath = asset.url.ifBlank { asset.thumb.orEmpty() },
                    contentDescription = asset.name,
                )
                asset.isVideo || asset.isAudio -> VideoPlayerBox(
                    model = model,
                    urlOrPath = asset.url,
                    autoPlay = true,
                    modifier = Modifier.fillMaxSize(),
                )
                asset.isText -> Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                        .clip(CardRadius)
                        .background(C.surface)
                        .border(1.dp, C.line, CardRadius)
                        .padding(14.dp)
                ) {
                    SelectionContainer {
                        Text(
                            textContent ?: "Loading…",
                            color = C.text,
                            fontFamily = Mono,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
                else -> EmptyState(
                    title = asset.name,
                    detail = "${asset.mime} · ${formatSize(asset.size)}",
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachAssetToDraftSheet(
    model: AppModel,
    asset: Asset,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editableDrafts = remember(model.drafts) {
        model.drafts.filter { it.status == "draft" || it.status == "ready" }
    }
    val assetsById = remember(model.assets) { model.assets.associateBy { it.id } }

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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Attach to draft", color = C.text, fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold)

            Button(
                onClick = {
                    val api = model.api() ?: return@Button
                    scope.launch {
                        try {
                            val created = api.createDraft(assetIds = listOf(asset.id))
                            model.upsertDraft(created)
                            onDismiss()
                            model.openDraft(created.id)
                        } catch (e: ApiException) {
                            model.say(model.onApiError(e))
                        }
                    }
                },
                shape = CardRadius,
                colors = primaryButtonColors(),
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) {
                Text("+ Start new draft with this ${asset.kind}", fontWeight = FontWeight.SemiBold)
            }

            if (editableDrafts.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Kicker("Existing drafts")
                for (d in editableDrafts) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(CardRadius)
                            .background(C.bg)
                            .border(1.dp, C.line, CardRadius)
                            .clickable {
                                if (asset.id in d.assetIds) {
                                    onDismiss()
                                    model.openDraft(d.id)
                                    return@clickable
                                }
                                val existingKinds = d.assetIds.mapNotNull { assetsById[it]?.kind }
                                val err = validateDraftAttachmentKinds(existingKinds + asset.kind)
                                if (err != null) {
                                    model.say(err)
                                    return@clickable
                                }
                                val api = model.api() ?: return@clickable
                                scope.launch {
                                    try {
                                        val updated = api.patchDraft(
                                            id = d.id,
                                            assetIds = d.assetIds + asset.id,
                                        )
                                        model.upsertDraft(updated)
                                        onDismiss()
                                        model.openDraft(updated.id)
                                    } catch (e: ApiException) {
                                        model.say(model.onApiError(e))
                                    }
                                }
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                d.text.ifBlank { "Untitled draft #${d.id}" },
                                color = C.text,
                                fontSize = 13.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${d.status} · ${d.assetIds.size} attached",
                                color = C.muted,
                                fontFamily = Mono,
                                fontSize = 11.sp,
                            )
                        }
                        Text("Attach", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
