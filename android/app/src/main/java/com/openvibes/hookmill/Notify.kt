package com.openvibes.hookmill

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.TimeUnit

const val ACCENT_INT = 0xFFEDE35B.toInt()
const val EXTRA_ORDER_ID = "order_id"
const val EXTRA_OPEN_TODAY = "open_today"
const val EXTRA_ACTION = "action"
const val TAG_ORDER = "order"
const val TAG_IDEAS = "ideas"

/** Broadcasts live SSE events and refresh pings across LiveService, PollWorker, ActionReceiver, and the UI. */
object Bus {
    val events = MutableSharedFlow<StreamEvent>(extraBufferCapacity = 64)
    val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    fun emit(e: StreamEvent) {
        events.tryEmit(e)
    }

    fun ping() {
        refresh.tryEmit(Unit)
    }
}

fun notificationId(orderId: Long): Int = ((orderId % (Int.MAX_VALUE / 4)).toInt()).coerceAtLeast(1)

object Notify {
    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
        listOf(
            NotificationChannel(CH_ORDERS, "Orders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Media and post orders that finished rendering"
                setSound(sound, attrs)
            },
            NotificationChannel(CH_ORDERS_FAILED, "Orders (failed)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "High-importance alerts when an order fails"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 150, 250)
                setSound(sound, attrs)
            },
            NotificationChannel(CH_IDEAS, "Ideas", NotificationManager.IMPORTANCE_LOW).apply {
                description = "New post suggestions generated from your material"
                setSound(null, null)
            },
            NotificationChannel(CH_LIVE, "Live connection", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Ongoing notification while Live mode holds the server event stream open"
                setShowBadge(false)
                setSound(null, null)
            },
        ).forEach(nm::createNotificationChannel)
    }

    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun openOrderIntent(context: Context, orderId: Long, reqCodeOffset: Int = 0): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ORDER_ID, orderId)
        return PendingIntent.getActivity(
            context,
            notificationId(orderId) * 4 + reqCodeOffset,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun rerunOrderIntent(context: Context, orderId: Long): PendingIntent {
        val i = Intent(context, ActionReceiver::class.java)
            .setAction("com.openvibes.hookmill.rerun.$orderId")
            .putExtra(EXTRA_ORDER_ID, orderId)
            .putExtra(EXTRA_ACTION, "rerun")
        return PendingIntent.getBroadcast(
            context,
            notificationId(orderId) * 4 + 2,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun postOrder(context: Context, plan: OrderNotifyPlan, picture: Bitmap? = null) {
        if (!allowed(context)) return
        val id = notificationId(plan.orderId)
        val priority = when (plan.importance) {
            NotifyImportance.HIGH -> NotificationCompat.PRIORITY_HIGH
            NotifyImportance.LOW -> NotificationCompat.PRIORITY_LOW
            NotifyImportance.DEFAULT -> NotificationCompat.PRIORITY_DEFAULT
        }
        val b = NotificationCompat.Builder(context, plan.channel)
            .setSmallIcon(R.drawable.ic_stat_hookmill)
            .setColor(ACCENT_INT)
            .setContentTitle(plan.title)
            .setContentText(plan.text)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(openOrderIntent(context, plan.orderId, 0))
            .setPriority(priority)

        if (picture != null) {
            b.setLargeIcon(picture)
            b.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(picture)
                    .bigLargeIcon(null as Bitmap?)
                    .setSummaryText(plan.text)
            )
        } else {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(plan.text))
        }

        if (plan.isFailure) {
            b.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_stat_hookmill,
                    "Re-run",
                    rerunOrderIntent(context, plan.orderId),
                ).setShowsUserInterface(false).build()
            )
        }
        b.addAction(
            NotificationCompat.Action.Builder(
                R.drawable.ic_stat_hookmill,
                "Open",
                openOrderIntent(context, plan.orderId, 1),
            ).build()
        )
        try {
            NotificationManagerCompat.from(context).notify(TAG_ORDER, id, b.build())
        } catch (_: SecurityException) {
        }
    }

    fun postIdeas(context: Context, count: Int, day: String = todayUtc()) {
        if (!allowed(context) || count <= 0) return
        val openIntent = PendingIntent.getActivity(
            context,
            9100,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_TODAY, day),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (count == 1) "1 new post idea ready" else "$count new post ideas ready"
        val text = "Tap to review ideas for ${formatDayShort(day)}"
        val b = NotificationCompat.Builder(context, CH_IDEAS)
            .setSmallIcon(R.drawable.ic_stat_hookmill)
            .setColor(ACCENT_INT)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        try {
            NotificationManagerCompat.from(context).notify(TAG_IDEAS, 9100, b.build())
        } catch (_: SecurityException) {
        }
    }

    fun statusToast(context: Context, orderId: Long, title: String, text: String, openTargetId: Long = orderId, ok: Boolean = true) {
        if (!allowed(context)) return
        val b = NotificationCompat.Builder(context, CH_ORDERS)
            .setSmallIcon(R.drawable.ic_stat_hookmill)
            .setColor(ACCENT_INT)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openOrderIntent(context, openTargetId, 3))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (ok) b.setTimeoutAfter(4000)
        try {
            NotificationManagerCompat.from(context).notify(TAG_ORDER, notificationId(orderId), b.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancelOrder(context: Context, orderId: Long) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG_ORDER, notificationId(orderId))
    }
}

