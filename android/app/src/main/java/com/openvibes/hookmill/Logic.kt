package com.openvibes.hookmill

import com.twitter.twittertext.TwitterTextParser
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Plain logic with no Android framework dependencies so JVM unit tests run cleanly. */

// ------------------------------------------------------------------ server address

/**
 * Validates and normalizes a user-typed server address into a base URL ending in "/",
 * or returns null when it cannot be a Hookmill server.
 * "100.64.0.1:8930" -> "http://100.64.0.1:8930/". No user info, path, query, or non-HTTP schemes.
 */
fun serverUrl(typed: String): String? {
    var s = typed.trim()
    if (s.isEmpty()) return null
    if (!s.contains("://")) s = "http://$s"
    val scheme = s.substringBefore("://").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val rest = s.substringAfter("://").trimEnd('/')
    if (rest.isEmpty() || rest.any { it == '@' || it == '/' || it == '?' || it == '#' || it.isWhitespace() }) return null
    val host = if (rest.startsWith("[")) rest.substringBefore("]") + "]" else rest.substringBeforeLast(':', rest)
    val port = if (rest.startsWith("[")) rest.substringAfter("]").removePrefix(":") else if (':' in rest) rest.substringAfterLast(':') else ""
    if (host.isEmpty() || host == "[]") return null
    if (!host.startsWith("[") && !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
    if (port.isNotEmpty() && (port.toIntOrNull() ?: 0) !in 1..65535) return null
    return "$scheme://$rest/"
}

// ------------------------------------------------------------------ X character counter

/**
 * Exact parity with `hookmill_server/counter.py` and `web/app/js/counter.js`:
 * normalizes modern Unicode 17 composite emoji sequences from `emoji.json` to a single
 * weighted emoji ("🙋") using leftmost-longest matching, then delegates to `twitter-text` v3
 * (URLs = 23, emoji = 2, CJK = 2, NFC normalized, limit = 280 per part).
 */
object XCounter {
    const val LIMIT = 280
    private const val PLACEHOLDER_EMOJI = "🙋"

    private class TrieNode {
        val children = HashMap<Char, TrieNode>(4)
        var terminal: Boolean = false
    }

    private val root: TrieNode by lazy {
        val trie = TrieNode()
        val stream = XCounter::class.java.classLoader?.getResourceAsStream("emoji.json")
            ?: XCounter::class.java.getResourceAsStream("/emoji.json")
        if (stream != null) {
            val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(raw).optJSONArray("sequences")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val seq = arr.optString(i, "")
                    if (seq.isEmpty()) continue
                    var node = trie
                    for (ch in seq) {
                        node = node.children.getOrPut(ch) { TrieNode() }
                    }
                    node.terminal = true
                }
            }
        }
        trie
    }

    fun normalizeEmojiSequences(text: String): String {
        if (text.isEmpty()) return text
        val trie = root
        var sb: StringBuilder? = null
        var i = 0
        var copiedUpTo = 0
        while (i < text.length) {
            var node: TrieNode? = trie
            var j = i
            var longestEnd = -1
            while (j < text.length) {
                node = node?.children?.get(text[j]) ?: break
                j++
                if (node.terminal) longestEnd = j
            }
            if (longestEnd > i) {
                if (sb == null) sb = StringBuilder(text.length)
                if (i > copiedUpTo) sb.append(text, copiedUpTo, i)
                sb.append(PLACEHOLDER_EMOJI)
                i = longestEnd
                copiedUpTo = i
            } else {
                i++
            }
        }
        if (sb == null) return text
        if (copiedUpTo < text.length) sb.append(text, copiedUpTo, text.length)
        return sb.toString()
    }

    fun count(text: String): Int {
        if (text.isEmpty()) return 0
        val normalized = normalizeEmojiSequences(text)
        return TwitterTextParser.parseTweet(normalized, TwitterTextParser.TWITTER_TEXT_DEFAULT_CONFIG).weightedLength
    }

    fun counts(parts: List<String>): List<Int> = parts.map(::count)

    fun isOver(text: String): Boolean = count(text) > LIMIT
}

// ------------------------------------------------------------------ draft attachment limits

const val MEDIA_LIMIT_ERROR = "Attach up to four images or one video."

