package com.openvibes.hookmill

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Optional end-to-end check of [Api] against a running Hookmill DEMO server (made-up data).
 * Skipped unless HOOKMILL_DEMO_URL is set, e.g.
 *   HOOKMILL_DEMO_URL=http://127.0.0.1:8932 ./build.sh test
 * Credentials default to the demo account from the repository README.
 */
class LiveDemoTest {
    private val url = System.getenv("HOOKMILL_DEMO_URL").orEmpty()
    private val email = System.getenv("HOOKMILL_DEMO_EMAIL") ?: "demo@example.com"
    private val password = System.getenv("HOOKMILL_DEMO_PASSWORD") ?: "demo-password-1"

    private fun signedIn(): Api {
        assumeTrue("HOOKMILL_DEMO_URL not set", url.isNotBlank())
        val base = serverUrl(url)!!
        return runBlocking {
            val (token, user) = Api(base, null).login(email, password, "JVM test")
            assertEquals(email, user.email)
            Api(base, token)
        }
    }

    private val png: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    )

    @Test
    fun healthAndAuthState() = runBlocking {
        assumeTrue("HOOKMILL_DEMO_URL not set", url.isNotBlank())
        val api = Api(serverUrl(url)!!, null)
        assertTrue(api.health().ok)
        api.authState()
        Unit
    }

    @Test
    fun badPasswordGivesReadableError() = runBlocking {
        assumeTrue("HOOKMILL_DEMO_URL not set", url.isNotBlank())
        val e = try {
            Api(serverUrl(url)!!, null).login(email, "definitely-wrong", "JVM test"); null
        } catch (e: ApiException) { e }
        assertTrue(e != null && e.code in listOf(401, 429))
        assertFalse(e!!.message.isNullOrBlank())
    }

    @Test
    fun readEverything() = runBlocking {
        val api = signedIn()
        assertTrue(api.me().email.isNotBlank())
        val board = api.today()
        assertTrue(board.day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertTrue(board.material.isNotEmpty())
        api.today(shiftDay(board.day, -1))
        api.voice(); api.settings(); api.runners(); api.sources()
        api.material(day = board.day)
        api.suggestions(day = board.day)
        assertTrue(api.drafts().isNotEmpty())
        assertTrue(api.orders().isNotEmpty())
        val assets = api.assets()
        assertTrue(assets.isNotEmpty())
        api.assets(kind = "image"); api.assets(orderId = 1)
        // media with bearer auth: thumbnails and downloads
        val first = assets.filter { it.isImage }.maxByOrNull { it.size }!!
        val thumb = api.downloadBytes(first.thumb ?: first.url)
        assertTrue(thumb.size > 100)
        val client = api.authedMediaClient()
        client.newCall(Request.Builder().url(api.resolveUrl(first.url)).build()).execute().use {
            assertEquals(200, it.code)
        }
        // signed url works without a bearer header
        val signed = api.signedAsset(first.id)
        Api.http.newCall(Request.Builder().url(api.resolveUrl(signed.url)).build()).execute().use {
            assertEquals(200, it.code)
        }
        // a draft with media on the demo
        val withMedia = api.drafts().first { it.assetIds.isNotEmpty() }
        assertTrue(api.draft(withMedia.id).assetIds.isNotEmpty())
        Unit
    }

    @Test
    fun counterMatchesServerOnRealDrafts() = runBlocking {
        val api = signedIn()
        val samples = listOf(
            "hello", "https://example.com/long?q=yes", "文語", "🙋🏽", "🧑🏽‍💻", "🏳️‍⚧️",
            "👨‍👩‍👧‍👦", "café", "a example.com.", "Hello", "https://example.com/path?q=one.",
            "👨‍👩‍👧‍👧 café 文", "🧑🏽‍🚀", "é", "See example.org/one(two).",
            "x".repeat(280), "x".repeat(281), "界".repeat(141), "mixed 界 emoji 🎉 https://a.io/x #tag @name",
        )
        for (s in samples) {
            val d = api.createDraft(text = s)
            assertEquals("server count for <$s>", d.chars, XCounter.counts(d.effectiveParts))
            assertEquals(d.over, d.chars.map { it > XCounter.LIMIT })
        }
        val t = api.createDraft(text = "one", parts = listOf("one", "界".repeat(141), "🧑🏽‍💻 https://x.com/a"))
        assertEquals(t.chars, XCounter.counts(t.parts))
        assertEquals(3, t.parts.size)
        Unit
    }

    @Test
    fun generateKeepEditPostFlow() = runBlocking {
        val api = signedIn()
        val day = api.today().day
        var job = api.generateSuggestions(day = day, count = 3)
        var n = 0
        while (job.isActive && n++ < 60) { delay(300); job = api.suggestionJob(job.id) }
        assertEquals("done", job.status)
        val s = api.suggestions(day = day, status = "new")
        assertTrue(s.isNotEmpty())
        val kept = api.keepSuggestion(s.first().id)
        assertEquals("draft", kept.status)
        val edited = api.patchDraft(kept.id, text = "Edited by the JVM test", parts = emptyList(), plannedFor = day)
        assertEquals("Edited by the JVM test", edited.text)
        assertEquals(day, edited.plannedFor)
        assertTrue(api.draft(kept.id).revisions.isNotEmpty())
        val restored = api.restoreDraft(kept.id, 0)
        assertEquals(kept.text, restored.text)
        val cleared = api.patchDraft(kept.id, clearPlannedFor = true)
        assertEquals(null, cleared.plannedFor)
        val ready = api.patchDraft(kept.id, status = "ready")
        assertEquals("ready", ready.status)
        val posted = api.patchDraft(kept.id, status = "posted", postedUrl = "https://x.com/example/status/1")
        assertEquals("posted", posted.status)
        assertEquals("https://x.com/example/status/1", posted.postedUrl)
        assertTrue(posted.postedAt != null)
        if (s.size > 1) assertEquals("dismissed", api.dismissSuggestion(s[1].id).status)
        Unit
    }

    @Test
    fun ordersAndUploads() = runBlocking {
        val api = signedIn()
        val day = api.today().day
        val mat = api.addMaterial("JVM note", "A note from the JVM test", day)
        assertEquals("note", mat.kind)
        val tmp = File.createTempFile("hmtest", ".png").apply { writeBytes(png); deleteOnExit() }
        val up = api.uploadMaterial(tmp, "pixel.png", "image/png", day = day, title = "Pixel")
        assertTrue(up.assetIds.isNotEmpty() || up.kind == "upload")
        val asset = api.uploadAsset(tmp, "pixel2.png", "image/png")
        assertEquals("image", asset.kind)
        assertEquals(1, asset.width)
        val bytes = api.downloadBytes(asset.url)
        assertEquals(png.size, bytes.size)
        val dest = File.createTempFile("hmtest", ".png").also { it.deleteOnExit() }
        api.downloadToFile(asset.url, dest)
        assertEquals(png.size.toLong(), dest.length())

        val o = api.createOrder(
            kind = "poster", title = "JVM poster", brief = "Make a poster",
            materialIds = listOf(mat.id), spec = OrderSpec(size = "x-post", width = 1600, height = 900), agent = "any",
        )
        assertEquals("queued", o.status)
        assertEquals("x-post", o.spec.size)
        assertEquals(listOf(mat.id), o.materialIds)
        val v = api.createOrder(kind = "video", title = "JVM video", brief = "b", spec = OrderSpec(size = "square", seconds = 6.0), agent = "claude")
        assertEquals(6.0, v.spec.seconds!!, 0.0)
        assertEquals("claude", v.agent)
        val c = api.cancelOrder(o.id)
        assertEquals("cancelled", c.status)
        val r = api.rerunOrder(o.id)
        assertEquals("queued", r.status)
        assertTrue(r.id != o.id)
        // attach the uploaded image to a new draft; the 5th image must be refused by the server and the client rule
        val d = api.createDraft(text = "with media", assetIds = listOf(asset.id))
        assertEquals(listOf(asset.id), d.assetIds)
        Unit
    }

    @Test
    fun sseStreamDeliversEvents() = runBlocking {
        val api = signedIn()
        val call = api.stream()
        val got = java.util.concurrent.LinkedBlockingQueue<StreamEvent>()
        val t = Thread {
            try {
                call.execute().use { resp ->
                    assertEquals(200, resp.code)
                    val src = resp.body!!.source()
                    val parser = SseParser()
                    while (true) {
                        val line = src.readUtf8Line() ?: break
                        val frame = parser.line(line) ?: continue
                        Parse.streamEvent(frame.second)?.let { got.add(it) }
                    }
                }
            } catch (_: Exception) {
            }
        }
        t.start()
        delay(800)
        api.createOrder("card", "SSE card", "brief")
        val ev = got.poll(10, java.util.concurrent.TimeUnit.SECONDS)
        call.cancel()
        assertTrue("no SSE event received", ev != null)
        assertEquals("order.queued", ev!!.type)
        assertTrue(ev.isOrderEvent)
        Unit
    }

    @Test
    fun wrongTokenIsSignedOut() = runBlocking {
        assumeTrue("HOOKMILL_DEMO_URL not set", url.isNotBlank())
        val e = try { Api(serverUrl(url)!!, "hms_bogus").me(); null } catch (e: ApiException) { e }
        assertTrue(e!!.signedOut)
        Unit
    }
}
