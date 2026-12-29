package com.openvibes.hookmill

import org.json.JSONArray
import org.json.JSONObject

data class Health(val app: String, val version: String, val ok: Boolean)
data class AuthState(val needsOwner: Boolean, val registrationOpen: Boolean)
data class User(
    val id: Long,
    val email: String,
    val name: String,
    val role: String,
    val createdAt: String = "",
)

data class Source(
    val id: Long,
    val kind: String,
    val name: String,
    val url: String,
    val keyLast4: String,
    val enabled: Boolean,
    val lastSync: String?,
    val lastError: String,
)

data class Material(
    val id: Long,
    val sourceId: Long,
    val day: String,
    val kind: String,
    val title: String,
    val text: String,
    val meta: Map<String, String>,
    val ref: String,
    val thumb: String?,
    val project: String,
    val assetIds: List<Long>,
    val usedCount: Int,
) {
    /** Story paragraph without trailing raw stats JSON line when present on `day` digests. */
    val cleanStory: String
        get() {
            val lines = text.lines()
            if (lines.size > 1 && lines.last().trim().let { it.startsWith("{") && it.endsWith("}") }) {
                return lines.dropLast(1).joinToString("\n").trim()
            }
            return text.trim()
        }
}

data class Voice(
    val profile: String,
    val language: String,
    val maxEmoji: Int,
    val hashtags: Boolean,
)

data class Suggestion(
    val id: Long,
    val day: String,
    val angle: String,
    val text: String,
    val parts: List<String>,
    val why: String,
    val materialIds: List<Long>,
    val mediaHint: String,
    val score: Double,
    val status: String,
    val model: String,
    val createdAt: String,
)

data class Revision(
    val text: String,
    val parts: List<String>,
    val at: String,
)

/** An app posts are about; its icon and name stand beside each of them. */
data class PostApp(val id: Long, val name: String, val icon: String?, val drafts: Int = 0)

/** As much of a file as a list needs to show it. */
data class Media(
    val id: Long,
    val kind: String,
    val name: String,
    val thumb: String?,
    val duration: Double?,
) {
    val isVideo: Boolean get() = kind == "video"
}

data class Draft(
    val id: Long,
    val text: String,
    val parts: List<String>,
    val status: String,
    val assetIds: List<Long>,
    val materialIds: List<Long>,
    val suggestionId: Long?,
    val orderId: Long?,
    val plannedFor: String?,
    val postedAt: String?,
    val postedUrl: String,
    val notes: String,
    val revisions: List<Revision>,
    val chars: List<Int>,
    val over: List<Boolean>,
    val createdAt: String,
    val app: PostApp? = null,
    val media: List<Media> = emptyList(),
    val deletedAt: String? = null,
) {
    val isDone: Boolean
        get() = status == "posted"
    val effectiveParts: List<String>
        get() = if (parts.isNotEmpty()) parts else listOf(text)
    val isThread: Boolean
        get() = effectiveParts.size > 1
    val anyOver: Boolean
        get() = over.any { it }
}

data class OrderSpec(
    val size: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val seconds: Double? = null,
    val style: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (!size.isNullOrBlank()) put("size", size)
        if (width != null && width > 0) put("width", width)
        if (height != null && height > 0) put("height", height)
        if (seconds != null && seconds > 0.0) put("seconds", seconds)
        if (!style.isNullOrBlank()) put("style", style)
    }

    val summaryLabel: String
        get() {
            val bits = ArrayList<String>()
            if (!size.isNullOrBlank()) bits += size
            if (width != null && height != null) bits += "$width×$height"
            if (seconds != null && seconds > 0.0) {
                val s = if (seconds == seconds.toLong().toDouble()) "${seconds.toLong()}s" else "${seconds}s"
                bits += s
            }
            if (!style.isNullOrBlank()) bits += style
            return bits.joinToString(" · ")
        }
}

data class OrderNote(
    val at: String,
    val text: String,
)