/**
 * Validates X's media attachment limits matching `hookmill_server/content.py`:
 * empty, 1 video, or 1..4 images. Returns null when valid, or the error message when invalid.
 */
fun validateDraftAttachmentKinds(kinds: List<String>): String? {
    if (kinds.isEmpty()) return null
    if (kinds.size == 1 && kinds[0] == "video") return null
    if (kinds.size <= 4 && kinds.all { it == "image" }) return null
    return MEDIA_LIMIT_ERROR
}

fun canAddAttachmentKind(existingKinds: List<String>, candidateKind: String): Boolean =
    validateDraftAttachmentKinds(existingKinds + candidateKind) == null

// ------------------------------------------------------------------ share-intent builder

const val ACTION_SEND_STR = "android.intent.action.SEND"
const val ACTION_SEND_MULTIPLE_STR = "android.intent.action.SEND_MULTIPLE"
const val X_PACKAGE = "com.twitter.android"

data class ShareAttachment<U>(
    val uri: U,
    val kind: String,
    val mime: String,
    val name: String = "",
)

data class ShareSpec<U>(
    val action: String,
    val mimeType: String,
    val extraText: String,
    val remainingThreadParts: List<String>,
    val streamUris: List<U>,
    val grantReadUriPermission: Boolean,
    val targetPackage: String?,
    val useChooser: Boolean,
) {
    val isThread: Boolean get() = remainingThreadParts.isNotEmpty()
    val isMultipleFiles: Boolean get() = action == ACTION_SEND_MULTIPLE_STR
}

/**
 * Builds the pure share intent specification for sharing a single post or thread + attachments
 * to X (`com.twitter.android`) or the system share sheet.
 *
 * - Single post or thread: shares part 1 (`extraText`) and puts parts 2..N in `remainingThreadParts`.
 * - 0 files: `ACTION_SEND`, `text/plain`
 * - 1 image or 1 video: `ACTION_SEND`, specific mime (`image/png`, `video/mp4`, etc.)
 * - 2..4 images: `ACTION_SEND_MULTIPLE`, any image type
 * - Enforces X's media limits (up to 4 images or 1 video).
 */
fun <U> buildShareSpec(
    parts: List<String>,
    attachments: List<ShareAttachment<U>>,
    xInstalled: Boolean,
    preferX: Boolean = true,
): ShareSpec<U> {
    validateDraftAttachmentKinds(attachments.map { it.kind })?.let { err ->
        throw IllegalArgumentException(err)
    }
    val effective = if (parts.isEmpty()) listOf("") else parts
    val firstPart = effective.first()
    val rest = effective.drop(1)
    val directX = xInstalled && preferX

    val (action, mime) = when (attachments.size) {
        0 -> ACTION_SEND_STR to "text/plain"
        1 -> {
            val a = attachments[0]
            val m = a.mime.ifBlank { if (a.kind == "video") "video/*" else "image/*" }
            ACTION_SEND_STR to m
        }
        else -> ACTION_SEND_MULTIPLE_STR to "image/*"
    }

    return ShareSpec(
        action = action,
        mimeType = mime,
        extraText = firstPart,
        remainingThreadParts = rest,
        streamUris = attachments.map { it.uri },
        grantReadUriPermission = attachments.isNotEmpty(),
        targetPackage = if (directX) X_PACKAGE else null,
        useChooser = !directX,
    )
}

// ------------------------------------------------------------------ notifications & order status tracker

const val CH_ORDERS = "orders"
const val CH_ORDERS_FAILED = "orders_failed"
const val CH_IDEAS = "ideas"
const val CH_LIVE = "live"

enum class NotifyImportance {
    LOW,
    DEFAULT,
    HIGH,
}

data class NotifyPrefs(
    val onOrders: Boolean = true,
    val onIdeas: Boolean = true,
)

data class OrderNotifyPlan(
    val orderId: Long,
    val channel: String,
    val importance: NotifyImportance,
    val title: String,
    val text: String,
    val firstImageAssetId: Long?,
    val isFailure: Boolean,
)

fun kindDisplayName(kind: String): String = when (kind.lowercase(Locale.ENGLISH)) {
    "any", "" -> "Order"
    else -> kind.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}

