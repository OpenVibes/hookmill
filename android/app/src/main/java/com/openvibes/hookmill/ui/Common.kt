package com.openvibes.hookmill.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PrecisionManufacturing
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.openvibes.hookmill.ApiException
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.IncomingSharePayload
import com.openvibes.hookmill.NewOrderSeed
import com.openvibes.hookmill.Order
import com.openvibes.hookmill.OrderSpec
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.XCounter
import kotlinx.coroutines.launch

val CardRadius = RoundedCornerShape(14.dp)
val ChipRadius = RoundedCornerShape(10.dp)

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = C.accent,
    unfocusedBorderColor = C.line2,
    focusedContainerColor = C.surface,
    unfocusedContainerColor = C.surface,
    focusedTextColor = C.text,
    unfocusedTextColor = C.text,
    focusedLabelColor = C.accent,
    unfocusedLabelColor = C.muted,
    cursorColor = C.accent,
)

@Composable
fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = C.accentInk,
    checkedTrackColor = C.accent,
    uncheckedThumbColor = C.muted,
    uncheckedTrackColor = C.raised,
    uncheckedBorderColor = C.line2,
)

@Composable
fun primaryButtonColors() = ButtonDefaults.buttonColors(
    containerColor = C.accent,
    contentColor = C.accentInk,
    disabledContainerColor = C.raised,
    disabledContentColor = C.muted,
)

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = C.muted) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        modifier = modifier,
    )
}

@Composable
fun Pill(
    text: String,
    color: Color = C.muted,
    bg: Color = C.raised,
    border: Color = C.line2,
    mono: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        fontFamily = if (mono) Mono else null,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
fun StatusDot(
    color: Color,
    pulsing: Boolean = false,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "orderPulse")
        val a by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dotAlpha",
        )
        a
    } else {
        1f
    }
    Box(
        modifier
            .size(size)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color)
    )
}

/** Live X character counter ring + number (`count / 280`), turning red when over 280. */
@Composable
fun XCounterRing(
    count: Int,
    limit: Int = XCounter.LIMIT,
    modifier: Modifier = Modifier,
) {
    val over = count > limit
    val near = count in (limit - 20)..limit
    val ringColor = when {
        over -> C.danger
        near -> C.accent
        count == 0 -> C.line2
        else -> C.good
    }
    val textColor = if (over) C.danger else C.muted
    val sweep = ((count.toFloat() / limit.toFloat()).coerceIn(0f, 1f)) * 360f

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Canvas(Modifier.size(18.dp)) {
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = C.line2,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            if (sweep > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = stroke,
                )
            }
        }
        Text(
            "$count / $limit",
            color = textColor,
            fontFamily = Mono,
            fontSize = 12.sp,
            fontWeight = if (over) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
fun RootTopBar(
    title: String,
    model: AppModel,
    badge: String = "",
    extraActions: @Composable () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(C.bg).statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = C.text, fontFamily = Head, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
            if (badge.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Pill(badge, color = C.accent, bg = C.accentSoft, border = C.accent.copy(alpha = 0.45f))
            }
            Spacer(Modifier.weight(1f))
            extraActions()
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = C.muted, modifier = Modifier.size(21.dp))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.background(C.raised).border(1.dp, C.line2, RoundedCornerShape(4.dp)),
                ) {
                    DropdownMenuItem(
                        text = { Text("Material", color = C.text, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            model.open(Screen.MaterialScreen())
                            model.refreshMaterial()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Voice", color = C.text, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            model.open(Screen.VoiceScreen)
                            model.refreshVoice()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Sources", color = C.text, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            model.open(Screen.SourcesScreen)
                            model.refreshSources()
                        },
                    )
                    HorizontalDivider(color = C.line)
                    DropdownMenuItem(
                        text = { Text("Settings", color = C.text, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            model.open(Screen.SettingsScreen)
                            model.refreshRunners()
                            model.loadPrefs()
                        },
                    )
                }
            }
        }
        HorizontalDivider(color = C.line)
    }
}

@Composable
fun DetailTopBar(
    title: String,
    subtitle: String = "",
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(C.bg).statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = C.text)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = C.text,
                    fontFamily = Head,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        color = C.muted,
                        fontSize = 11.5.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            actions()
        }
        HorizontalDivider(color = C.line)
    }
}