data class Order(
    val id: Long,
    val kind: String,
    val title: String,
    val brief: String,
    val materialIds: List<Long>,
    val spec: OrderSpec,
    val agent: String,
    val status: String,
    val runner: String,
    val leaseUntil: String?,
    val notes: List<OrderNote>,
    val outputs: List<Long>,
    val draftId: Long?,
    val createdAt: String,
    val finishedAt: String?,
    val summary: String,
    val error: String,
    val attempts: Int,
) {
    val isActive: Boolean
        get() = status == "queued" || status == "taken" || status == "working"
    val isTerminal: Boolean
        get() = status in TERMINAL_STATUSES

    companion object {
        val TERMINAL_STATUSES = setOf("done", "failed", "cancelled")
        val KINDS = listOf("poster", "banner", "card", "video", "clip", "carousel", "post", "thread", "any")
        val AGENTS = listOf("any", "codex", "claude")
    }
}

data class Asset(
    val id: Long,
    val kind: String,
    val name: String,
    val mime: String,
    val size: Long,
    val width: Int?,
    val height: Int?,
    val duration: Double?,
    val sha256: String,
    val thumb: String?,
    val url: String,
    val source: String,
    val orderId: Long?,
    val createdAt: String,
) {
    val isImage: Boolean get() = kind == "image" || mime.startsWith("image/", ignoreCase = true)
    val isVideo: Boolean get() = kind == "video" || mime.startsWith("video/", ignoreCase = true)
    val isAudio: Boolean get() = kind == "audio" || mime.startsWith("audio/", ignoreCase = true)
    val isText: Boolean get() = kind == "text" || mime.startsWith("text/", ignoreCase = true) || mime == "application/json"
    val canAttachToDraft: Boolean get() = kind == "image" || kind == "video"
}

data class SuggestionJob(
    val id: Long,
    val status: String,
    val suggestionIds: List<Long>,
    val error: String,
) {
    val isActive: Boolean get() = status == "queued" || status == "working"
}

data class Runner(
    val name: String,
    val agents: List<String>,
    val lastSeen: String,
)

data class ServerSettings(
    val ai: Boolean,
    val model: String,
    val cleanDays: Int? = null, // null on a server from before 0.2.0
    val trashDays: Int? = null,
)

data class TodayBoard(
    val day: String,
    val material: List<Material>,
    val suggestions: List<Suggestion>,
    val drafts: List<Draft>,
    val orders: List<Order>,
)

data class SignedUrl(
    val url: String,
    val expiresAt: String,
)

data class SyncResult(
    val source: Source,
    val count: Int,
)

data class TestSourceResult(
    val ok: Boolean,
    val days: Int,
)

data class StreamEvent(
    val type: String,
    val id: Long,
) {
    val isOrderEvent: Boolean get() = type.startsWith("order.")
}

object Parse {
    private fun JSONObject.str(k: String): String =
        if (isNull(k)) "" else optString(k, "")

    private fun JSONObject.strOrNull(k: String): String? =
        if (isNull(k)) null else optString(k, "").takeIf { it.isNotEmpty() }

    private fun JSONObject.longOrNull(k: String): Long? =
        if (isNull(k) || !has(k)) null else optLong(k)

    private fun JSONObject.intOrNull(k: String): Int? =
        if (isNull(k) || !has(k)) null else optInt(k)

    private fun JSONObject.dblOrNull(k: String): Double? {
        if (isNull(k) || !has(k)) return null
        val v = optDouble(k, Double.NaN)
        return if (v.isNaN() || v.isInfinite()) null else v
    }