/**
 * Builds the notification plan for an order that reached `done` or `failed`, or null when it should not notify.
 * Example done title: "Poster ready: Launch day card" (with `firstImageAssetId` for BigPictureStyle when present).
 */
fun notifyPlanForOrder(
    order: Order,
    outputAssets: List<Asset> = emptyList(),
    prefs: NotifyPrefs = NotifyPrefs(),
): OrderNotifyPlan? {
    if (!prefs.onOrders) return null
    val label = kindDisplayName(order.kind)
    val subject = order.title.ifBlank { "#${order.id}" }
    return when (order.status) {
        "done" -> {
            val assetsById = outputAssets.associateBy { it.id }
            val firstImgId = order.outputs.firstOrNull { id -> assetsById[id]?.isImage == true }
                ?: outputAssets.firstOrNull { it.orderId == order.id && it.isImage }?.id
            OrderNotifyPlan(
                orderId = order.id,
                channel = CH_ORDERS,
                importance = NotifyImportance.DEFAULT,
                title = "$label ready: $subject",
                text = order.summary.ifBlank { "Tap to view deliverables" },
                firstImageAssetId = firstImgId,
                isFailure = false,
            )
        }
        "failed" -> {
            val errLine = order.error.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                ?: order.summary.ifBlank { "Order failed" }
            OrderNotifyPlan(
                orderId = order.id,
                channel = CH_ORDERS_FAILED,
                importance = NotifyImportance.HIGH,
                title = "$label failed: $subject",
                text = errLine,
                firstImageAssetId = null,
                isFailure = true,
            )
        }
        else -> null
    }
}

/**
 * Remembers the last seen status per order ID.
 * The first poll only stores/seeds statuses (no notifications). Afterward, notifies only when an order
 * transitions into `done` or `failed` (and never re-notifies an order already recorded in a terminal state).
 */
class OrderStatusTracker(
    var seeded: Boolean = false,
    statuses: Map<Long, String> = emptyMap(),
) {
    private val statuses = LinkedHashMap(statuses)

    val size: Int get() = statuses.size

    fun statusOf(orderId: Long): String? = statuses[orderId]

    fun observeBatch(
        orders: List<Order>,
        assets: List<Asset> = emptyList(),
        prefs: NotifyPrefs = NotifyPrefs(),
    ): List<OrderNotifyPlan> {
        if (!seeded) {
            seeded = true
            for (o in orders) record(o.id, o.status)
            return emptyList()
        }
        val plans = ArrayList<OrderNotifyPlan>()
        for (o in orders) {
            observeOne(o, assets, prefs)?.let { plans += it }
        }
        return plans
    }

    fun observeOne(
        order: Order,
        assets: List<Asset> = emptyList(),
        prefs: NotifyPrefs = NotifyPrefs(),
    ): OrderNotifyPlan? {
        val prev = statuses[order.id]
        record(order.id, order.status)
        if (!seeded) return null
        if (prev == order.status) return null
        if (prev in Order.TERMINAL_STATUSES) return null
        return notifyPlanForOrder(order, assets, prefs)
    }

    private fun record(id: Long, status: String) {
        statuses.remove(id)
        statuses[id] = status
        while (statuses.size > LIMIT) statuses.remove(statuses.keys.first())
    }

    fun toJson(): String = JSONObject()
        .put("seeded", seeded)
        .put("statuses", JSONObject().apply { statuses.forEach { (k, v) -> put(k.toString(), v) } })
        .toString()

    companion object {
        const val LIMIT = 500

        fun fromJson(raw: String?): OrderStatusTracker {
            if (raw.isNullOrBlank()) return OrderStatusTracker()
            return try {
                val o = JSONObject(raw)
                val s = o.optJSONObject("statuses") ?: JSONObject()
                val map = LinkedHashMap<Long, String>()
                val keys = s.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    val v = s.optString(k, "")
                    if (v.isNotEmpty()) map[id] = v
                }
                OrderStatusTracker(o.optBoolean("seeded", false), map)
            } catch (_: Exception) {
                OrderStatusTracker()
            }
        }
    }
}

// ------------------------------------------------------------------ server-sent events

class SseParser {
    private var event = ""
    private val data = StringBuilder()