@Composable
fun BottomNav(
    active: Screen,
    activeOrdersCount: Int,
    onSelect: (Screen) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(C.surface)) {
        HorizontalDivider(color = C.line)
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            NavItem(
                label = "Posts",
                icon = Icons.Outlined.EditNote,
                selected = active is Screen.Drafts,
                onClick = { onSelect(Screen.Drafts) },
                modifier = Modifier.weight(1f),
            )
            NavItem(
                label = "Today",
                icon = Icons.Outlined.WbSunny,
                selected = active is Screen.Today,
                onClick = { onSelect(Screen.Today) },
                modifier = Modifier.weight(1f),
            )
            NavItem(
                label = "Orders",
                icon = Icons.Outlined.PrecisionManufacturing,
                selected = active is Screen.Orders,
                badge = activeOrdersCount,
                onClick = { onSelect(Screen.Orders) },
                modifier = Modifier.weight(1f),
            )
            NavItem(
                label = "Assets",
                icon = Icons.Outlined.Collections,
                selected = active is Screen.Assets,
                onClick = { onSelect(Screen.Assets) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) C.accent else C.muted
    Column(
        modifier
            .clip(ChipRadius)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            if (badge > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(start = 14.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(C.accent)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
fun SegmentedBar(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for ((key, label) in options) {
            val active = key == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(ChipRadius)
                    .background(if (active) C.raised else Color.Transparent)
                    .then(if (active) Modifier.border(1.dp, C.line2, ChipRadius) else Modifier)
                    .clickable { onSelect(key) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (active) C.accent else C.muted,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun FilterChipFlat(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Text(
        label,
        color = if (selected) C.accent else C.muted,
        fontSize = 12.5.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        modifier = modifier
            .clip(ChipRadius)
            .background(if (selected) C.accentSoft else C.surface)
            .border(1.dp, if (selected) C.accent.copy(alpha = 0.55f) else C.line, ChipRadius)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    )
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(CardRadius)
            .background(C.dangerSoft)
            .border(1.dp, C.danger.copy(alpha = 0.4f), CardRadius)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (onRetry != null) {
            TextButton(onClick = onRetry) {
                Text("Retry", color = C.danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun EmptyState(title: String, detail: String = "", modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 20.dp)
            .clip(CardRadius)
            .border(1.dp, C.line, CardRadius)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
        if (detail.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(detail, color = C.muted, fontSize = 13.sp)
        }
    }
}

/** Authenticated Coil image loader resolving Hookmill server-relative URLs automatically. */
@Composable
fun HookImage(
    model: AppModel,
    urlOrPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val api = model.api()
    if (urlOrPath.isNullOrBlank() || api == null) {
        Box(modifier.background(C.raised))
        return
    }
    val context = LocalContext.current
    val resolved = remember(api.base, urlOrPath) { api.resolveUrl(urlOrPath) }
    val req = remember(resolved) {
        ImageRequest.Builder(context)
            .data(resolved)
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = req,
        imageLoader = model.imageLoader(),
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier,
    )
}

/** Full-screen pinch-zoom, pan, and double-tap reset image viewer. */
@Composable
fun PinchZoomImage(
    model: AppModel,
    urlOrPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    var scale by remember(urlOrPath) { mutableFloatStateOf(1f) }
    var offsetX by remember(urlOrPath) { mutableFloatStateOf(0f) }
    var offsetY by remember(urlOrPath) { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(urlOrPath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(urlOrPath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    if (nextScale <= 1.01f) {
                        offsetX = 0f
                        offsetY = 0f
                    } else {
                        offsetX += pan.x
                        offsetY += pan.y
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        HookImage(
            model = model,
            urlOrPath = urlOrPath,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY,
                ),
        )
    }
}

/** Media3 ExoPlayer video/audio player backed by Hookmill's authenticated OkHttpClient. */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerBox(
    model: AppModel,
    urlOrPath: String,
    autoPlay: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val api = model.api() ?: return
    val context = LocalContext.current
    val resolved = remember(api.base, urlOrPath) { api.resolveUrl(urlOrPath) }

    val exoPlayer = remember(resolved) {
        val dsFactory = OkHttpDataSource.Factory(api.authedMediaClient())
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(dsFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(resolved))
                playWhenReady = autoPlay
                prepare()
            }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.parseColor("#0E0E0F"))
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) view.player = exoPlayer
        },
        modifier = modifier,
    )
}

/** Global modal bottom sheet for creating a new media/post order. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewOrderSheet(
    model: AppModel,
    seed: NewOrderSeed,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var kind by remember(seed) { mutableStateOf(if (seed.kind in Order.KINDS) seed.kind else "poster") }
    var agent by remember(seed) { mutableStateOf("any") }
    var title by remember(seed) { mutableStateOf(seed.title) }
    var brief by remember(seed) { mutableStateOf(seed.brief) }
    var sizePreset by remember(seed) { mutableStateOf(seed.size) }
    var customWidth by remember(seed) { mutableStateOf("1600") }
    var customHeight by remember(seed) { mutableStateOf("900") }
    var seconds by remember(seed) { mutableStateOf("") }
    var style by remember(seed) { mutableStateOf("") }
    val selectedMaterial = remember(seed) { mutableStateListOf<Long>().apply { addAll(seed.materialIds) } }
    var showMaterialPicker by remember { mutableStateOf(seed.materialIds.isNotEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (model.allMaterial.isEmpty()) model.refreshMaterial(silent = true)
    }

    val sizeOptions = listOf(
        "x-post" to "X post · 1600×900",
        "x-header" to "X header · 1500×500",
        "square" to "Square · 1080×1080",
        "vertical" to "Vertical · 1080×1920",
        "custom" to "Custom",
    )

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("New order", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (seed.draftId != null) {
                    Pill("For draft #${seed.draftId}", color = C.accent, bg = C.accentSoft, border = C.accent.copy(alpha = 0.45f))
                }
            }

            Kicker("Kind")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (k in Order.KINDS) {
                    FilterChipFlat(label = k, selected = kind == k, onClick = { kind = k })
                }
            }

            Kicker("Agent")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in Order.AGENTS) {
                    FilterChipFlat(label = a, selected = agent == a, onClick = { agent = a })
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it; error = null },
                label = { Text("Title") },
                placeholder = { Text("Launch day card", color = C.faint) },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = brief,
                onValueChange = { brief = it; error = null },
                label = { Text("Brief") },
                placeholder = { Text("Describe the deliverable, layout, and tone…", color = C.faint) },
                minLines = 3,
                maxLines = 7,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )

            Kicker("Size preset")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((key, label) in sizeOptions) {
                    FilterChipFlat(label = label, selected = sizePreset == key, onClick = { sizePreset = key })
                }
            }

            if (sizePreset == "custom") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customWidth,
                        onValueChange = { customWidth = it },
                        label = { Text("Width") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customHeight,
                        onValueChange = { customHeight = it },
                        label = { Text("Height") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (kind == "video" || kind == "clip") {
                OutlinedTextField(
                    value = seconds,
                    onValueChange = { seconds = it },
                    label = { Text("Video duration (seconds)") },
                    placeholder = { Text("15", color = C.faint) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = style,
                onValueChange = { style = it },
                label = { Text("Style notes (optional)") },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )

            // Material picker
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardRadius)
                    .background(C.bg)
                    .border(1.dp, C.line, CardRadius)
                    .padding(12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showMaterialPicker = !showMaterialPicker },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Source material (${selectedMaterial.size} selected)",
                        color = C.text,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(if (showMaterialPicker) "Hide" else "Pick", color = C.accent, fontSize = 12.5.sp)
                }
                if (showMaterialPicker) {
                    Spacer(Modifier.height(8.dp))
                    val available = model.allMaterial.ifEmpty { model.todayBoard?.material.orEmpty() }
                    if (available.isEmpty()) {
                        Text("No material loaded yet.", color = C.muted, fontSize = 12.5.sp)
                    } else {
                        Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                            for (m in available.take(40)) {
                                val checked = m.id in selectedMaterial
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (checked) selectedMaterial.remove(m.id) else selectedMaterial.add(m.id)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            if (it) {
                                                if (m.id !in selectedMaterial) selectedMaterial.add(m.id)
                                            } else {
                                                selectedMaterial.remove(m.id)
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(checkedColor = C.accent, checkmarkColor = C.accentInk),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(m.title, color = C.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${m.day} · ${m.kind}", color = C.muted, fontSize = 11.sp, fontFamily = Mono)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (error != null) {
                Text(error!!, color = C.danger, fontSize = 13.sp)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Text("Cancel", color = C.muted)
                }
                Button(
                    onClick = {
                        if (busy) return@Button
                        if (title.isBlank() || brief.isBlank()) {
                            error = "Give the order a title and a brief."
                            return@Button
                        }
                        val api = model.api() ?: return@Button
                        val w = if (sizePreset == "custom") customWidth.toIntOrNull() else null
                        val h = if (sizePreset == "custom") customHeight.toIntOrNull() else null
                        if (sizePreset == "custom" && (w == null || h == null || w <= 0 || h <= 0)) {
                            error = "Enter positive custom width and height."
                            return@Button
                        }
                        val secVal = if ((kind == "video" || kind == "clip") && seconds.isNotBlank()) {
                            seconds.toDoubleOrNull() ?: run {
                                error = "Enter a valid number of seconds."
                                return@Button
                            }
                        } else null
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                val created = api.createOrder(
                                    kind = kind,
                                    title = title.trim(),
                                    brief = brief.trim(),
                                    materialIds = selectedMaterial.toList(),
                                    spec = OrderSpec(
                                        size = sizePreset,
                                        width = w,
                                        height = h,
                                        seconds = secVal,
                                        style = style.trim().ifEmpty { null },
                                    ),
                                    agent = agent,
                                    draftId = seed.draftId,
                                )
                                model.upsertOrder(created)
                                onDismiss()
                                model.say("Order queued")
                                model.openOrder(created.id)
                            } catch (e: ApiException) {
                                error = model.onApiError(e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    shape = CardRadius,
                    colors = primaryButtonColors(),
                    modifier = Modifier.weight(1.4f).height(46.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Text("Queue order", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** Confirm sheet when Hookmill receives text, images, or videos from the Android system share sheet. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomingShareSheet(
    model: AppModel,
    payload: IncomingSharePayload,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(payload) { mutableStateOf(payload.title) }
    var day by remember(payload) { mutableStateOf(payload.day) }
    var text by remember(payload) { mutableStateOf(payload.text) }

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
            Text(
                if (payload.uris.isEmpty()) "Save shared note to Material" else "Upload shared media to Material",
                color = C.text,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (payload.uris.isNotEmpty()) {
                Pill(
                    if (payload.uris.size == 1) "1 media file attached" else "${payload.uris.size} media files attached",
                    color = C.accent,
                    bg = C.accentSoft,
                    border = C.accent.copy(alpha = 0.45f),
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = day,
                onValueChange = { day = it },
                label = { Text("Day (YYYY-MM-DD)") },
                singleLine = true,
                colors = fieldColors(),
                shape = CardRadius,
                modifier = Modifier.fillMaxWidth(),
            )
            if (payload.uris.isEmpty() || text.isNotBlank()) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Note text") },
                    minLines = 3,
                    maxLines = 6,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CardRadius,
                    border = androidx.compose.foundation.BorderStroke(1.dp, C.line2),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Text("Cancel", color = C.muted)
                }
                Button(
                    onClick = { model.submitIncomingShare(title, text, day, payload.uris) },
                    enabled = !model.savingIncomingShare,
                    shape = CardRadius,
                    colors = primaryButtonColors(),
                    modifier = Modifier.weight(1.4f).height(46.dp),
                ) {
                    if (model.savingIncomingShare) {
                        CircularProgressIndicator(color = C.accentInk, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Text(if (payload.uris.isEmpty()) "Save note" else "Upload material", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun AddNoteDialog(
    initialDay: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    model: AppModel,
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var day by remember { mutableStateOf(initialDay) }
    var project by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.surface,
        titleContentColor = C.text,
        textContentColor = C.text,
        title = { Text("Add material note", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("Title") },
                    singleLine = true,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("What happened?") },
                    minLines = 3,
                    maxLines = 6,
                    colors = fieldColors(),
                    shape = CardRadius,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = day,
                        onValueChange = { day = it },
                        label = { Text("Day") },
                        singleLine = true,
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = project,
                        onValueChange = { project = it },
                        label = { Text("Project") },
                        singleLine = true,
                        colors = fieldColors(),
                        shape = CardRadius,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (error != null) {
                    Text(error!!, color = C.danger, fontSize = 12.5.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (busy) return@Button
                    if (title.isBlank()) {
                        error = "A title is required."
                        return@Button
                    }
                    val api = model.api() ?: return@Button
                    busy = true
                    scope.launch {
                        try {
                            api.addMaterial(
                                title = title.trim(),
                                text = text.trim(),
                                day = day.trim().ifEmpty { null },
                                project = project.trim().ifEmpty { null },
                            )
                            model.say("Note added")
                            onSaved()
                            onDismiss()
                        } catch (e: ApiException) {
                            error = model.onApiError(e)
                        } finally {
                            busy = false
                        }
                    }
                },
                colors = primaryButtonColors(),
                shape = CardRadius,
            ) {
                Text("Save note", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = C.muted)
            }
        },
    )
}

fun openWeb(context: Context, url: String) {
    val clean = url.trim()
    if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}
