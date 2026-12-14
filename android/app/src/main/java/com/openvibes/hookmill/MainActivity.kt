package com.openvibes.hookmill

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.hookmill.ui.AssetViewerScreen
import com.openvibes.hookmill.ui.AssetsScreen
import com.openvibes.hookmill.ui.C
import com.openvibes.hookmill.ui.CardRadius
import com.openvibes.hookmill.ui.DraftEditorScreen
import com.openvibes.hookmill.ui.DraftsScreen
import com.openvibes.hookmill.ui.HookmillTheme
import com.openvibes.hookmill.ui.IncomingShareSheet
import com.openvibes.hookmill.ui.MaterialScreen
import com.openvibes.hookmill.ui.NewOrderSheet
import com.openvibes.hookmill.ui.OrderDetailScreen
import com.openvibes.hookmill.ui.OrdersScreen
import com.openvibes.hookmill.ui.SettingsScreen
import com.openvibes.hookmill.ui.SignInScreen
import com.openvibes.hookmill.ui.SourcesScreen
import com.openvibes.hookmill.ui.TodayScreen
import com.openvibes.hookmill.ui.VoiceScreen

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private var afterPermission: (() -> Unit)? = null

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        val cb = afterPermission
        afterPermission = null
        cb?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        Notify.channels(this)
        PollWorker.schedule(this)
        LiveService.apply(this)
        if (savedInstanceState == null) handle(intent)

        setContent {
            HookmillTheme {
                BackHandler(enabled = model.stack.size > 1) { model.back() }
                CompositionLocalProvider(LocalContentColor provides C.text) {
                    Box(Modifier.fillMaxSize().background(C.bg)) {
                        AnimatedContent(
                            targetState = model.screen,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "screen",
                        ) { screen ->
                            when (screen) {
                                is Screen.SignIn -> SignInScreen(
                                    model = model,
                                    askNotificationsStep = screen.askNotifications,
                                    requestNotifications = { onDone ->
                                        if (Build.VERSION.SDK_INT >= 33) {
                                            afterPermission = onDone
                                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            onDone()
                                        }
                                    },
                                )
                                is Screen.Today -> TodayScreen(model)
                                is Screen.Drafts -> DraftsScreen(model)
                                is Screen.DraftEditor -> DraftEditorScreen(model, screen.id)
                                is Screen.Orders -> OrdersScreen(model)
                                is Screen.OrderDetail -> OrderDetailScreen(model, screen.id)
                                is Screen.Assets -> AssetsScreen(model)
                                is Screen.AssetViewer -> AssetViewerScreen(model, screen.id)
                                is Screen.MaterialScreen -> MaterialScreen(model, screen.initialDay)
                                is Screen.VoiceScreen -> VoiceScreen(model)
                                is Screen.SourcesScreen -> SourcesScreen(model)
                                is Screen.SettingsScreen -> SettingsScreen(model)
                            }
                        }

                        model.newOrderSeed?.let { seed ->
                            if (model.store.signedIn) {
                                NewOrderSheet(
                                    model = model,
                                    seed = seed,
                                    onDismiss = { model.newOrderSeed = null },
                                )
                            }
                        }

                        model.incomingShare?.let { shared ->
                            if (model.store.signedIn) {
                                IncomingShareSheet(
                                    model = model,
                                    payload = shared,
                                    onDismiss = { model.incomingShare = null },
                                )
                            }
                        }

                        model.toast?.let { toast ->
                            Row(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .imePadding()
                                    .padding(bottom = 78.dp, start = 16.dp, end = 16.dp)
                                    .clip(CardRadius)
                                    .background(C.raised)
                                    .border(1.dp, C.line2, CardRadius)
                                    .padding(start = 14.dp, end = if (toast.action.isEmpty()) 14.dp else 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    toast.text,
                                    color = C.text,
                                    fontSize = 13.5.sp,
                                    modifier = Modifier.weight(1f, fill = false).padding(vertical = 11.dp),
                                )
                                if (toast.action.isNotEmpty()) {
                                    TextButton(onClick = { model.toast = null; toast.run() }) {
                                        Text(toast.action, color = C.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.syncForegroundTracking(resumed = true)
    }

    override fun onPause() {
        model.syncForegroundTracking(resumed = false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return

        // 1. Debug-only test hooks
        if (BuildConfig.DEBUG && hasTestHooks(intent)) {
            model.runTestHook(
                server = intent.getStringExtra("test_server"),
                email = intent.getStringExtra("test_email"),
                password = intent.getStringExtra("test_password"),
                open = intent.getStringExtra("test_open"),
                notifyTarget = intent.getStringExtra("test_notify"),
            )
            return
        }

        // 2. Incoming Android share target (text -> material note, image/video -> upload material)
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            val uris = extractStreamUris(intent)
            if (sharedText.isNotBlank() || uris.isNotEmpty()) {
                val defaultTitle = when {
                    subject.isNotBlank() -> subject.trim()
                    sharedText.isNotBlank() -> sharedText.lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotEmpty() }
                        ?.take(60)
                        .orEmpty()
                        .ifBlank { "Shared note" }
                    else -> "Shared media"
                }
                model.incomingShare = IncomingSharePayload(
                    title = defaultTitle,
                    text = sharedText,
                    day = model.selectedDay.ifBlank { todayUtc() },
                    uris = uris,
                )
                return
            }
        }

        // 3. Notification deep-links
        val orderId = intent.getLongExtra(EXTRA_ORDER_ID, 0L)
        if (orderId > 0L && model.store.signedIn) {
            model.goRoot(Screen.Orders)
            model.openOrder(orderId)
            return
        }
        val todayTarget = intent.getStringExtra(EXTRA_OPEN_TODAY)
        if (!todayTarget.isNullOrBlank() && model.store.signedIn) {
            model.goRoot(Screen.Today)
            model.selectDayAndReload(todayTarget)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractStreamUris(intent: Intent): List<Uri> {
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                }
                listOfNotNull(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val multi = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                multi.orEmpty()
            }
            else -> emptyList()
        }
    }

    private fun hasTestHooks(intent: Intent): Boolean =
        intent.hasExtra("test_server") ||
            intent.hasExtra("test_email") ||
            intent.hasExtra("test_password") ||
            intent.hasExtra("test_open") ||
            intent.hasExtra("test_notify")
}