    private fun strings(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            if (a.isNull(i)) null else a.optString(i, "")
        }
    }

    private fun longs(a: JSONArray?): List<Long> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            if (a.isNull(i)) null else a.optLong(i)
        }
    }

    private fun ints(a: JSONArray?): List<Int> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            if (a.isNull(i)) null else a.optInt(i)
        }
    }

    private fun bools(a: JSONArray?): List<Boolean> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            if (a.isNull(i)) null else a.optBoolean(i)
        }
    }

    private fun stringMap(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (o.isNull(k)) continue
            out[k] = o.opt(k)?.toString().orEmpty()
        }
        return out
    }

    fun health(o: JSONObject) = Health(o.str("app"), o.str("version"), o.optBoolean("ok"))

    fun authState(o: JSONObject) = AuthState(
        needsOwner = o.optBoolean("needs_owner"),
        registrationOpen = o.optBoolean("registration_open"),
    )

    fun user(o: JSONObject) = User(
        id = o.optLong("id"),
        email = o.str("email"),
        name = o.str("name"),
        role = o.str("role"),
        createdAt = o.str("created_at"),
    )

    fun source(o: JSONObject) = Source(
        id = o.optLong("id"),
        kind = o.str("kind"),
        name = o.str("name"),
        url = o.str("url"),
        keyLast4 = o.str("key_last4"),
        enabled = o.optBoolean("enabled", true),
        lastSync = o.strOrNull("last_sync"),
        lastError = o.str("last_error"),
    )

    fun sources(o: JSONObject): List<Source> {
        val a = o.optJSONArray("sources") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::source) }
    }

    fun material(o: JSONObject) = Material(
        id = o.optLong("id"),
        sourceId = o.optLong("source_id"),
        day = o.str("day"),
        kind = o.str("kind"),
        title = o.str("title"),
        text = o.str("text"),
        meta = stringMap(o.optJSONObject("meta")),
        ref = o.str("ref"),
        thumb = o.strOrNull("thumb"),
        project = o.str("project"),
        assetIds = longs(o.optJSONArray("asset_ids")),
        usedCount = o.optInt("used_count"),
    )

    fun materials(o: JSONObject): List<Material> {
        val a = o.optJSONArray("material") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::material) }
    }

    fun voice(o: JSONObject) = Voice(
        profile = o.str("profile"),
        language = o.str("language").ifBlank { "English" },
        maxEmoji = o.optInt("max_emoji", 1),
        hashtags = o.optBoolean("hashtags", false),
    )

    fun suggestion(o: JSONObject) = Suggestion(
        id = o.optLong("id"),
        day = o.str("day"),
        angle = o.str("angle"),
        text = o.str("text"),
        parts = strings(o.optJSONArray("parts")),
        why = o.str("why"),
        materialIds = longs(o.optJSONArray("material_ids")),
        mediaHint = o.str("media_hint"),
        score = o.dblOrNull("score") ?: 0.0,
        status = o.str("status"),
        model = o.str("model"),
        createdAt = o.str("created_at"),
    )

    fun suggestions(o: JSONObject): List<Suggestion> {
        val a = o.optJSONArray("suggestions") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::suggestion) }
    }

    fun revision(o: JSONObject) = Revision(
        text = o.str("text"),
        parts = strings(o.optJSONArray("parts")),
        at = o.str("at"),
    )

    fun postApp(o: JSONObject) = PostApp(o.optLong("id"), o.str("name"), o.strOrNull("icon"), o.optInt("drafts"))

    fun postApps(o: JSONObject): List<PostApp> {
        val a = o.optJSONArray("apps") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::postApp) }
    }

    private fun media(a: JSONArray?): List<Media> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Media(it.optLong("id"), it.str("kind"), it.str("name"), it.strOrNull("thumb"), it.dblOrNull("duration"))
        }
    }

    fun draft(o: JSONObject): Draft {
        val revArr = o.optJSONArray("revisions")
        val revs = if (revArr == null) emptyList() else (0 until revArr.length()).mapNotNull {
            revArr.optJSONObject(it)?.let(::revision)
        }
        val text = o.str("text")
        val parts = strings(o.optJSONArray("parts"))
        val effective = if (parts.isNotEmpty()) parts else listOf(text)
        val chars = ints(o.optJSONArray("chars")).ifEmpty { XCounter.counts(effective) }
        val over = bools(o.optJSONArray("over")).ifEmpty { chars.map { it > XCounter.LIMIT } }
        return Draft(
            id = o.optLong("id"),
            text = text,
            parts = parts,
            status = o.str("status").ifBlank { "draft" },
            assetIds = longs(o.optJSONArray("asset_ids")),
            materialIds = longs(o.optJSONArray("material_ids")),
            suggestionId = o.longOrNull("suggestion_id"),
            orderId = o.longOrNull("order_id"),
            plannedFor = o.strOrNull("planned_for"),
            postedAt = o.strOrNull("posted_at"),
            postedUrl = o.str("posted_url"),
            notes = o.str("notes"),
            revisions = revs,
            chars = chars,
            over = over,
            createdAt = o.str("created_at"),
            app = o.optJSONObject("app")?.let(::postApp),
            media = media(o.optJSONArray("media")),
            deletedAt = o.strOrNull("deleted_at"),
        )
    }

    fun drafts(o: JSONObject): List<Draft> {
        val a = o.optJSONArray("drafts") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::draft) }
    }

    fun orderSpec(o: JSONObject?): OrderSpec {
        if (o == null) return OrderSpec()
        return OrderSpec(
            size = o.strOrNull("size"),
            width = o.intOrNull("width"),
            height = o.intOrNull("height"),
            seconds = o.dblOrNull("seconds"),
            style = o.strOrNull("style"),
        )
    }

    fun orderNote(o: JSONObject) = OrderNote(
        at = o.str("at"),
        text = o.str("text"),
    )

    fun order(o: JSONObject): Order {
        val notesArr = o.optJSONArray("notes")
        val notes = if (notesArr == null) emptyList() else (0 until notesArr.length()).mapNotNull {
            notesArr.optJSONObject(it)?.let(::orderNote)
        }
        return Order(
            id = o.optLong("id"),
            kind = o.str("kind"),
            title = o.str("title"),
            brief = o.str("brief"),
            materialIds = longs(o.optJSONArray("material_ids")),
            spec = orderSpec(o.optJSONObject("spec")),
            agent = o.str("agent").ifBlank { "any" },
            status = o.str("status"),
            runner = o.str("runner"),
            leaseUntil = o.strOrNull("lease_until"),
            notes = notes,
            outputs = longs(o.optJSONArray("outputs")),
            draftId = o.longOrNull("draft_id"),
            createdAt = o.str("created_at"),
            finishedAt = o.strOrNull("finished_at"),
            summary = o.str("summary"),
            error = o.str("error"),
            attempts = o.optInt("attempts"),
        )
    }

    fun orders(o: JSONObject): List<Order> {
        val a = o.optJSONArray("orders") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::order) }
    }

    fun asset(o: JSONObject) = Asset(
        id = o.optLong("id"),
        kind = o.str("kind"),
        name = o.str("name"),
        mime = o.str("mime"),
        size = o.optLong("size"),
        width = o.intOrNull("width"),
        height = o.intOrNull("height"),
        duration = o.dblOrNull("duration"),
        sha256 = o.str("sha256"),
        thumb = o.strOrNull("thumb"),
        url = o.str("url"),
        source = o.str("source"),
        orderId = o.longOrNull("order_id"),
        createdAt = o.str("created_at"),
    )

    fun assets(o: JSONObject): List<Asset> {
        val a = o.optJSONArray("assets") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::asset) }
    }

    fun suggestionJob(o: JSONObject) = SuggestionJob(
        id = o.optLong("id"),
        status = o.str("status"),
        suggestionIds = longs(o.optJSONArray("suggestion_ids")),
        error = o.str("error"),
    )

    fun runners(o: JSONObject): List<Runner> {
        val a = o.optJSONArray("runners") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val r = a.optJSONObject(i) ?: return@mapNotNull null
            Runner(
                name = r.str("name"),
                agents = strings(r.optJSONArray("agents")),
                lastSeen = r.str("last_seen"),
            )
        }
    }

    fun settings(o: JSONObject) = ServerSettings(
        ai = o.optBoolean("ai"),
        model = o.str("model"),
        cleanDays = o.intOrNull("clean_days"),
        trashDays = o.intOrNull("trash_days"),
    )

    fun todayBoard(o: JSONObject) = TodayBoard(
        day = o.str("day"),
        material = materials(o),
        suggestions = suggestions(o),
        drafts = drafts(o),
        orders = orders(o),
    )

    fun signedUrl(o: JSONObject) = SignedUrl(
        url = o.str("url"),
        expiresAt = o.str("expires_at"),
    )

    fun syncResult(o: JSONObject) = SyncResult(
        source = source(o.optJSONObject("source") ?: JSONObject()),
        count = o.optInt("count"),
    )

    fun testSourceResult(o: JSONObject) = TestSourceResult(
        ok = o.optBoolean("ok"),
        days = o.optInt("days"),
    )

    fun streamEvent(data: String): StreamEvent? {
        val o = try { JSONObject(data) } catch (_: Exception) { return null }
        val type = o.str("type")
        if (type.isEmpty()) return null
        return StreamEvent(type = type, id = o.optLong("id"))
    }
}