/** Polls orders and dispatches status-change and idea notifications. Shared by PollWorker and LiveService. */
object OrderWatcher {
    suspend fun poll(context: Context): Int {
        val store = Store(context)
        val api = store.api() ?: return 0
        val orders = try {
            api.orders()
        } catch (_: ApiException) {
            return -1
        }
        val assets = try {
            api.assets(kind = "image")
        } catch (_: ApiException) {
            emptyList()
        }
        val prefs = store.notifyPrefs()
        val plans = store.tracker { it.observeBatch(orders, assets, prefs) }
        var posted = 0
        val assetsById = assets.associateBy { it.id }
        for (p in plans) {
            if (p.orderId == Store.openOrderId) continue
            val bmp = p.firstImageAssetId?.let { id -> loadNotificationBitmap(api, assetsById[id], id) }
            Notify.postOrder(context, p, bmp)
            posted++
        }
        if (plans.isNotEmpty()) Bus.ping()
        return posted
    }

    suspend fun onOrderEvent(context: Context, orderId: Long) {
        if (orderId <= 0L) return
        val store = Store(context)
        val api = store.api() ?: return
        val order = try { api.order(orderId) } catch (_: ApiException) { return }
        val assets = if (order.outputs.isNotEmpty()) {
            try { api.assets(orderId = orderId) } catch (_: ApiException) { emptyList() }
        } else {
            emptyList()
        }
        val plan = store.tracker { it.observeOne(order, assets, store.notifyPrefs()) } ?: return
        if (plan.orderId == Store.openOrderId) return
        val asset = plan.firstImageAssetId?.let { id -> assets.firstOrNull { it.id == id } }
        val bmp = plan.firstImageAssetId?.let { id -> loadNotificationBitmap(api, asset, id) }
        Notify.postOrder(context, plan, bmp)
    }

    suspend fun onSuggestionsGenerated(context: Context, jobId: Long) {
        val store = Store(context)
        if (!store.notifyIdeas || Store.viewingTodayInForeground) return
        val api = store.api() ?: return
        try {
            val job = if (jobId > 0L) api.suggestionJob(jobId) else null
            val count = job?.suggestionIds?.size ?: 0
            if (count > 0) {
                Notify.postIdeas(context, count, todayUtc())
            }
        } catch (_: ApiException) {
        }
    }

    suspend fun loadNotificationBitmap(api: Api, asset: Asset?, assetId: Long): Bitmap? {
        val path = asset?.thumb ?: asset?.url ?: "/api/v1/assets/$assetId/thumb"
        return try {
            val bytes = api.downloadBytes(path, maxBytes = 8L shl 20)
            decodeScaledBitmap(bytes, maxDim = 1024)
        } catch (_: Exception) {
            try {
                val fallback = "/api/v1/assets/$assetId/download"
                if (fallback == path) null
                else decodeScaledBitmap(api.downloadBytes(fallback, maxBytes = 8L shl 20), maxDim = 1024)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun decodeScaledBitmap(bytes: ByteArray, maxDim: Int = 1024): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) {
        null
    }
}

class PollWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        OrderWatcher.poll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "hookmill-orders-poll"

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (!Store(context).signedIn) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<PollWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
