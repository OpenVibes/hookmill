package com.openvibes.hookmill

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookmillTest {

    // ------------------------------------------------------------------ 1. X character counting (parity with server tests)

    @Test
    fun xCounterMatchesServerParametrizedCases() {
        // Exact cases from tests/test_editorial.py :: test_x_count
        val serverCases = listOf(
            "hello" to 5,
            "https://example.com/long?q=yes" to 23,
            "文語" to 4,
            "🙋🏽" to 2,
            "🧑🏽‍💻" to 2,
            "🏳️‍⚧️" to 2,
            "👨‍👩‍👧‍👦" to 2,
            "cafe\u0301" to 4,
            "a example.com." to 26,
        )
        for ((text, expected) in serverCases) {
            assertEquals("Mismatch for <$text>", expected, XCounter.count(text))
        }
    }

    @Test
    fun xCounterMatchesBrowserParityAndThreadCases() {
        // Exact cases from tests/test_editorial.py :: test_counter_parity_with_browser_bundle & test_revisions_and_undo
        val parityCases = listOf(
            "Hello" to 5,
            "https://example.com/path?q=one." to 24,
            "👨‍👩‍👧‍👧 café 文" to 10,
            "🧑🏽‍🚀" to 2,
            "e\u0301" to 1,
            "See example.org/one(two)." to 28,
            "" to 0,
        )
        for ((text, expected) in parityCases) {
            assertEquals("Mismatch for <$text>", expected, XCounter.count(text))
        }

        // Thread parts from test_revisions_and_undo: ["hello", "界" * 141] -> [5, 282], over -> [false, true]
        val threadParts = listOf("hello", "界".repeat(141))
        assertEquals(listOf(5, 282), XCounter.counts(threadParts))
        assertFalse(XCounter.isOver("界".repeat(140)))
        assertTrue(XCounter.isOver("界".repeat(141)))
    }

    // ------------------------------------------------------------------ 2. JSON parsing (samples captured from demo server)

    @Test
    fun parseSuggestionFromDemoSample() {
        val sample = """
        {
          "angle": "build-in-public",
          "text": "The preview and the field print finally agree.",
          "parts": [],
          "material_ids": [121, 123],
          "why": "A detail from the export work.",
          "media_hint": "poster",
          "score": 0.65,
          "day": "2026-12-14",
          "status": "new",
          "created_at": "2026-12-14T12:26:22Z",
          "model": "template",
          "id": 4
        }
        """.trimIndent()

        val s = Parse.suggestion(JSONObject(sample))
        assertEquals(4L, s.id)
        assertEquals("build-in-public", s.angle)
        assertEquals("The preview and the field print finally agree.", s.text)
        assertTrue(s.parts.isEmpty())
        assertEquals(listOf(121L, 123L), s.materialIds)
        assertEquals("A detail from the export work.", s.why)
        assertEquals("poster", s.mediaHint)
        assertEquals(0.65, s.score, 1e-6)
        assertEquals("2026-12-14", s.day)
        assertEquals("new", s.status)
        assertEquals("template", s.model)
    }

    @Test
    fun parseDraftAndRevisionsFromDemoSample() {
        val sample = """
        {
          "text": "One last look at the walking route.",
          "parts": [],
          "status": "ready",
          "asset_ids": [3],
          "material_ids": [121],
          "suggestion_id": null,
          "order_id": null,
          "planned_for": "2026-12-17",
          "posted_at": null,
          "posted_url": "",
          "notes": "Share on Tuesday morning",
          "revisions": [
            {"text": "First draft of the walking route.", "parts": [], "at": "2026-12-14T11:00:00Z"}
          ],
          "created_at": "2026-12-14T12:26:04Z",
          "id": 6,
          "chars": [35],
          "over": [false]
        }
        """.trimIndent()

        val d = Parse.draft(JSONObject(sample))
        assertEquals(6L, d.id)
        assertEquals("One last look at the walking route.", d.text)
        assertFalse(d.isThread)
        assertEquals(listOf("One last look at the walking route."), d.effectiveParts)
        assertEquals("ready", d.status)
        assertEquals(listOf(3L), d.assetIds)
        assertEquals(listOf(121L), d.materialIds)
        assertEquals("2026-12-17", d.plannedFor)
        assertNull(d.postedAt)
        assertEquals(1, d.revisions.size)
        assertEquals("First draft of the walking route.", d.revisions[0].text)
        assertEquals(listOf(35), d.chars)
        assertEquals(listOf(false), d.over)
        assertFalse(d.anyOver)
    }

    @Test
    fun parseDoneAndFailedOrdersFromDemoSamples() {
        val doneSample = """
        {
          "kind": "poster",
          "title": "Pocket field print",
          "brief": "Use the field print and the journal entry. Keep the contour lines legible.",
          "material_ids": [123, 121],
          "spec": {"size": "x-post", "width": 1600, "height": 900},
          "agent": "any",
          "status": "done",
          "runner": "Studio runner",
          "lease_until": null,
          "attempts": 1,
          "notes": [
            {"at": "2026-12-14T12:26:04Z", "text": "Brief received."},
            {"at": "2026-12-14T12:26:05Z", "text": "Preparing the contour artwork."}
          ],
          "outputs": [1],
          "draft_id": 1,
          "created_at": "2026-12-14T12:26:04Z",
          "finished_at": "2026-12-14T12:26:06Z",
          "summary": "Field print delivered.",
          "error": "",
          "id": 1
        }
        """.trimIndent()

        val done = Parse.order(JSONObject(doneSample))
        assertEquals(1L, done.id)
        assertEquals("poster", done.kind)
        assertEquals("Pocket field print", done.title)
        assertEquals("x-post", done.spec.size)
        assertEquals(1600, done.spec.width)
        assertEquals(900, done.spec.height)
        assertEquals("done", done.status)
        assertFalse(done.isActive)
        assertTrue(done.isTerminal)
        assertEquals(2, done.notes.size)
        assertEquals("Preparing the contour artwork.", done.notes[1].text)
        assertEquals(listOf(1L), done.outputs)
        assertEquals(1L, done.draftId)
        assertEquals("Field print delivered.", done.summary)

        val failedSample = """
        {
          "kind": "clip",
          "title": "Contour motion test",
          "brief": "Use the field print and the journal entry.",
          "material_ids": [123],
          "spec": {"size": "x-post", "width": 1600, "height": 900},
          "agent": "any",
          "status": "failed",
          "runner": "",
          "lease_until": null,
          "attempts": 2,
          "notes": [],
          "outputs": [],
          "draft_id": null,
          "created_at": "2026-12-14T12:26:04Z",
          "finished_at": "2026-12-14T12:26:04Z",
          "summary": "",
          "error": "Render interrupted.",
          "id": 2
        }
        """.trimIndent()

        val failed = Parse.order(JSONObject(failedSample))
        assertEquals(2L, failed.id)
        assertEquals("failed", failed.status)
        assertEquals("Render interrupted.", failed.error)
        assertNull(failed.draftId)
    }

    @Test
    fun parseImageAndVideoAssetsFromDemoSamples() {
        val sample = """
        {
          "assets": [
            {
              "kind": "video",
              "name": "contour-study.mp4",
              "mime": "video/mp4",
              "size": 47400,
              "width": 480,
              "height": 270,
              "duration": 2.0,
              "sha256": "24310fc6850260c4a9ed0dd24fb407e4231b13a8ee0c3a20438c65fcf1b98aa4",
              "thumb": "/api/v1/assets/4/thumb",
              "source": "upload",
              "order_id": null,
              "created_at": "2026-12-14T12:26:04Z",
              "id": 4,
              "url": "/api/v1/assets/4/download"
            },
            {
              "kind": "image",
              "name": "field-print-3.png",
              "mime": "image/png",
              "size": 53586,
              "width": 960,
              "height": 540,
              "duration": null,
              "sha256": "8200f4e54d842144d05050c03fda0bbb6d56c2c89d0eae3231a30915150ae5ba",
              "thumb": "/api/v1/assets/3/thumb",
              "source": "order",
              "order_id": 1,
              "created_at": "2026-12-14T12:26:03Z",
              "id": 3,
              "url": "/api/v1/assets/3/download"
            }
          ]
        }
        """.trimIndent()

        val list = Parse.assets(JSONObject(sample))
        assertEquals(2, list.size)
        val vid = list[0]
        assertTrue(vid.isVideo)
        assertFalse(vid.isImage)
        assertEquals(2.0, vid.duration!!, 1e-6)
        assertEquals("/api/v1/assets/4/download", vid.url)

        val img = list[1]
        assertTrue(img.isImage)
        assertEquals(960, img.width)
        assertEquals(540, img.height)
        assertNull(img.duration)
        assertEquals(1L, img.orderId)
    }

    @Test
    fun parseSseFramesAndEvents() {
        val sse = SseParser()
        assertNull(sse.line(": connected"))
        assertNull(sse.line(""))
        assertNull(sse.line("""data: {"type":"order.done","id":7}"""))
        val frame = sse.line("")
        assertNotNull(frame)
        val ev = Parse.streamEvent(frame!!.second)!!
        assertEquals("order.done", ev.type)
        assertEquals(7L, ev.id)
        assertTrue(ev.isOrderEvent)
    }

    // ------------------------------------------------------------------ 3. Share-intent builder

    @Test
    fun shareIntentBuilderTextOnly() {
        val spec = buildShareSpec<String>(
            parts = listOf("Shipped the pocket field print today."),
            attachments = emptyList(),
            xInstalled = true,
        )
        assertEquals(ACTION_SEND_STR, spec.action)
        assertEquals("text/plain", spec.mimeType)
        assertEquals("Shipped the pocket field print today.", spec.extraText)
        assertTrue(spec.streamUris.isEmpty())
        assertFalse(spec.grantReadUriPermission)
        assertEquals(X_PACKAGE, spec.targetPackage)
        assertFalse(spec.useChooser)
        assertFalse(spec.isThread)
    }

    @Test
    fun shareIntentBuilderOneImage() {
        val img = ShareAttachment(
            uri = "content://com.openvibes.hookmill.files/share/1_card.png",
            kind = "image",
            mime = "image/png",
            name = "card.png",
        )
        val spec = buildShareSpec(
            parts = listOf("New contour weights."),
            attachments = listOf(img),
            xInstalled = true,
        )
        assertEquals(ACTION_SEND_STR, spec.action)
        assertEquals("image/png", spec.mimeType)
        assertEquals("New contour weights.", spec.extraText)
        assertEquals(listOf("content://com.openvibes.hookmill.files/share/1_card.png"), spec.streamUris)
        assertTrue(spec.grantReadUriPermission)
        assertEquals(X_PACKAGE, spec.targetPackage)
        assertFalse(spec.useChooser)
    }

    @Test
    fun shareIntentBuilderFourImagesAndChooserFallback() {
        val imgs = (1..4).map { i ->
            ShareAttachment(
                uri = "content://com.openvibes.hookmill.files/share/${i}_img.png",
                kind = "image",
                mime = "image/png",
                name = "img$i.png",
            )
        }
        val spec = buildShareSpec(
            parts = listOf("Part 1 of thread", "Part 2 details", "Part 3 link"),
            attachments = imgs,
            xInstalled = false,
        )
        assertEquals(ACTION_SEND_MULTIPLE_STR, spec.action)
        assertEquals("image/*", spec.mimeType)
        assertEquals("Part 1 of thread", spec.extraText)
        assertEquals(listOf("Part 2 details", "Part 3 link"), spec.remainingThreadParts)
        assertTrue(spec.isThread)
        assertEquals(4, spec.streamUris.size)
        assertTrue(spec.grantReadUriPermission)
        assertNull(spec.targetPackage)
        assertTrue(spec.useChooser)
    }

    @Test
    fun shareIntentBuilderOneVideo() {
        val vid = ShareAttachment(
            uri = "content://com.openvibes.hookmill.files/share/4_demo.mp4",
            kind = "video",
            mime = "video/mp4",
            name = "demo.mp4",
        )
        val spec = buildShareSpec(
            parts = listOf("Short walkthrough clip."),
            attachments = listOf(vid),
            xInstalled = true,
        )
        assertEquals(ACTION_SEND_STR, spec.action)
        assertEquals("video/mp4", spec.mimeType)
        assertEquals("Short walkthrough clip.", spec.extraText)
        assertEquals(listOf("content://com.openvibes.hookmill.files/share/4_demo.mp4"), spec.streamUris)
        assertTrue(spec.grantReadUriPermission)
    }

    @Test
    fun attachmentLimitsEnforceFourImagesOrOneVideo() {
        assertNull(validateDraftAttachmentKinds(emptyList()))
        assertNull(validateDraftAttachmentKinds(listOf("image", "image", "image", "image")))
        assertNull(validateDraftAttachmentKinds(listOf("video")))

        assertNotNull(validateDraftAttachmentKinds(listOf("image", "image", "image", "image", "image")))
        assertNotNull(validateDraftAttachmentKinds(listOf("image", "video")))
        assertNotNull(validateDraftAttachmentKinds(listOf("video", "video")))
    }

    // ------------------------------------------------------------------ 4. Order status -> notification decision

    private fun fakeOrder(
        id: Long,
        kind: String = "poster",
        title: String = "Launch day card",
        status: String = "working",
        outputs: List<Long> = emptyList(),
        summary: String = "Card rendered.",
        error: String = "",
    ) = Order(
        id = id,
        kind = kind,
        title = title,
        brief = "Render the card",
        materialIds = emptyList(),
        spec = OrderSpec(size = "x-post", width = 1600, height = 900),
        agent = "any",
        status = status,
        runner = "Studio runner",
        leaseUntil = null,
        notes = emptyList(),
        outputs = outputs,
        draftId = null,
        createdAt = "2026-12-14T12:00:00Z",
        finishedAt = null,
        summary = summary,
        error = error,
        attempts = 1,
    )

    private fun fakeAsset(id: Long, kind: String = "image", orderId: Long? = null) = Asset(
        id = id,
        kind = kind,
        name = "out-$id.${if (kind == "image") "png" else "txt"}",
        mime = if (kind == "image") "image/png" else "text/plain",
        size = 1024,
        width = if (kind == "image") 1600 else null,
        height = if (kind == "image") 900 else null,
        duration = null,
        sha256 = "abc",
        thumb = if (kind == "image") "/api/v1/assets/$id/thumb" else null,
        url = "/api/v1/assets/$id/download",
        source = "order",
        orderId = orderId,
        createdAt = "2026-12-14T12:01:00Z",
    )

    @Test
    fun orderTrackerSeedsFirstPollThenNotifiesOnDoneWithImageOutput() {
        val tracker = OrderStatusTracker()
        val initial = listOf(
            fakeOrder(id = 1, status = "done", outputs = listOf(10L)),
            fakeOrder(id = 2, kind = "poster", title = "Launch day card", status = "working"),
            fakeOrder(id = 3, kind = "card", title = "Cancelled card", status = "queued"),
        )
        // First run only stores statuses without firing notifications
        assertTrue(tracker.observeBatch(initial).isEmpty())
        assertTrue(tracker.seeded)

        // Persistence round-trip
        val restored = OrderStatusTracker.fromJson(tracker.toJson())
        assertTrue(restored.seeded)
        assertEquals("working", restored.statusOf(2))

        val assets = listOf(
            fakeAsset(id = 20L, kind = "text", orderId = 2L),
            fakeAsset(id = 21L, kind = "image", orderId = 2L),
        )
        val next = listOf(
            fakeOrder(id = 1, status = "done", outputs = listOf(10L)), // already done -> silent
            fakeOrder(id = 2, kind = "poster", title = "Launch day card", status = "done", outputs = listOf(20L, 21L), summary = "Poster delivered."),
            fakeOrder(id = 3, kind = "card", title = "Cancelled card", status = "cancelled"), // cancelled -> silent
        )
        val plans = restored.observeBatch(next, assets)
        assertEquals(1, plans.size)
        val p = plans[0]
        assertEquals(2L, p.orderId)
        assertEquals(CH_ORDERS, p.channel)
        assertEquals(NotifyImportance.DEFAULT, p.importance)
        assertEquals("Poster ready: Launch day card", p.title)
        assertEquals("Poster delivered.", p.text)
        assertEquals(21L, p.firstImageAssetId)
        assertFalse(p.isFailure)

        // Polling again does not re-notify
        assertTrue(restored.observeBatch(next, assets).isEmpty())
    }

    @Test
    fun failedOrderNotifiesWithHighImportanceAndRespectsPrefs() {
        val tracker = OrderStatusTracker(seeded = true, statuses = mapOf(5L to "working"))
        val failed = fakeOrder(
            id = 5L,
            kind = "clip",
            title = "Contour motion test",
            status = "failed",
            error = "ffmpeg exited with code 1\ndetailed stack trace",
        )
        // Disabled in prefs -> null
        assertNull(notifyPlanForOrder(failed, prefs = NotifyPrefs(onOrders = false)))

        val plan = tracker.observeOne(failed, prefs = NotifyPrefs(onOrders = true))
        assertNotNull(plan)
        assertEquals(CH_ORDERS_FAILED, plan!!.channel)
        assertEquals(NotifyImportance.HIGH, plan.importance)
        assertEquals("Clip failed: Contour motion test", plan.title)
        assertEquals("ffmpeg exited with code 1", plan.text)
        assertNull(plan.firstImageAssetId)
        assertTrue(plan.isFailure)
    }

    // ------------------------------------------------------------------ 5. Server URL & upload filename normalization

    @Test
    fun serverUrlAndFilenameHelpers() {
        assertEquals("http://100.64.0.1:8930/", serverUrl("100.64.0.1:8930"))
        assertEquals("http://10.0.2.2:8932/", serverUrl("http://10.0.2.2:8932/"))
        assertEquals("https://mill.example.com/", serverUrl("https://mill.example.com"))
        assertNull(serverUrl(""))
        assertNull(serverUrl("ftp://100.64.0.1:8930"))
        assertNull(serverUrl("http://100.64.0.1:8930/api"))
        assertNull(serverUrl("http://owner@100.64.0.1:8930"))

        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals("IMG_1024.png", normalizeUploadFilename("IMG_1024.jpg", "image/jpeg", pngHeader))
        assertEquals("1000042.png", normalizeUploadFilename("1000042", "image/png", pngHeader))
    }
}

