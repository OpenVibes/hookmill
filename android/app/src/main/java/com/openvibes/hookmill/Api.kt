package com.openvibes.hookmill

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message) {
    val signedOut: Boolean get() = code == 401
}

/** Hookmill JSON & media API (`/api/v1/...`), authenticated with Bearer session token. */
class Api(val base: String, private val token: String?) {

    private val cleanBase: String = base.trimEnd('/')

    private fun apiUrl(path: String): String = "$cleanBase/api/v1$path"

    /** Resolves server-relative URLs (such as `/api/v1/assets/3/thumb`) against [base]. */
    fun resolveUrl(relativeOrAbsolute: String): String {
        if (relativeOrAbsolute.startsWith("http://", ignoreCase = true) ||
            relativeOrAbsolute.startsWith("https://", ignoreCase = true)) {
            return relativeOrAbsolute
        }
        return if (relativeOrAbsolute.startsWith("/")) {
            "$cleanBase$relativeOrAbsolute"
        } else {
            "$cleanBase/$relativeOrAbsolute"
        }
    }

    fun authHeader(): String? = token?.let { "Bearer $it" }

    /**
     * OkHttpClient that attaches `Authorization: Bearer <token>` only to requests targeting
     * this Hookmill server's scheme, host, and port (used by Coil and Media3 ExoPlayer).
     */
    fun authedMediaClient(): OkHttpClient {
        val baseHttpUrl = cleanBase.toHttpUrlOrNull()
        return http.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val sameOrigin = baseHttpUrl != null &&
                    req.url.scheme == baseHttpUrl.scheme &&
                    req.url.host == baseHttpUrl.host &&
                    req.url.port == baseHttpUrl.port
                val next = if (sameOrigin && token != null && req.header("Authorization") == null) {
                    req.newBuilder().header("Authorization", "Bearer $token").build()
                } else {
                    req
                }
                chain.proceed(next)
            }
            .build()
    }

    private fun request(path: String, method: String, body: JSONObject?): Request {
        val b = Request.Builder().url(apiUrl(path)).header("Accept", "application/json")
        if (token != null) b.header("Authorization", "Bearer $token")
        val rb = when {
            body != null -> body.toString().toRequestBody(JSON)
            method == "GET" || method == "DELETE" -> null
            else -> ByteArray(0).toRequestBody(JSON)
        }
        return b.method(method, rb).build()
    }

    private suspend fun executeJson(req: Request, client: OkHttpClient = http): JSONObject = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val detail = try { JSONObject(text).opt("detail") } catch (_: Exception) { null }
                    val words = when (detail) {
                        is String -> detail
                        is JSONArray -> detail.optJSONObject(0)?.optString("msg")?.takeIf { it.isNotEmpty() }
                            ?: "Invalid request (${r.code})"
                        else -> when (r.code) {
                            401 -> "Signed out. Sign in again."
                            403 -> "Owner permission required."
                            404 -> "Not found on this server."
                            413 -> "File exceeds the server upload limit."
                            429 -> "Too many tries. Wait a few minutes."
                            503 -> "Upstream service unavailable."
                            else -> "The server answered ${r.code}"
                        }
                    }
                    throw ApiException(r.code, words)
                }
                if (text.isBlank()) JSONObject() else JSONObject(text)
            }
        } catch (e: ApiException) {
            throw e
        } catch (_: org.json.JSONException) {
            throw ApiException(0, "That address answered, but not like a Hookmill server")
        } catch (_: IOException) {
            throw ApiException(0, "Can't reach the server. Check the address or Tailscale.")
        }
    }

    private suspend fun call(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        client: OkHttpClient = http,
    ): JSONObject = executeJson(request(path, method, body), client)

    private fun q(v: Any): String = URLEncoder.encode(v.toString(), "UTF-8")

    // ---------------------------------------------------------------- account & workspace

    suspend fun health(): Health = Parse.health(call("/health", client = quick))
    suspend fun authState(): AuthState = Parse.authState(call("/auth/state", client = quick))

    suspend fun login(email: String, password: String, device: String): Pair<String, User> {
        val body = JSONObject().put("email", email).put("password", password).put("device", device)
        val o = call("/auth/login", "POST", body)
        return o.getString("token") to Parse.user(o.getJSONObject("user"))
    }

    suspend fun register(email: String, password: String, name: String): Pair<String, User> {
        val body = JSONObject().put("email", email).put("password", password)
        if (name.isNotBlank()) body.put("name", name)
        val o = call("/auth/register", "POST", body)
        return o.getString("token") to Parse.user(o.getJSONObject("user"))
    }

    suspend fun me(): User = Parse.user(call("/auth/me").getJSONObject("user"))

    suspend fun patchMe(name: String): User =
        Parse.user(call("/auth/me", "PATCH", JSONObject().put("name", name)).getJSONObject("user"))

    suspend fun logout() {
        call("/auth/logout", "POST", JSONObject())
    }

    suspend fun today(day: String? = null): TodayBoard {
        val p = if (!day.isNullOrBlank()) "/today?day=${q(day)}" else "/today"
        return Parse.todayBoard(call(p))
    }

    suspend fun voice(): Voice = Parse.voice(call("/voice"))

    suspend fun patchVoice(
        profile: String? = null,
        language: String? = null,
        maxEmoji: Int? = null,
        hashtags: Boolean? = null,
    ): Voice {
        val body = JSONObject()
        if (profile != null) body.put("profile", profile)
        if (language != null) body.put("language", language)
        if (maxEmoji != null) body.put("max_emoji", maxEmoji)
        if (hashtags != null) body.put("hashtags", hashtags)
        return Parse.voice(call("/voice", "PATCH", body))
    }

    suspend fun runners(): List<Runner> = Parse.runners(call("/runners"))

    suspend fun settings(): ServerSettings = Parse.settings(call("/settings"))

    // ---------------------------------------------------------------- sources, material & ideas

    suspend fun sources(): List<Source> = Parse.sources(call("/sources"))

    suspend fun syncSource(id: Long): SyncResult =
        Parse.syncResult(call("/sources/$id/sync", "POST", JSONObject(), client = slow))

    suspend fun testSource(id: Long): TestSourceResult =
        Parse.testSourceResult(call("/sources/$id/test", "POST", JSONObject(), client = slow))

    suspend fun material(
        day: String? = null,
        kind: String? = null,
        sourceId: Long? = null,
        project: String? = null,
        query: String? = null,
    ): List<Material> {
        val params = ArrayList<String>()
        if (!day.isNullOrBlank()) params += "day=${q(day)}"
        if (!kind.isNullOrBlank()) params += "kind=${q(kind)}"
        if (sourceId != null && sourceId > 0) params += "source_id=$sourceId"
        if (!project.isNullOrBlank()) params += "project=${q(project)}"
        if (!query.isNullOrBlank()) params += "q=${q(query)}"
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return Parse.materials(call("/material$suffix"))
    }

    suspend fun addMaterial(
        title: String,
        text: String,
        day: String? = null,
        project: String? = null,
    ): Material {
        val body = JSONObject().put("title", title).put("text", text)
        if (!day.isNullOrBlank()) body.put("day", day)
        if (!project.isNullOrBlank()) body.put("project", project)
        return Parse.material(call("/material", "POST", body))
    }

    suspend fun uploadMaterial(
        file: File,
        fileName: String,
        mimeType: String,
        day: String? = null,
        title: String? = null,
        project: String? = null,
    ): Material {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, file.asRequestBody(mimeType.toMediaTypeOrNull()))
        if (!day.isNullOrBlank()) mb.addFormDataPart("day", day)
        if (!title.isNullOrBlank()) mb.addFormDataPart("title", title)
        if (!project.isNullOrBlank()) mb.addFormDataPart("project", project)
        val req = Request.Builder()
            .url(apiUrl("/material/upload"))
            .header("Accept", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .post(mb.build())
            .build()
        return Parse.material(executeJson(req, client = slow))
    }

    suspend fun suggestions(day: String? = null, status: String? = null): List<Suggestion> {
        val params = ArrayList<String>()
        if (!day.isNullOrBlank()) params += "day=${q(day)}"
        if (!status.isNullOrBlank()) params += "status=${q(status)}"
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return Parse.suggestions(call("/suggestions$suffix"))
    }

    suspend fun generateSuggestions(
        day: String? = null,
        count: Int? = null,
        angle: String? = null,
    ): SuggestionJob {
        val body = JSONObject()
        if (!day.isNullOrBlank()) body.put("day", day)
        if (count != null) body.put("count", count)
        if (!angle.isNullOrBlank()) body.put("angle", angle)
        return Parse.suggestionJob(call("/suggestions/generate", "POST", body, client = slow))
    }

    suspend fun suggestionJob(id: Long): SuggestionJob =
        Parse.suggestionJob(call("/suggestions/jobs/$id"))

    suspend fun keepSuggestion(id: Long): Draft =
        Parse.draft(call("/suggestions/$id/keep", "POST", JSONObject()))

    suspend fun dismissSuggestion(id: Long): Suggestion =
        Parse.suggestion(call("/suggestions/$id/dismiss", "POST", JSONObject()))

    // ---------------------------------------------------------------- drafts

    suspend fun trashedDrafts(): List<Draft> = Parse.drafts(call("/drafts?trash=true")).filter { it.deletedAt != null }

    private fun ids(ids: List<Long>) = JSONObject().put("ids", JSONArray(ids))

    suspend fun trashDrafts(list: List<Long>) {
        call("/drafts/trash", "POST", ids(list))
    }

    suspend fun untrashDrafts(list: List<Long>) {
        call("/drafts/untrash", "POST", ids(list))
    }

    suspend fun purgeDrafts(list: List<Long>) {
        call("/drafts/purge", "POST", ids(list))
    }

    suspend fun apps(): List<PostApp> = Parse.postApps(call("/apps"))

    suspend fun setDraftApp(id: Long, appId: Long?): Draft =
        Parse.draft(call("/drafts/$id", "PATCH", JSONObject().put("app_id", appId ?: JSONObject.NULL)))

    suspend fun addApp(name: String): PostApp = Parse.postApp(call("/apps", "POST", JSONObject().put("name", name)))

    suspend fun patchSettings(key: String, days: Int): ServerSettings =
        Parse.settings(call("/settings", "PATCH", JSONObject().put(key, days)))

    suspend fun drafts(status: String? = null): List<Draft> {
        val p = if (!status.isNullOrBlank()) "/drafts?status=${q(status)}" else "/drafts"
        return Parse.drafts(call(p))
    }

    suspend fun draft(id: Long): Draft = Parse.draft(call("/drafts/$id"))

    suspend fun createDraft(
        text: String = "",
        parts: List<String> = emptyList(),
        assetIds: List<Long> = emptyList(),
        materialIds: List<Long> = emptyList(),
        status: String = "draft",
        plannedFor: String? = null,
        notes: String = "",
    ): Draft {
        val body = JSONObject()
            .put("text", text)
            .put("parts", JSONArray(parts))
            .put("asset_ids", JSONArray(assetIds))
            .put("material_ids", JSONArray(materialIds))
            .put("status", status)
            .put("notes", notes)
        if (!plannedFor.isNullOrBlank()) body.put("planned_for", plannedFor)
        return Parse.draft(call("/drafts", "POST", body))
    }

    suspend fun patchDraft(
        id: Long,
        text: String? = null,
        parts: List<String>? = null,
        assetIds: List<Long>? = null,
        materialIds: List<Long>? = null,
        status: String? = null,
        plannedFor: String? = null,
        clearPlannedFor: Boolean = false,
        postedUrl: String? = null,
        notes: String? = null,
    ): Draft {
        val body = JSONObject()
        if (text != null) body.put("text", text)
        if (parts != null) body.put("parts", JSONArray(parts))
        if (assetIds != null) body.put("asset_ids", JSONArray(assetIds))
        if (materialIds != null) body.put("material_ids", JSONArray(materialIds))
        if (status != null) body.put("status", status)
        if (clearPlannedFor) body.put("planned_for", JSONObject.NULL)
        else if (plannedFor != null) body.put("planned_for", if (plannedFor.isBlank()) JSONObject.NULL else plannedFor)
        if (postedUrl != null) body.put("posted_url", postedUrl)
        if (notes != null) body.put("notes", notes)
        return Parse.draft(call("/drafts/$id", "PATCH", body))
    }

    suspend fun restoreDraft(id: Long, index: Int): Draft =
        Parse.draft(call("/drafts/$id/restore", "POST", JSONObject().put("index", index)))

    // ---------------------------------------------------------------- orders

    suspend fun orders(status: String? = null): List<Order> {
        val p = if (!status.isNullOrBlank()) "/orders?status=${q(status)}" else "/orders"
        return Parse.orders(call(p))
    }

    suspend fun order(id: Long): Order = Parse.order(call("/orders/$id"))

    suspend fun createOrder(
        kind: String,
        title: String,
        brief: String,
        materialIds: List<Long> = emptyList(),
        spec: OrderSpec = OrderSpec(),
        agent: String = "any",
        draftId: Long? = null,
    ): Order {
        val body = JSONObject()
            .put("kind", kind)
            .put("title", title)
            .put("brief", brief)
            .put("material_ids", JSONArray(materialIds))
            .put("spec", spec.toJson())
            .put("agent", agent)
        if (draftId != null && draftId > 0) body.put("draft_id", draftId)
        return Parse.order(call("/orders", "POST", body))
    }

    suspend fun cancelOrder(id: Long): Order =
        Parse.order(call("/orders/$id/cancel", "POST", JSONObject()))

    suspend fun rerunOrder(id: Long): Order =
        Parse.order(call("/orders/$id/rerun", "POST", JSONObject()))

    // ---------------------------------------------------------------- assets & downloads

    suspend fun assets(kind: String? = null, orderId: Long? = null): List<Asset> {
        val params = ArrayList<String>()
        if (!kind.isNullOrBlank()) params += "kind=${q(kind)}"
        if (orderId != null && orderId > 0) params += "order_id=$orderId"
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return Parse.assets(call("/assets$suffix"))
    }

    suspend fun asset(id: Long): Asset = Parse.asset(call("/assets/$id"))

    suspend fun signedAsset(id: Long): SignedUrl = Parse.signedUrl(call("/assets/$id/signed"))

    suspend fun uploadAsset(file: File, fileName: String, mimeType: String): Asset {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, file.asRequestBody(mimeType.toMediaTypeOrNull()))
            .build()
        val req = Request.Builder()
            .url(apiUrl("/assets"))
            .header("Accept", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .post(mb)
            .build()
        return Parse.asset(executeJson(req, client = slow))
    }

    suspend fun downloadBytes(relativeOrFullUrl: String, maxBytes: Long = 16L shl 20): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(resolveUrl(relativeOrFullUrl))
            .header("Accept", "*/*")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .get()
            .build()
        try {
            slow.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw ApiException(r.code, "Couldn't download file (${r.code})")
                val body = r.body ?: throw ApiException(0, "Empty response")
                if (body.contentLength() > maxBytes) throw ApiException(0, "File too large to load into memory")
                body.bytes()
            }
        } catch (e: ApiException) {
            throw e
        } catch (_: IOException) {
            throw ApiException(0, "Can't reach the server")
        }
    }

    suspend fun downloadToFile(relativeOrFullUrl: String, dest: File): File = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()
        val req = Request.Builder()
            .url(resolveUrl(relativeOrFullUrl))
            .header("Accept", "*/*")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .get()
            .build()
        try {
            slow.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw ApiException(r.code, "Download failed (${r.code})")
                val body = r.body ?: throw ApiException(0, "Empty file")
                body.byteStream().use { input ->
                    dest.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
            dest
        } catch (e: ApiException) {
            throw e
        } catch (_: IOException) {
            throw ApiException(0, "Can't reach the server")
        }
    }

    // ---------------------------------------------------------------- SSE stream

    fun stream(): Call = streaming.newCall(
        request("/stream", "GET", null).newBuilder().header("Accept", "text/event-stream").build()
    )

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
        private val quick = http.newBuilder().readTimeout(8, TimeUnit.SECONDS).build()
        private val slow = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        /** Server sends keep-alive every 15s; 45s of silence means the stream dropped. */
        private val streaming = http.newBuilder().readTimeout(45, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

        fun device(model: String): String = "Android · ${model.ifBlank { "phone" }}"
    }
}
