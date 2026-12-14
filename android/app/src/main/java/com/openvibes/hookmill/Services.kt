package com.openvibes.hookmill

import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.util.UUID

/**
 * Optional Live mode: a `specialUse` foreground service holding `GET /api/v1/stream` open
 * with exponential backoff on disconnects, firing order & idea notifications immediately
 * and broadcasting all SSE events onto [Bus].
 */
class LiveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    @Volatile private var activeCall: Call? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Store(this).live = false
            running.value = false
            status.value = "Off"
            stopSelf()
            return START_NOT_STICKY
        }
        Notify.channels(this)
        ServiceCompat.startForeground(
            this,
            ID,
            ongoing("Connecting…"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        running.value = true
        if (loop?.isActive != true) loop = scope.launch { runLoop() }
        return START_STICKY
    }

    private suspend fun runLoop() {
        var failures = 0
        var lastPoll = 0L
        while (scope.isActive) {
            val store = Store(this)
            val api = store.api()
            if (!store.live || api == null) {
                running.value = false
                status.value = "Off"
                stopSelf()
                return
            }

            val polled = OrderWatcher.poll(this)
            lastPoll = System.currentTimeMillis()
            if (polled >= 0) Bus.ping()

            val host = api.base.substringAfter("://").trimEnd('/')
            var signedOut = false
            try {
                val call = api.stream()
                activeCall = call
                call.execute().use { resp ->
                    if (resp.code == 401) {
                        signedOut = true
                    } else if (resp.isSuccessful) {
                        failures = 0
                        updateStatus("Connected · $host")
                        val source = resp.body?.source()
                        val parser = SseParser()
                        while (scope.isActive && source != null) {
                            val line = source.readUtf8Line() ?: break
                            val frame = parser.line(line) ?: continue
                            val ev = Parse.streamEvent(frame.second) ?: continue
                            when (ev.type) {
                                "order.done", "order.failed", "order.cancelled", "order.queued", "order.taken", "order.working" -> {
                                    OrderWatcher.onOrderEvent(this, ev.id)
                                }
                                "suggestions.generated" -> {
                                    OrderWatcher.onSuggestionsGenerated(this, ev.id)
                                }
                            }
                            Bus.emit(ev)
                        }
                    }
                }
            } catch (_: Exception) {
                // Reconnect with backoff
            } finally {
                activeCall = null
            }

            if (!scope.isActive) return
            if (signedOut) {
                updateStatus("Signed out")
                Store(this).live = false
                running.value = false
                stopSelf()
                return
            }

            failures++
            val waitSec = backoff(failures)
            updateStatus("Reconnecting in ${waitSec}s")
            val deadline = System.currentTimeMillis() + waitSec * 1000L
            while (scope.isActive && System.currentTimeMillis() < deadline) {
                val now = System.currentTimeMillis()
                if (now - lastPoll >= FALLBACK_POLL_MS) {
                    OrderWatcher.poll(this)
                    lastPoll = System.currentTimeMillis()
                }
                val step = minOf(2000L, (deadline - System.currentTimeMillis()).coerceAtLeast(0L))
                if (step > 0) delay(step)
            }
        }
    }

    private fun updateStatus(text: String) {
        status.value = text
        try {
            NotificationManagerCompat.from(this).notify(ID, ongoing(text))
        } catch (_: SecurityException) {
        }
    }

    private fun ongoing(text: String) = NotificationCompat.Builder(this, CH_LIVE)
        .setSmallIcon(R.drawable.ic_stat_hookmill)
        .setColor(ACCENT_INT)
        .setContentTitle("Hookmill · Live")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                ID,
                Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )
        .addAction(
            R.drawable.ic_stat_hookmill,
            "Stop",
            PendingIntent.getService(
                this,
                ID + 1,
                Intent(this, LiveService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )
        .build()

    override fun onDestroy() {
        activeCall?.cancel()
        scope.cancel()
        running.value = false
        if (!Store(this).live) status.value = "Off"
        super.onDestroy()
    }

    companion object {
        const val ID = 4401
        const val ACTION_STOP = "com.openvibes.hookmill.STOP_LIVE"
        private const val FALLBACK_POLL_MS = 30_000L
        val status = MutableStateFlow("Off")
        val running = MutableStateFlow(false)

        fun apply(context: Context) {
            val s = Store(context)
            val i = Intent(context, LiveService::class.java)
            if (s.live && s.signedIn) {
                try {
                    context.startForegroundService(i)
                } catch (_: Exception) {
                    // Starts next time the app opens if Android restricts background FGS start.
                }
            } else {
                running.value = false
                status.value = "Off"
                context.stopService(i)
            }
        }
    }
}

/** Handles notification actions (e.g., "Re-run" on failed orders). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val orderId = intent.getLongExtra(EXTRA_ORDER_ID, 0L)
        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        if (orderId <= 0L || action.isEmpty()) return
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val api = Store(context).api()
                if (api == null) {
                    Notify.statusToast(context, orderId, "Not signed in", "Open Hookmill to sign in.", ok = false)
                    return@launch
                }
                if (action == "rerun") {
                    val created = api.rerunOrder(orderId)
                    Bus.emit(StreamEvent("order.queued", created.id))
                    Notify.statusToast(
                        context,
                        orderId,
                        "Order re-queued",
                        "${kindDisplayName(created.kind)}: ${created.title}",
                        openTargetId = created.id,
                        ok = true,
                    )
                }
            } catch (e: Exception) {
                Notify.statusToast(context, orderId, "Couldn't re-run", e.message ?: "Server unreachable", ok = false)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Downloads draft media into app cache, exposes `content://` URIs via `FileProvider`,
 * builds `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intents targeting X (`com.twitter.android`)
 * or the system share chooser, and manages clipboard copy for thread parts.
 */
object ShareHelper {

    fun isXInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(X_PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    suspend fun prepareShareSpec(
        context: Context,
        api: Api,
        parts: List<String>,
        assets: List<Asset>,
        preferX: Boolean = true,
    ): ShareSpec<Uri> = withContext(Dispatchers.IO) {
        validateDraftAttachmentKinds(assets.map { it.kind })?.let { err ->
            throw IllegalArgumentException(err)
        }
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        // Clean stale cached share files older than 12 hours
        val cutoff = System.currentTimeMillis() - 12 * 3600_000L
        shareDir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }

        val authority = "${context.packageName}.files"
        val attachments = assets.map { a ->
            val safeName = a.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "media_${a.id}" }
            val dest = File(shareDir, "${a.id}_$safeName")
            if (!dest.exists() || dest.length() <= 0L) {
                api.downloadToFile(a.url.ifBlank { "/api/v1/assets/${a.id}/download" }, dest)
            }
            val uri = FileProvider.getUriForFile(context, authority, dest)
            ShareAttachment(
                uri = uri,
                kind = a.kind,
                mime = a.mime,
                name = a.name,
            )
        }
        buildShareSpec(
            parts = parts,
            attachments = attachments,
            xInstalled = isXInstalled(context),
            preferX = preferX,
        )
    }

    fun toIntent(spec: ShareSpec<Uri>): Intent {
        val base = Intent(spec.action).apply {
            type = spec.mimeType
            putExtra(Intent.EXTRA_TEXT, spec.extraText)
            if (spec.streamUris.size == 1) {
                val u = spec.streamUris[0]
                putExtra(Intent.EXTRA_STREAM, u)
                clipData = ClipData.newRawUri("media", u)
            } else if (spec.streamUris.size > 1) {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(spec.streamUris))
                val clip = ClipData.newRawUri("media", spec.streamUris[0])
                for (i in 1 until spec.streamUris.size) {
                    clip.addItem(ClipData.Item(spec.streamUris[i]))
                }
                clipData = clip
            }
            if (spec.grantReadUriPermission) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (spec.targetPackage != null) {
                setPackage(spec.targetPackage)
            }
        }
        return if (spec.useChooser) {
            Intent.createChooser(base, "Share post").apply {
                if (spec.grantReadUriPermission) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            base
        }
    }

    fun launchShare(context: Context, spec: ShareSpec<Uri>) {
        val intent = toIntent(spec).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Fallback to system chooser if direct package target could not handle the intent
            val fallbackSpec = spec.copy(targetPackage = null, useChooser = true)
            context.startActivity(toIntent(fallbackSpec).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

data class StagedUpload(
    val file: File,
    val fileName: String,
    val mimeType: String,
)

/** MediaStore downloads (Pictures/Movies/Music/Downloads) and incoming `content://` URI staging. */
object MediaStoreHelper {

    suspend fun saveAssetToMediaStore(context: Context, api: Api, asset: Asset): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val (collection, folder) = when {
            asset.isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/Hookmill"
            asset.isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Hookmill"
            asset.isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/Hookmill"
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/Hookmill"
        }
        val cleanName = asset.name.ifBlank { "hookmill-${asset.id}" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
            if (asset.mime.isNotBlank()) put(MediaStore.MediaColumns.MIME_TYPE, asset.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val destUri = resolver.insert(collection, values)
            ?: throw ApiException(0, "Couldn't create file in device storage")
        try {
            val req = Request.Builder()
                .url(api.resolveUrl(asset.url.ifBlank { "/api/v1/assets/${asset.id}/download" }))
                .apply { api.authHeader()?.let { header("Authorization", it) } }
                .get()
                .build()
            Api.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException(resp.code, "Download failed (${resp.code})")
                val body = resp.body ?: throw ApiException(0, "Empty file")
                val out = resolver.openOutputStream(destUri)
                    ?: throw ApiException(0, "Couldn't write to device storage")
                out.use { body.byteStream().copyTo(it) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(destUri, done, null, null)
            val destinationLabel = when {
                asset.isImage -> "Pictures/Hookmill"
                asset.isVideo -> "Movies/Hookmill"
                asset.isAudio -> "Music/Hookmill"
                else -> "Downloads/Hookmill"
            }
            "Saved to $destinationLabel"
        } catch (e: Exception) {
            try { resolver.delete(destUri, null, null) } catch (_: Exception) {}
            if (e is ApiException) throw e
            throw ApiException(0, e.message ?: "Failed to save media")
        }
    }

    suspend fun stageUri(context: Context, uri: Uri): StagedUpload = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri)
        var displayName = ""
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !c.isNull(idx)) displayName = c.getString(idx).orEmpty()
                }
            }
        } catch (_: Exception) {
        }
        if (displayName.isBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "shared"
        }
        val dir = File(context.cacheDir, "incoming").apply { mkdirs() }
        val tmpFile = File(dir, "${UUID.randomUUID()}.tmp")
        val input = resolver.openInputStream(uri)
            ?: throw ApiException(0, "Couldn't read shared file")
        input.use { ins ->
            tmpFile.outputStream().use { outs ->
                ins.copyTo(outs)
            }
        }
        val header = tmpFile.inputStream().use { ins ->
            val buf = ByteArray(16)
            val n = ins.read(buf)
            if (n <= 0) ByteArray(0) else buf.copyOf(n)
        }
        val cleanName = normalizeUploadFilename(displayName, rawMime, header)
        val finalMime = rawMime ?: when {
            cleanName.endsWith(".png", true) -> "image/png"
            cleanName.endsWith(".jpg", true) || cleanName.endsWith(".jpeg", true) -> "image/jpeg"
            cleanName.endsWith(".webp", true) -> "image/webp"
            cleanName.endsWith(".gif", true) -> "image/gif"
            cleanName.endsWith(".mp4", true) -> "video/mp4"
            cleanName.endsWith(".mov", true) -> "video/quicktime"
            cleanName.endsWith(".webm", true) -> "video/webm"
            else -> "application/octet-stream"
        }
        StagedUpload(file = tmpFile, fileName = cleanName, mimeType = finalMime)
    }
}
