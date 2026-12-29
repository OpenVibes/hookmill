package com.openvibes.hookmill

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call

sealed class Screen {
    data class SignIn(val askNotifications: Boolean = false) : Screen()
    data object Today : Screen()
    data object Drafts : Screen()
    data class DraftEditor(val id: Long) : Screen() // 0L = new draft
    data object Orders : Screen()
    data class OrderDetail(val id: Long) : Screen()
    data object Assets : Screen()
    data class AssetViewer(val id: Long) : Screen()
    data class MaterialScreen(val initialDay: String = "") : Screen()
    data object VoiceScreen : Screen()
    data object SourcesScreen : Screen()
    data object SettingsScreen : Screen()
}

data class ToastMessage(val text: String, val action: String = "", val run: () -> Unit = {})

data class NewOrderSeed(
    val kind: String = "poster",
    val title: String = "",
    val brief: String = "",
    val size: String = "x-post",
    val materialIds: List<Long> = emptyList(),
    val draftId: Long? = null,
)

data class IncomingSharePayload(
    val title: String,
    val text: String,
    val day: String,
    val uris: List<Uri>,
)

class AppModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    val stack = mutableStateListOf<Screen>()
    var toast by mutableStateOf<ToastMessage?>(null)

    // Today state
    var selectedDay by mutableStateOf(todayUtc())
    var serverToday by mutableStateOf(todayUtc())
    var todayBoard by mutableStateOf<TodayBoard?>(null)
    var loadingToday by mutableStateOf(false)
    var todayError by mutableStateOf<String?>(null)
    var generatingIdeas by mutableStateOf(false)
    var activeGenerationJobId by mutableStateOf(0L)

    // Drafts state
    var draftsTab by mutableStateOf(PostTab.TO_POST)
    var draftsApp by mutableStateOf<Long?>(null) // only this app's posts
    var trash by mutableStateOf<List<Draft>>(emptyList())
    var apps by mutableStateOf<List<PostApp>>(emptyList())
    var prefs by mutableStateOf<ServerSettings?>(null)
    var trashFailed by mutableStateOf(0)
    var drafts by mutableStateOf<List<Draft>>(emptyList())
    var loadingDrafts by mutableStateOf(false)
    var draftsError by mutableStateOf<String?>(null)
    val draftDetails = mutableStateMapOf<Long, Draft>()
    var loadingDraftDetail by mutableStateOf(false)

    // Orders state
    var ordersFilter by mutableStateOf("") // "" | "active" | "done" | "failed"
    var orders by mutableStateOf<List<Order>>(emptyList())
    var loadingOrders by mutableStateOf(false)
    var ordersError by mutableStateOf<String?>(null)
    val orderDetails = mutableStateMapOf<Long, Order>()
    val orderAssets = mutableStateMapOf<Long, List<Asset>>()
    var loadingOrderDetail by mutableStateOf(false)

    // Assets state
    var assetsKindFilter by mutableStateOf("") // "" | image | video | audio | text | file
    var assets by mutableStateOf<List<Asset>>(emptyList())
    var loadingAssets by mutableStateOf(false)
    var assetsError by mutableStateOf<String?>(null)
    val assetDetails = mutableStateMapOf<Long, Asset>()
    var uploadingAsset by mutableStateOf(false)

    // Material, Voice, Sources, Runners
    var allMaterial by mutableStateOf<List<Material>>(emptyList())
    var loadingMaterial by mutableStateOf(false)
    var materialError by mutableStateOf<String?>(null)

    var voice by mutableStateOf<Voice?>(null)
    var loadingVoice by mutableStateOf(false)
    var voiceError by mutableStateOf<String?>(null)

    var sources by mutableStateOf<List<Source>>(emptyList())
    var loadingSources by mutableStateOf(false)
    var sourcesError by mutableStateOf<String?>(null)
    var syncingSourceId by mutableStateOf(0L)

    var runners by mutableStateOf<List<Runner>>(emptyList())

    // Global sheets
    var newOrderSeed by mutableStateOf<NewOrderSeed?>(null)
    var incomingShare by mutableStateOf<IncomingSharePayload?>(null)
    var savingIncomingShare by mutableStateOf(false)

    // Settings toggles
    var liveMode by mutableStateOf(store.live)
    var notifyOrders by mutableStateOf(store.notifyOrders)
    var notifyIdeas by mutableStateOf(store.notifyIdeas)

    // Authenticated Coil ImageLoader
    private var cachedLoaderKey: String = ""
    private var cachedImageLoader: ImageLoader? = null

    fun imageLoader(): ImageLoader {
        val app = getApplication<Application>()
        val key = "${store.server}|${store.token.orEmpty()}"
        val current = cachedImageLoader
        if (current != null && cachedLoaderKey == key) return current
        val api = store.api()
        val loader = ImageLoader.Builder(app)
            .apply {
                if (api != null) okHttpClient { api.authedMediaClient() }
            }
            .crossfade(true)
            .build()
        cachedLoaderKey = key
        cachedImageLoader = loader
        return loader
    }

    private var foregroundStreamJob: Job? = null
    @Volatile private var foregroundStreamCall: Call? = null

    val screen: Screen
        get() = stack.lastOrNull() ?: if (store.signedIn) Screen.Drafts else Screen.SignIn()

    val activeOrdersCount: Int
        get() = orders.count { it.isActive }

    init {
        if (store.signedIn) {
            stack += Screen.Drafts
            bootstrapSignedIn(syncToServerToday = true)
        } else {
            stack += Screen.SignIn()
        }

        viewModelScope.launch {
            Bus.events.collect { ev -> handleStreamEvent(ev) }
        }
        viewModelScope.launch {
            Bus.refresh.collect {
                if (!store.signedIn) return@collect
                refreshOrders(silent = true)
                if (screen is Screen.Today) refreshToday(silent = true)
            }
        }
    }

    fun bootstrapSignedIn(syncToServerToday: Boolean = false) {
        refreshToday(day = if (syncToServerToday) null else selectedDay, silent = false)
        refreshDrafts(silent = true)
        refreshOrders(silent = true)
        refreshAssets(silent = true)
        loadPrefs()
        startForegroundStream()
    }

    /** Keeps SSE open while the app is alive in process (unless LiveService already holds it). */
    fun startForegroundStream() {
        if (!store.signedIn) return
        if (foregroundStreamJob?.isActive == true) return
        foregroundStreamJob = viewModelScope.launch(Dispatchers.IO) {
            var failures = 0
            while (isActive) {
                if (!store.signedIn) break
                if (LiveService.running.value) {
                    delay(3000)
                    continue
                }
                val api = store.api() ?: break
                var signedOut = false
                try {
                    val call = api.stream()
                    foregroundStreamCall = call
                    call.execute().use { resp ->
                        if (resp.code == 401) {
                            signedOut = true
                        } else if (resp.isSuccessful) {
                            failures = 0
                            val source = resp.body?.source()
                            val parser = SseParser()
                            while (isActive && source != null && !LiveService.running.value) {
                                val line = source.readUtf8Line() ?: break
                                val frame = parser.line(line) ?: continue
                                val ev = Parse.streamEvent(frame.second) ?: continue
                                Bus.emit(ev)
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    foregroundStreamCall = null
                }
                if (signedOut) {
                    launch(Dispatchers.Main) { forceSignOut("Signed out. Please sign in again.") }
                    break
                }
                failures++
                delay(backoff(failures) * 1000L)
            }
        }
    }

    private fun stopForegroundStream() {
        foregroundStreamCall?.cancel()
        foregroundStreamJob?.cancel()
        foregroundStreamJob = null
    }

    override fun onCleared() {
        stopForegroundStream()
        super.onCleared()
    }

    // ---------------------------------------------------------------- navigation

    fun goRoot(s: Screen) {
        stack.clear()
        stack += s
        syncForegroundTracking()
    }

    fun open(s: Screen) {
        if (stack.lastOrNull() == s) return
        stack += s
        syncForegroundTracking()
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        syncForegroundTracking()
        return true
    }

    fun syncForegroundTracking(resumed: Boolean = true) {
        if (!resumed) {
            Store.openOrderId = 0L
            Store.viewingTodayInForeground = false
            return
        }
        val s = screen
        Store.openOrderId = if (s is Screen.OrderDetail) s.id else 0L
        Store.viewingTodayInForeground = s is Screen.Today
    }

    fun switchTab(tab: Screen) {
        goRoot(tab)
        when (tab) {
            is Screen.Today -> refreshToday(day = selectedDay, silent = todayBoard != null)
            is Screen.Drafts -> {
                refreshDrafts(silent = drafts.isNotEmpty())
                if (assets.isEmpty()) refreshAssets(silent = true)
                loadPrefs()
            }
            is Screen.Orders -> refreshOrders(silent = orders.isNotEmpty())
            is Screen.Assets -> refreshAssets(silent = assets.isNotEmpty())
            else -> {}
        }
    }

    fun openDraft(id: Long) {
        open(Screen.DraftEditor(id))
        if (assets.isEmpty()) refreshAssets(silent = true)
        if (id > 0L) loadDraftDetail(id)
    }

    fun openOrder(id: Long) {
        open(Screen.OrderDetail(id))
        Notify.cancelOrder(getApplication(), id)
        loadOrderDetail(id)
    }

    fun openAsset(id: Long) {
        open(Screen.AssetViewer(id))
        loadAssetDetail(id)
        if (drafts.isEmpty()) refreshDrafts(silent = true)
    }

    fun openNewOrder(seed: NewOrderSeed = NewOrderSeed()) {
        newOrderSeed = seed
        if (allMaterial.isEmpty()) refreshMaterial(silent = true)
    }

    fun say(text: String, action: String = "", run: () -> Unit = {}) {
        val mine = ToastMessage(text, action, run)
        toast = mine
        viewModelScope.launch {
            delay(if (action.isEmpty()) 3200 else 6500)
            if (toast === mine) toast = null
        }
    }

    fun api(): Api? = store.api()

    fun onApiError(e: ApiException): String {
        if (e.signedOut) {
            forceSignOut("Signed out. Please sign in again.")
        }
        return e.message ?: "Something went wrong"
    }

    // ---------------------------------------------------------------- auth

    fun completeSignIn(server: String, token: String, user: User, skipNotificationsStep: Boolean = false) {
        val app = getApplication<Application>()
        store.server = server
        store.token = token
        store.email = user.email
        store.name = user.name
        store.role = user.role
        store.resetTracker()
        cachedImageLoader?.shutdown()
        cachedImageLoader = null
        PollWorker.schedule(app)
        LiveService.apply(app)
        // Seed order tracker so existing done/failed orders do not fire notifications.
        viewModelScope.launch { OrderWatcher.poll(app) }

        val shouldAsk = !skipNotificationsStep &&
            Build.VERSION.SDK_INT >= 33 &&
            !Notify.allowed(app) &&
            !store.askedNotifications
        if (shouldAsk) {
            goRoot(Screen.SignIn(askNotifications = true))
        } else {
            goRoot(Screen.Drafts)
            bootstrapSignedIn(syncToServerToday = true)
        }
    }

    fun finishNotificationsStep() {
        store.askedNotifications = true
        goRoot(Screen.Drafts)
        bootstrapSignedIn(syncToServerToday = true)
    }

    fun signOut() {
        val app = getApplication<Application>()
        val api = store.api()
        viewModelScope.launch {
            try { api?.logout() } catch (_: Exception) {}
        }
        forceSignOut("Signed out")
        PollWorker.cancel(app)
        LiveService.apply(app)
    }

    private fun forceSignOut(reason: String) {
        val app = getApplication<Application>()
        stopForegroundStream()
        store.signOut()
        cachedImageLoader?.shutdown()
        cachedImageLoader = null
        liveMode = false
        PollWorker.cancel(app)
        LiveService.apply(app)
        todayBoard = null
        drafts = emptyList()
        trash = emptyList()
        apps = emptyList()
        draftsApp = null
        prefs = null
        draftDetails.clear()
        orders = emptyList()
        orderDetails.clear()
        orderAssets.clear()
        assets = emptyList()
        assetDetails.clear()
        allMaterial = emptyList()
        voice = null
        sources = emptyList()
        runners = emptyList()
        newOrderSeed = null
        goRoot(Screen.SignIn())
        if (reason.isNotEmpty()) say(reason)
    }

    // ---------------------------------------------------------------- settings

    fun setLive(on: Boolean) {
        val app = getApplication<Application>()
        store.live = on
        liveMode = on
        LiveService.apply(app)
        if (!on) startForegroundStream()
    }

    fun setNotifyOrdersPref(on: Boolean) {
        store.notifyOrders = on
        notifyOrders = on
    }

    fun setNotifyIdeasPref(on: Boolean) {
        store.notifyIdeas = on
        notifyIdeas = on
    }

    // ---------------------------------------------------------------- Today & Ideas

    fun selectDayAndReload(day: String) {
        selectedDay = day
        refreshToday(day = day, silent = false)
    }

    fun refreshToday(day: String? = selectedDay, silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingToday = true
        todayError = null
        viewModelScope.launch {
            try {
                val board = api.today(day)
                todayBoard = board
                if (day == null) {
                    serverToday = board.day
                }
                selectedDay = board.day
            } catch (e: ApiException) {
                todayError = onApiError(e)
            } finally {
                loadingToday = false
            }
        }
    }

    fun generateIdeas(day: String = selectedDay, count: Int? = null, angle: String? = null, onDone: ((List<Long>) -> Unit)? = null) {
        val api = store.api() ?: return
        if (generatingIdeas) return
        generatingIdeas = true
        viewModelScope.launch {
            try {
                var job = api.generateSuggestions(day = day, count = count, angle = angle)
                activeGenerationJobId = job.id
                var polls = 0
                while (job.isActive && polls < 180) {
                    delay(500)
                    job = api.suggestionJob(job.id)
                    polls++
                }
                if (job.status == "failed") {
                    say(job.error.ifBlank { "Idea generation failed" })
                } else {
                    val n = job.suggestionIds.size
                    say(if (n > 0) "$n ideas ready" else "Add material for this day first.")
                    refreshToday(day = day, silent = true)
                    onDone?.invoke(job.suggestionIds)
                }
            } catch (e: ApiException) {
                say(onApiError(e))
            } finally {
                generatingIdeas = false
                activeGenerationJobId = 0L
            }
        }
    }

    fun keepSuggestion(s: Suggestion) {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                val draft = api.keepSuggestion(s.id)
                draftDetails[draft.id] = draft
                upsertDraft(draft)
                todayBoard = todayBoard?.let { b ->
                    b.copy(suggestions = b.suggestions.map { if (it.id == s.id) it.copy(status = "kept") else it })
                }
                openDraft(draft.id)
            } catch (e: ApiException) {
                say(onApiError(e))
            }
        }
    }

    fun dismissSuggestion(s: Suggestion) {
        val api = store.api() ?: return
        // Optimistic update so swipe feels snappy
        val prevBoard = todayBoard
        todayBoard = prevBoard?.copy(
            suggestions = prevBoard.suggestions.map { if (it.id == s.id) it.copy(status = "dismissed") else it }
        )
        viewModelScope.launch {
            try {
                api.dismissSuggestion(s.id)
            } catch (e: ApiException) {
                todayBoard = prevBoard
                say(onApiError(e))
            }
        }
    }

    // ---------------------------------------------------------------- Drafts

    fun refreshDrafts(silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingDrafts = true
        draftsError = null
        viewModelScope.launch {
            try {
                val list = api.drafts()
                drafts = list
                list.forEach { draftDetails[it.id] = it }
                // A server from before 0.2.0 has neither a trash nor apps.
                trash = try { api.trashedDrafts() } catch (_: ApiException) { emptyList() }
                apps = try { api.apps() } catch (_: ApiException) { emptyList() }
            } catch (e: ApiException) {
                draftsError = onApiError(e)
            } finally {
                loadingDrafts = false
            }
        }
    }

    fun loadDraftDetail(id: Long, silent: Boolean = false) {
        if (id <= 0L) return
        val api = store.api() ?: return
        if (!silent && draftDetails[id] == null) loadingDraftDetail = true
        viewModelScope.launch {
            try {
                val d = api.draft(id)
                draftDetails[id] = d
                upsertDraft(d)
            } catch (e: ApiException) {
                say(onApiError(e))
            } finally {
                loadingDraftDetail = false
            }
        }
    }

    fun completeDraft(d: Draft, on: Boolean) {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                val saved = api.patchDraft(d.id, status = if (on) "posted" else "draft")
                delay(260) // long enough to see the tick
                upsertDraft(saved)
                say(if (on) "Completed" else "Back in To post", "Undo") {
                    viewModelScope.launch {
                        try {
                            upsertDraft(api.patchDraft(d.id, status = d.status))
                        } catch (e: ApiException) {
                            say(onApiError(e))
                        }
                    }
                }
            } catch (e: ApiException) {
                say(onApiError(e))
                refreshDrafts(silent = true)
            }
        }
    }

    fun trashDrafts(ids: List<Long>, then: () -> Unit = {}) = change(then) { api ->
        api.trashDrafts(ids)
        val at = java.time.Instant.now().toString()
        trash = drafts.filter { it.id in ids }.map { it.copy(deletedAt = at) } + trash
        drafts = drafts.filterNot { it.id in ids }
        say(if (ids.size == 1) "In the trash" else "${ids.size} posts in the trash", "Undo") { restoreDrafts(ids) }
    }

    fun restoreDrafts(ids: List<Long>) = change { api ->
        api.untrashDrafts(ids)
        drafts = trash.filter { it.id in ids }.map { it.copy(deletedAt = null) } + drafts
        trash = trash.filterNot { it.id in ids }
    }

    fun purgeDrafts(ids: List<Long>) = change { api ->
        api.purgeDrafts(ids)
        trash = trash.filterNot { it.id in ids }
        say(if (ids.size == 1) "Deleted for good" else "${ids.size} posts deleted for good")
    }

    fun loadPrefs() = change(quiet = true) { api -> prefs = api.settings() }

    fun setDays(key: String, days: Int) = change { api ->
        prefs = api.patchSettings(key, days)
        refreshDrafts(silent = true)
        say("Saved")
    }

    private fun change(then: () -> Unit = {}, quiet: Boolean = false, block: suspend (Api) -> Unit) {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                block(api)
                then()
            } catch (e: ApiException) {
                val words = onApiError(e)
                if (!quiet) say(words)
                trashFailed++
            }
        }
    }

    fun upsertDraft(d: Draft) {
        draftDetails[d.id] = d
        val idx = drafts.indexOfFirst { it.id == d.id }
        drafts = if (idx >= 0) {
            drafts.toMutableList().also { it[idx] = d }
        } else {
            listOf(d) + drafts
        }
    }

    // ---------------------------------------------------------------- Orders

    fun refreshOrders(silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingOrders = true
        ordersError = null
        viewModelScope.launch {
            try {
                val list = api.orders()
                orders = list
                list.forEach { orderDetails[it.id] = it }
            } catch (e: ApiException) {
                ordersError = onApiError(e)
            } finally {
                loadingOrders = false
            }
        }
    }

    fun loadOrderDetail(id: Long, silent: Boolean = false) {
        if (id <= 0L) return
        val api = store.api() ?: return
        if (!silent && orderDetails[id] == null) loadingOrderDetail = true
        viewModelScope.launch {
            try {
                val o = api.order(id)
                orderDetails[id] = o
                upsertOrder(o)
                val outs = api.assets(orderId = id)
                orderAssets[id] = outs
                outs.forEach { assetDetails[it.id] = it }
            } catch (e: ApiException) {
                if (!silent) say(onApiError(e))
            } finally {
                loadingOrderDetail = false
            }
        }
    }

    fun upsertOrder(o: Order) {
        orderDetails[o.id] = o
        val idx = orders.indexOfFirst { it.id == o.id }
        orders = if (idx >= 0) {
            orders.toMutableList().also { it[idx] = o }
        } else {
            listOf(o) + orders
        }
    }

    fun cancelOrder(id: Long) {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                val updated = api.cancelOrder(id)
                upsertOrder(updated)
                say("Order cancelled")
            } catch (e: ApiException) {
                say(onApiError(e))
            }
        }
    }

    fun rerunOrder(id: Long) {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                val created = api.rerunOrder(id)
                upsertOrder(created)
                say("Order queued")
                openOrder(created.id)
            } catch (e: ApiException) {
                say(onApiError(e))
            }
        }
    }

    // ---------------------------------------------------------------- Assets

    fun refreshAssets(silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingAssets = true
        assetsError = null
        viewModelScope.launch {
            try {
                val list = api.assets()
                assets = list
                list.forEach { assetDetails[it.id] = it }
            } catch (e: ApiException) {
                assetsError = onApiError(e)
            } finally {
                loadingAssets = false
            }
        }
    }

    fun loadAssetDetail(id: Long) {
        if (id <= 0L) return
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                val a = api.asset(id)
                assetDetails[id] = a
                val idx = assets.indexOfFirst { it.id == id }
                assets = if (idx >= 0) assets.toMutableList().also { it[idx] = a } else listOf(a) + assets
            } catch (e: ApiException) {
                say(onApiError(e))
            }
        }
    }

    fun uploadAssetsFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val api = store.api() ?: return
        val app = getApplication<Application>()
        uploadingAsset = true
        viewModelScope.launch {
            var uploadedCount = 0
            try {
                for (uri in uris) {
                    val staged = MediaStoreHelper.stageUri(app, uri)
                    try {
                        val created = api.uploadAsset(staged.file, staged.fileName, staged.mimeType)
                        assetDetails[created.id] = created
                        uploadedCount++
                    } finally {
                        staged.file.delete()
                    }
                }
                refreshAssets(silent = true)
                say(if (uploadedCount == 1) "Asset uploaded" else "$uploadedCount assets uploaded")
            } catch (e: ApiException) {
                say(onApiError(e))
            } finally {
                uploadingAsset = false
            }
        }
    }

    // ---------------------------------------------------------------- Material, Voice, Sources, Runners

    fun refreshMaterial(day: String? = null, silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingMaterial = true
        materialError = null
        viewModelScope.launch {
            try {
                allMaterial = api.material(day = day?.takeIf { it.isNotBlank() })
            } catch (e: ApiException) {
                materialError = onApiError(e)
            } finally {
                loadingMaterial = false
            }
        }
    }

    fun uploadMaterialFromUris(uris: List<Uri>, day: String, title: String = "") {
        if (uris.isEmpty()) return
        val api = store.api() ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                for (uri in uris) {
                    val staged = MediaStoreHelper.stageUri(app, uri)
                    try {
                        api.uploadMaterial(
                            file = staged.file,
                            fileName = staged.fileName,
                            mimeType = staged.mimeType,
                            day = day.ifBlank { null },
                            title = title.ifBlank { null },
                        )
                    } finally {
                        staged.file.delete()
                    }
                }
                refreshMaterial(silent = true)
                if (day == selectedDay || day.isBlank()) refreshToday(day = selectedDay, silent = true)
                say("Material uploaded")
            } catch (e: ApiException) {
                say(onApiError(e))
            }
        }
    }

    fun submitIncomingShare(title: String, text: String, day: String, uris: List<Uri>) {
        val api = store.api() ?: run {
            say("Sign in first to save shared material")
            return
        }
        val cleanTitle = title.trim().ifBlank { "Shared note" }
        val cleanDay = day.trim().ifBlank { todayUtc() }
        val app = getApplication<Application>()
        savingIncomingShare = true
        viewModelScope.launch {
            try {
                if (uris.isEmpty()) {
                    api.addMaterial(title = cleanTitle, text = text.trim(), day = cleanDay)
                    say("Saved to material")
                } else {
                    for ((index, uri) in uris.withIndex()) {
                        val staged = MediaStoreHelper.stageUri(app, uri)
                        try {
                            val itemTitle = if (uris.size == 1) cleanTitle else "$cleanTitle (${index + 1})"
                            api.uploadMaterial(
                                file = staged.file,
                                fileName = staged.fileName,
                                mimeType = staged.mimeType,
                                day = cleanDay,
                                title = itemTitle,
                            )
                        } finally {
                            staged.file.delete()
                        }
                    }
                    if (text.isNotBlank()) {
                        api.addMaterial(title = cleanTitle, text = text.trim(), day = cleanDay)
                    }
                    say("Uploaded to material")
                }
                incomingShare = null
                refreshMaterial(silent = true)
                if (cleanDay == selectedDay) refreshToday(day = selectedDay, silent = true)
            } catch (e: ApiException) {
                say(onApiError(e))
            } finally {
                savingIncomingShare = false
            }
        }
    }

    fun refreshVoice(silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingVoice = true
        voiceError = null
        viewModelScope.launch {
            try {
                voice = api.voice()
            } catch (e: ApiException) {
                voiceError = onApiError(e)
            } finally {
                loadingVoice = false
            }
        }
    }

    fun refreshSources(silent: Boolean = false) {
        val api = store.api() ?: return
        if (!silent) loadingSources = true
        sourcesError = null
        viewModelScope.launch {
            try {
                sources = api.sources()
            } catch (e: ApiException) {
                sourcesError = onApiError(e)
            } finally {
                loadingSources = false
            }
        }
    }

    fun syncSourceNow(sourceId: Long) {
        val api = store.api() ?: return
        syncingSourceId = sourceId
        viewModelScope.launch {
            try {
                val res = api.syncSource(sourceId)
                sources = sources.map { if (it.id == sourceId) res.source else it }
                say("${res.count} material items processed")
                refreshToday(day = selectedDay, silent = true)
            } catch (e: ApiException) {
                say(onApiError(e))
            } finally {
                syncingSourceId = 0L
            }
        }
    }

    fun refreshRunners() {
        val api = store.api() ?: return
        viewModelScope.launch {
            try {
                runners = api.runners()
            } catch (_: ApiException) {
            }
        }
    }

    // ---------------------------------------------------------------- SSE event dispatch

    private fun handleStreamEvent(ev: StreamEvent) {
        when {
            ev.isOrderEvent -> {
                refreshOrders(silent = true)
                if (orderDetails.containsKey(ev.id) || (screen as? Screen.OrderDetail)?.id == ev.id) {
                    loadOrderDetail(ev.id, silent = true)
                }
                if (ev.type == "order.done" || ev.type == "order.output") {
                    refreshAssets(silent = true)
                    refreshDrafts(silent = true)
                }
                if (screen is Screen.Today) refreshToday(day = selectedDay, silent = true)
            }
            ev.type == "suggestions.generated" -> {
                refreshToday(day = selectedDay, silent = true)
            }
            ev.type == "draft.changed" -> {
                refreshDrafts(silent = true)
                // Not for every change: a post that just went to the trash must not come back through here.
                if ((screen as? Screen.DraftEditor)?.id == ev.id && drafts.any { it.id == ev.id }) loadDraftDetail(ev.id, silent = true)
                if (screen is Screen.Today) refreshToday(day = selectedDay, silent = true)
            }
            ev.type == "material.changed" -> {
                if (screen is Screen.Today) refreshToday(day = selectedDay, silent = true)
                if (screen is Screen.MaterialScreen) refreshMaterial(silent = true)
            }
            ev.type == "app.changed" -> refreshDrafts(silent = true)
            ev.type == "asset.created" || ev.type == "asset.changed" -> {
                refreshAssets(silent = true)
            }
            ev.type == "voice.changed" -> {
                if (screen is Screen.VoiceScreen) refreshVoice(silent = true)
            }
            ev.type == "source.changed" -> {
                if (screen is Screen.SourcesScreen) refreshSources(silent = true)
            }
            ev.type == "activity.undo" -> {
                refreshToday(day = selectedDay, silent = true)
                refreshDrafts(silent = true)
                refreshOrders(silent = true)
            }
        }
    }

    // ---------------------------------------------------------------- debug-only test hooks

    fun runTestHook(
        server: String?,
        email: String?,
        password: String?,
        open: String?,
        notifyTarget: String?,
    ) {
        if (!BuildConfig.DEBUG) return
        viewModelScope.launch {
            if (!server.isNullOrBlank() && !email.isNullOrBlank() && !password.isNullOrBlank()) {
                val url = serverUrl(server)
                if (url != null) {
                    try {
                        val (token, user) = Api(url, null).login(email.trim(), password, Api.device(Build.MODEL))
                        completeSignIn(url, token, user, skipNotificationsStep = true)
                    } catch (e: ApiException) {
                        say("Test sign-in failed: ${e.message}")
                        return@launch
                    }
                }
            }

            if (!notifyTarget.isNullOrBlank()) {
                val orderId = notifyTarget.removePrefix("order:").trim().toLongOrNull()
                val api = store.api()
                if (orderId != null && orderId > 0L && api != null) {
                    try {
                        val o = api.order(orderId)
                        val outs = try { api.assets(orderId = orderId) } catch (_: Exception) { emptyList() }
                        val plan = notifyPlanForOrder(o, outs, NotifyPrefs(onOrders = true, onIdeas = true))
                            ?: OrderNotifyPlan(
                                orderId = o.id,
                                channel = if (o.status == "failed") CH_ORDERS_FAILED else CH_ORDERS,
                                importance = if (o.status == "failed") NotifyImportance.HIGH else NotifyImportance.DEFAULT,
                                title = "${kindDisplayName(o.kind)} ${if (o.status == "failed") "failed" else "ready"}: ${o.title}",
                                text = o.error.ifBlank { o.summary.ifBlank { o.brief } },
                                firstImageAssetId = outs.firstOrNull { it.isImage }?.id,
                                isFailure = o.status == "failed",
                            )
                        val bmp = plan.firstImageAssetId?.let { id ->
                            OrderWatcher.loadNotificationBitmap(api, outs.firstOrNull { it.id == id }, id)
                        }
                        Notify.postOrder(getApplication(), plan, bmp)
                    } catch (_: Exception) {
                    }
                }
            }

            if (!open.isNullOrBlank() && store.signedIn) {
                when {
                    open == "today" -> {
                        goRoot(Screen.Today)
                        refreshToday(day = null, silent = false)
                    }
                    open.startsWith("day:") -> {
                        val day = open.removePrefix("day:").trim()
                        if (day.isNotEmpty()) {
                            selectedDay = day
                            goRoot(Screen.Today)
                            refreshToday(day = day, silent = false)
                        }
                    }
                    open == "drafts" -> switchTab(Screen.Drafts)
                    open == "completed" || open == "trash" -> {
                        switchTab(Screen.Drafts)
                        draftsTab = if (open == "trash") PostTab.TRASH else PostTab.COMPLETED
                    }
                    open.startsWith("draft:") -> {
                        val raw = open.removePrefix("draft:").trim()
                        goRoot(Screen.Drafts)
                        if (raw == "new") openDraft(0L)
                        else raw.toLongOrNull()?.let { openDraft(it) }
                    }
                    open == "orders" -> switchTab(Screen.Orders)
                    open.startsWith("order:") -> {
                        val id = open.removePrefix("order:").trim().toLongOrNull()
                        if (id != null) {
                            goRoot(Screen.Orders)
                            openOrder(id)
                        }
                    }
                    open == "neworder" -> {
                        switchTab(Screen.Orders)
                        openNewOrder(NewOrderSeed())
                    }
                    open == "assets" -> switchTab(Screen.Assets)
                    open.startsWith("asset:") -> {
                        val id = open.removePrefix("asset:").trim().toLongOrNull()
                        if (id != null) {
                            goRoot(Screen.Assets)
                            openAsset(id)
                        }
                    }
                    open == "material" -> {
                        goRoot(Screen.Today)
                        open(Screen.MaterialScreen())
                        refreshMaterial()
                    }
                    open == "voice" -> {
                        goRoot(Screen.Today)
                        open(Screen.VoiceScreen)
                        refreshVoice()
                    }
                    open == "sources" -> {
                        goRoot(Screen.Today)
                        open(Screen.SourcesScreen)
                        refreshSources()
                    }
                    open == "settings" -> {
                        goRoot(Screen.Today)
                        open(Screen.SettingsScreen)
                        refreshRunners()
                        loadPrefs()
                    }
                }
            }
        }
    }
}