class PostListTest {
    private fun post(id: Long, status: String = "draft", planned: String? = null, posted: String? = null, app: Long? = null): Draft =
        Parse.draft(
            JSONObject().put("id", id).put("text", "Post $id").put("status", status).put("planned_for", planned ?: JSONObject.NULL)
                .put("posted_at", posted ?: JSONObject.NULL)
                .put("app", if (app == null) JSONObject.NULL else JSONObject().put("id", app).put("name", "App $app").put("icon", JSONObject.NULL))
                .put("media", org.json.JSONArray().put(JSONObject().put("id", 9).put("kind", "video").put("name", "a.mp4").put("thumb", "/t").put("duration", 62.5)))
        )

    @Test
    fun plannedPostsComeFirstAndSkippedOnesLast() {
        val all = listOf(post(1, "skipped"), post(2), post(3, planned = "2026-12-31"), post(4, planned = "2026-12-29"), post(5, "posted", posted = "2026-12-01T10:00:00Z"), post(6))
        assertEquals(listOf(4L, 3L, 6L, 2L, 1L), postsFor(PostTab.TO_POST, all, emptyList()).map { it.id })
        assertEquals(listOf(5L), postsFor(PostTab.COMPLETED, all, emptyList()).map { it.id })
        assertEquals(emptyList<Long>(), postsFor(PostTab.TRASH, all, emptyList()).map { it.id })
    }

