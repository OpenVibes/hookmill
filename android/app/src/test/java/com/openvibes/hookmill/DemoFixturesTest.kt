package com.openvibes.hookmill

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parses responses captured as-is from the Hookmill demo server (made-up data) in src/test/resources/demo,
 * so the models are checked against the real wire format, not just hand-written samples.
 */
class DemoFixturesTest {
    private fun fx(name: String): JSONObject =
        JSONObject(javaClass.getResourceAsStream("/demo/$name.json")!!.bufferedReader().readText())

    @Test
    fun todayBoardParses() {
        val b = Parse.todayBoard(fx("today"))
        assertEquals("2026-12-14", b.day)
        assertEquals(6, b.material.size)
        assertEquals(4, b.suggestions.size)
        assertEquals(6, b.drafts.size)
        assertEquals(6, b.orders.size)
        assertTrue(b.suggestions.all { it.status == "new" && it.text.isNotBlank() && it.mediaHint.isNotBlank() })
        assertTrue(b.material.all { it.id > 0 && it.title.isNotBlank() })
        // the day digest's stats line is stripped from the story shown on Today
        b.material.filter { it.kind == "day" }.forEach { assertFalse(it.cleanStory.trimEnd().endsWith("}")) }
    }

    @Test
    fun everyDraftCountMatchesTheServer() {
        val drafts = Parse.drafts(fx("drafts"))
        assertEquals(6, drafts.size)
        for (d in drafts) {
            // chars/over come from the server; the Android counter must agree with them
            assertEquals("draft ${d.id}", d.chars, XCounter.counts(d.effectiveParts))
            assertEquals(d.over, d.chars.map { it > XCounter.LIMIT })
        }
        assertEquals(setOf("draft", "ready", "posted", "skipped"), drafts.map { it.status }.toSet())
        val posted = drafts.first { it.status == "posted" }
        assertNotNull(posted.postedAt)
        assertTrue(drafts.any { it.assetIds.isNotEmpty() })
    }

    @Test
    fun ordersCoverEveryStatus() {
        val orders = Parse.orders(fx("orders"))
        assertEquals(setOf("queued", "taken", "working", "done", "failed", "cancelled"), orders.map { it.status }.toSet())
        val done = orders.first { it.status == "done" }
        assertEquals(listOf(1L), done.outputs)
        assertEquals(1L, done.draftId)
        assertEquals("x-post", done.spec.size)
        assertEquals(1600, done.spec.width)
        assertTrue(done.notes.isNotEmpty())
        val failed = orders.first { it.status == "failed" }
        assertTrue(failed.error.isNotBlank())
        assertTrue(orders.filter { it.isActive }.map { it.status }.toSet() == setOf("queued", "taken", "working"))
        assertTrue(orders.filter { it.isTerminal }.all { it.status in setOf("done", "failed", "cancelled") })
        // the notification decision on the same real data
        val plan = notifyPlanForOrder(done, emptyList())!!
        assertEquals(CH_ORDERS, plan.channel)
        assertTrue(plan.title.endsWith(done.title))
        assertEquals(CH_ORDERS_FAILED, notifyPlanForOrder(failed)!!.channel)
        assertNull(notifyPlanForOrder(orders.first { it.status == "working" }))
    }

    @Test
    fun assetsParse() {
        val assets = Parse.assets(fx("assets"))
        val video = assets.first { it.kind == "video" }
        assertTrue(video.isVideo && video.canAttachToDraft && !video.isImage)
        assertEquals("video/mp4", video.mime)
        assertEquals(2.0, video.duration!!, 0.0)
        val image = assets.first { it.source == "order" }
        assertEquals(1L, image.orderId)
        assertTrue(image.isImage && image.width == 960)
        assertTrue(assets.all { it.url.startsWith("/api/v1/assets/") && !it.thumb.isNullOrBlank() })
    }

    @Test
    fun smallModelsParse() {
        assertFalse(Parse.authState(fx("auth_state")).needsOwner)
        assertEquals("owner", Parse.user(fx("me").getJSONObject("user")).role)
        val v = Parse.voice(fx("voice"))
        assertTrue(v.profile.isNotBlank() && v.maxEmoji >= 0)
        assertFalse(Parse.settings(fx("settings")).ai)
        assertEquals(2, Parse.sources(fx("sources")).size)
        assertEquals(1, Parse.runners(fx("runners")).size)
        assertEquals(126, Parse.materials(fx("material")).size)
        assertEquals(4, Parse.suggestions(fx("suggestions")).size)
        val queued = Parse.suggestionJob(fx("job"))
        assertTrue(queued.isActive)
        val done = Parse.suggestionJob(fx("job_done"))
        assertFalse(done.isActive)
        assertEquals(2, done.suggestionIds.size)
    }
}