    fun line(raw: String): Pair<String, String>? {
        val line = raw.trimEnd('\r')
        if (line.isEmpty()) {
            if (data.isEmpty() && event.isEmpty()) return null
            val out = (event.ifEmpty { "message" }) to data.toString().removeSuffix("\n")
            event = ""
            data.clear()
            return out
        }
        if (line.startsWith(":")) return null
        val field = line.substringBefore(':')
        val value = line.substringAfter(':', "").removePrefix(" ")
        when (field) {
            "event" -> event = value
            "data" -> data.append(value).append('\n')
        }
        return null
    }
}

fun backoff(failures: Int): Long = minOf(60L, 1L shl failures.coerceIn(1, 6))

// ------------------------------------------------------------------ dates, times & file helpers

fun todayUtc(): String = LocalDate.now(ZoneOffset.UTC).toString()

fun shiftDay(day: String, deltaDays: Long): String = try {
    LocalDate.parse(day).plusDays(deltaDays).toString()
} catch (_: Exception) {
    todayUtc()
}

fun formatDayShort(day: String): String = try {
    LocalDate.parse(day).format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
} catch (_: Exception) {
    day
}

fun formatDayLong(day: String): String = try {
    LocalDate.parse(day).format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH))
} catch (_: Exception) {
    day
}

fun instant(iso: String?): Instant? = try {
    if (iso.isNullOrBlank()) null else Instant.parse(iso)
} catch (_: Exception) {
    try { java.time.OffsetDateTime.parse(iso).toInstant() } catch (_: Exception) { null }
}

fun shortTime(iso: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val t = instant(iso)?.atZone(zone) ?: return ""
    val n = now.atZone(zone)
    return when {
        t.toLocalDate() == n.toLocalDate() -> t.format(DateTimeFormatter.ofPattern("HH:mm"))
        Duration.between(t, n).toDays() < 6 && t.isBefore(n) -> t.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH))
        t.year == n.year -> t.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
        else -> t.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
}

fun noteTimestamp(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return if (iso.length >= 19 && iso[10] == 'T') iso.substring(11, 19) else shortTime(iso)
}

fun relativeTime(iso: String?, now: Instant = Instant.now()): String {
    val t = instant(iso) ?: return "never"
    val s = Duration.between(t, now).seconds
    val a = abs(s)
    val words = when {
        a < 60 -> return if (s >= 0) "just now" else "in under a minute"
        a < 3600 -> "${a / 60}m"
        a < 86400 -> "${a / 3600}h"
        else -> "${a / 86400}d"
    }
    return if (s >= 0) "$words ago" else "in $words"
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    bytes < 1024L * 1024L * 1024L -> String.format(Locale.ENGLISH, "%.1f MB", bytes / 1048576.0)
    else -> String.format(Locale.ENGLISH, "%.2f GB", bytes / 1073741824.0)
}

/**
 * Ensures an uploaded filename is clean and has an extension matching its magic bytes or MIME type,
 * since `hookmill_server/assets.py` enforces that image/media bytes match the filename extension.
 */