    @Test
    fun oneAppAtATime() {
        val all = listOf(post(1, app = 7), post(2), post(3, app = 8))
        assertEquals(listOf(1L), postsFor(PostTab.TO_POST, all, emptyList(), 7).map { it.id })
        assertEquals(listOf(2L), postsFor(PostTab.TO_POST, all, emptyList(), 0).map { it.id })
        assertEquals("App 7", all[0].app!!.name)
        assertNull(all[0].app!!.icon)
        assertTrue(all[0].media.single().isVideo)
    }

    @Test
    fun daysInWords() {
        assertEquals("Today" to 0, plannedWords("2026-12-30", "2026-12-30"))
        assertEquals("Yesterday" to -1, plannedWords("2026-12-29", "2026-12-30"))
        assertEquals("Tomorrow" to 1, plannedWords("2026-12-31", "2026-12-30"))
        assertEquals("Sat 2 Jan" to 1, plannedWords("2027-01-02", "2026-12-30"))
        assertEquals("1:03", filmLength(62.5))
        assertEquals("0:25", filmLength(25.0))
    }

    @Test
    fun anOlderServerHasNoCleanUp() {
        assertNull(Parse.settings(JSONObject("""{"ai":true,"model":"m"}""")).cleanDays)
        assertEquals(30, Parse.settings(JSONObject("""{"ai":true,"model":"m","clean_days":0,"trash_days":30}""")).trashDays)
    }
}
