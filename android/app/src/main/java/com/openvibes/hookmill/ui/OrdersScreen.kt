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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.AppModel
import com.openvibes.hookmill.Asset
import com.openvibes.hookmill.NewOrderSeed
import com.openvibes.hookmill.Order
import com.openvibes.hookmill.Screen
import com.openvibes.hookmill.formatSize
import com.openvibes.hookmill.noteTimestamp
import com.openvibes.hookmill.shortTime

@Composable
fun OrdersScreen(model: AppModel) {
    val all = model.orders
    val filtered = remember(all, model.ordersFilter) {
        when (model.ordersFilter) {
            "active" -> all.filter { it.isActive }
            "done" -> all.filter { it.status == "done" }
            "failed" -> all.filter { it.status == "failed" }
            else -> all
        }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            RootTopBar(
                title = "Orders",
                model = model,
                badge = if (model.activeOrdersCount > 0) "${model.activeOrdersCount} live" else "",
                extraActions = {
                    Button(
                        onClick = { model.openNewOrder(NewOrderSeed()) },
                        shape = CardRadius,
                        colors = primaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New order", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        },
        bottomBar = {
            BottomNav(
                active = Screen.Orders,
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
                FilterChipFlat("All (${all.size})", selected = model.ordersFilter == "", onClick = { model.ordersFilter = "" })
                FilterChipFlat("Active (${all.count { it.isActive }})", selected = model.ordersFilter == "active", onClick = { model.ordersFilter = "active" })
                FilterChipFlat("Done (${all.count { it.status == "done" }})", selected = model.ordersFilter == "done", onClick = { model.ordersFilter = "done" })
                FilterChipFlat("Failed (${all.count { it.status == "failed" }})", selected = model.ordersFilter == "failed", onClick = { model.ordersFilter = "failed" })
            }

            if (model.ordersError != null) {
                ErrorBanner(
                    message = model.ordersError!!,
                    onRetry = { model.refreshOrders(silent = false) },
                )
            }

            if (model.loadingOrders && all.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (filtered.isEmpty()) {
                EmptyState(
                    title = "No orders match this filter",
                    detail = "Queue a poster, banner, card, clip, or post brief for your runner.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { o ->
                        OrderRowCard(order = o, onClick = { model.openOrder(o.id) })
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun OrderRowCard(order: Order, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius)
            .clickable(onClick = onClick)
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(color = C.orderStatusColor(order.status), pulsing = order.isActive)
            Spacer(Modifier.width(8.dp))
            Pill(order.kind)
            Spacer(Modifier.width(6.dp))
            Pill(
                order.status,
                color = C.orderStatusColor(order.status),
                bg = C.orderStatusSoft(order.status),
                border = C.line2,
            )
            Spacer(Modifier.weight(1f))
            Text(shortTime(order.createdAt), color = C.faint, fontFamily = Mono, fontSize = 11.sp)
        }

        Text(
            order.title,
            color = C.text,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        val detailLine = when {
            order.status == "failed" && order.error.isNotBlank() -> order.error.lines().first()
            order.isActive && order.notes.isNotEmpty() -> order.notes.last().text
            order.summary.isNotBlank() -> order.summary
            else -> order.brief
        }
        if (detailLine.isNotBlank()) {
            Text(
                detailLine,
                color = if (order.status == "failed") C.danger else C.muted,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                order.runner.ifBlank { "${order.agent} agent" },
                color = C.faint,
                fontFamily = Mono,
                fontSize = 11.sp,
            )
            if (order.outputs.isNotEmpty()) {
                Text(
                    "· ${order.outputs.size} ${if (order.outputs.size == 1) "output" else "outputs"}",
                    color = C.muted,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
fun OrderDetailScreen(
    model: AppModel,
    orderId: Long,
) {
    val order = model.orderDetails[orderId] ?: model.orders.firstOrNull { it.id == orderId }
    val outputs = remember(model.orderAssets[orderId], model.assets, order?.outputs) {
        val loadedForOrder = model.orderAssets[orderId].orEmpty()
        val combined = (loadedForOrder + model.assets.filter { it.orderId == orderId }).distinctBy { it.id }
        if (order != null && order.outputs.isNotEmpty()) {
            val byId = combined.associateBy { it.id }
            order.outputs.mapNotNull { byId[it] }.ifEmpty { combined }
        } else {
            combined
        }
    }

    Scaffold(
        containerColor = C.bg,
        topBar = {
            DetailTopBar(
                title = order?.title ?: "Order #$orderId",
                subtitle = order?.let { "${it.kind} · ${it.status}" } ?: "",
                onBack = { model.back() },
                actions = {
                    if (order != null) {
                        if (order.isActive) {
                            OutlinedButton(
                                onClick = { model.cancelOrder(order.id) },
                                shape = CardRadius,
                                border = androidx.compose.foundation.BorderStroke(1.dp, C.danger.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = C.danger),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Icon(Icons.Outlined.StopCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = { model.rerunOrder(order.id) },
                                shape = CardRadius,
                                colors = primaryButtonColors(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Re-run", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (order == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (model.loadingOrderDetail) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 2.dp)
                } else {
                    EmptyState("Order not found", "It may not exist on this server.")
                }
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
            // Status strip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusDot(color = C.orderStatusColor(order.status), pulsing = order.isActive)
                Pill(
                    order.status,
                    color = C.orderStatusColor(order.status),
                    bg = C.orderStatusSoft(order.status),
                    border = C.line2,
                )
                Pill(order.kind)
                Text(
                    order.runner.ifBlank { "${order.agent} agent" },
                    color = C.muted,
                    fontFamily = Mono,
                    fontSize = 11.5.sp,
                )
            }

            // Brief & Spec card
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardRadius)
                    .background(C.surface)
                    .border(1.dp, C.line, CardRadius)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Kicker("Order brief")
                SelectionContainer {
                    Text(order.brief, color = C.text, fontSize = 14.5.sp, lineHeight = 20.5.sp)
                }
                val specLabel = order.spec.summaryLabel
                if (specLabel.isNotBlank()) {
                    HorizontalDivider(color = C.line)
                    Text(specLabel, color = C.muted, fontFamily = Mono, fontSize = 12.sp)
                }
            }

            // Summary / Error banner
            if (order.summary.isNotBlank()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.goodSoft)
                        .border(1.dp, C.good.copy(alpha = 0.4f), CardRadius)
                        .padding(12.dp),
                ) {
                    Kicker("Summary", color = C.good)
                    Spacer(Modifier.height(4.dp))
                    Text(order.summary, color = C.text, fontSize = 13.5.sp)
                }
            }

            if (order.error.isNotBlank()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.dangerSoft)
                        .border(1.dp, C.danger.copy(alpha = 0.45f), CardRadius)
                        .padding(12.dp),
                ) {
                    Kicker("Runner error", color = C.danger)
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Text(order.error, color = C.danger, fontFamily = Mono, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }
                }
            }

            // Linked draft created/updated by this order
            if (order.draftId != null && order.draftId > 0L) {
                val linkedDraft = model.draftDetails[order.draftId] ?: model.drafts.firstOrNull { it.id == order.draftId }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.surface)
                        .border(1.dp, C.accent.copy(alpha = 0.45f), CardRadius)
                        .clickable { model.openDraft(order.draftId) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.EditNote, contentDescription = null, tint = C.accent, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Draft #${order.draftId}", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            linkedDraft?.text?.ifBlank { "Open attached draft" } ?: "Tap to edit and share on X",
                            color = C.text,
                            fontSize = 13.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("Open ↗", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Outputs section (images -> full screen, videos -> inline Media3 ExoPlayer + full screen)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Kicker("Outputs (${outputs.size})")
                if (outputs.isEmpty()) {
                    EmptyState(
                        title = if (order.isActive) "Deliverables will appear here" else "No output files",
                        detail = if (order.isActive) "Streaming live as the runner uploads files." else "",
                    )
                } else {
                    for (asset in outputs) {
                        OrderOutputCard(
                            model = model,
                            asset = asset,
                            onOpenFullScreen = { model.openAsset(asset.id) },
                        )
                    }
                }
            }

            // Streaming runner notes
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Kicker("Runner notes", modifier = Modifier.weight(1f))
                    Text(
                        "${order.attempts} ${if (order.attempts == 1) "attempt" else "attempts"}",
                        color = C.faint,
                        fontFamily = Mono,
                        fontSize = 11.sp,
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardRadius)
                        .background(C.surface)
                        .border(1.dp, C.line, CardRadius)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (order.notes.isEmpty()) {
                        Text(
                            if (order.isActive) "Waiting for runner notes…" else "No notes recorded.",
                            color = C.muted,
                            fontSize = 13.sp,
                        )
                    } else {
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                for (n in order.notes) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            noteTimestamp(n.at),
                                            color = C.muted,
                                            fontFamily = Mono,
                                            fontSize = 11.5.sp,
                                        )
                                        Text(
                                            n.text,
                                            color = C.text,
                                            fontSize = 13.sp,
                                            lineHeight = 18.5.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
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

@Composable
private fun OrderOutputCard(
    model: AppModel,
    asset: Asset,
    onOpenFullScreen: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardRadius)
            .background(C.surface)
            .border(1.dp, C.line, CardRadius),
    ) {
        if (asset.isVideo) {
            VideoPlayerBox(
                model = model,
                urlOrPath = asset.url,
                autoPlay = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
        } else if (asset.isImage) {
            HookImage(
                model = model,
                urlOrPath = asset.url.ifBlank { asset.thumb },
                contentDescription = asset.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clickable(onClick = onOpenFullScreen),
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenFullScreen)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(asset.name, color = C.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    add(asset.kind)
                    if (asset.width != null && asset.height != null) add("${asset.width}×${asset.height}")
                    add(formatSize(asset.size))
                }.joinToString(" · ")
                Text(meta, color = C.muted, fontFamily = Mono, fontSize = 11.sp)
            }
            IconButton(onClick = onOpenFullScreen) {
                Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen", tint = C.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}