fun normalizeUploadFilename(rawName: String, mime: String?, headerBytes: ByteArray): String {
    val base = rawName.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[/\\\\:\\x00-\\x1F]"), "_")
        .trim()
        .ifBlank { "upload" }
    val stem = base.substringBeforeLast('.', base).ifBlank { "upload" }.take(180)
    val existingExt = if ('.' in base) "." + base.substringAfterLast('.').lowercase(Locale.ENGLISH) else ""

    val sniffedExt = when {
        headerBytes.size >= 8 &&
            headerBytes[0] == 0x89.toByte() && headerBytes[1] == 0x50.toByte() &&
            headerBytes[2] == 0x4E.toByte() && headerBytes[3] == 0x47.toByte() -> ".png"
        headerBytes.size >= 3 &&
            headerBytes[0] == 0xFF.toByte() && headerBytes[1] == 0xD8.toByte() &&
            headerBytes[2] == 0xFF.toByte() -> ".jpg"
        headerBytes.size >= 12 &&
            headerBytes[0] == 'R'.code.toByte() && headerBytes[1] == 'I'.code.toByte() &&
            headerBytes[2] == 'F'.code.toByte() && headerBytes[3] == 'F'.code.toByte() &&
            headerBytes[8] == 'W'.code.toByte() && headerBytes[9] == 'E'.code.toByte() &&
            headerBytes[10] == 'B'.code.toByte() && headerBytes[11] == 'P'.code.toByte() -> ".webp"
        headerBytes.size >= 6 &&
            headerBytes[0] == 'G'.code.toByte() && headerBytes[1] == 'I'.code.toByte() &&
            headerBytes[2] == 'F'.code.toByte() && headerBytes[3] == '8'.code.toByte() -> ".gif"
        headerBytes.size >= 12 &&
            headerBytes[4] == 'f'.code.toByte() && headerBytes[5] == 't'.code.toByte() &&
            headerBytes[6] == 'y'.code.toByte() && headerBytes[7] == 'p'.code.toByte() -> {
            if (existingExt == ".mov" || existingExt == ".m4a") existingExt else ".mp4"
        }
        else -> null
    }

    if (sniffedExt != null) return "$stem$sniffedExt"

    val allowed = setOf(
        ".jpg", ".jpeg", ".png", ".webp", ".gif",
        ".mp4", ".mov", ".webm", ".mp3", ".wav", ".m4a", ".ogg",
        ".txt", ".md", ".json", ".csv", ".srt", ".pdf", ".zip",
    )
    if (existingExt in allowed) return "$stem$existingExt"

    val mimeExt = when (mime?.lowercase(Locale.ENGLISH)) {
        "image/png" -> ".png"
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/webp" -> ".webp"
        "image/gif" -> ".gif"
        "video/mp4" -> ".mp4"
        "video/quicktime" -> ".mov"
        "video/webm" -> ".webm"
        "audio/mpeg", "audio/mp3" -> ".mp3"
        "audio/wav", "audio/x-wav" -> ".wav"
        "audio/mp4", "audio/m4a" -> ".m4a"
        "audio/ogg" -> ".ogg"
        "text/markdown" -> ".md"
        "application/json" -> ".json"
        "text/csv" -> ".csv"
        "application/pdf" -> ".pdf"
        "application/zip" -> ".zip"
        else -> if (mime?.startsWith("video/") == true) ".mp4" else if (mime?.startsWith("image/") == true) ".jpg" else ".txt"
    }
    return "$stem$mimeExt"
}

// ---------------------------------------------------------------- the list of posts

enum class PostTab(val label: String) { TO_POST("To post"), COMPLETED("Completed"), TRASH("Trash") }

/** The posts of a tab in the order they are worked through: planned ones by date, then the newest, skipped ones last. */
fun postsFor(tab: PostTab, drafts: List<Draft>, trash: List<Draft>, appId: Long? = null): List<Draft> {
    val rows = when (tab) {
        PostTab.TRASH -> trash.sortedWith(compareByDescending<Draft> { it.deletedAt.orEmpty() }.thenByDescending { it.id })
        PostTab.COMPLETED -> drafts.filter { it.isDone }
            .sortedWith(compareByDescending<Draft> { it.postedAt.orEmpty() }.thenByDescending { it.id })
        PostTab.TO_POST -> drafts.filterNot { it.isDone }.sortedWith(
            compareBy<Draft> { if (it.status == "skipped") 2 else if (it.plannedFor != null) 0 else 1 }
                .thenBy { it.plannedFor.orEmpty() }
                .thenByDescending { it.id }
        )
    }
    return if (appId == null) rows else rows.filter { (it.app?.id ?: 0L) == appId }
}

/** "Tomorrow", "Yesterday" or "Fri 2 Jan", and whether that day has passed (-1), is today (0) or is ahead (1). */
fun plannedWords(day: String, today: String): Pair<String, Int> {
    val n = try {
        java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(today), java.time.LocalDate.parse(day))
    } catch (_: Exception) {
        return day to 1
    }
    val words = when (n) {
        0L -> "Today"
        1L -> "Tomorrow"
        -1L -> "Yesterday"
        else -> java.time.LocalDate.parse(day)
            .format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH))
    }
    return words to n.compareTo(0L).coerceIn(-1, 1)
}

fun filmLength(seconds: Double): String {
    val s = Math.round(seconds)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
