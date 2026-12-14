package com.openvibes.hookmill

/**
 * Debug-only: lets the X counter be checked on a real Android runtime (ICU regex), which JVM unit tests cannot do.
 *   adb shell CLASSPATH=$(adb shell pm path com.openvibes.hookmill | sed 's/package://') \
 *       app_process / com.openvibes.hookmill.DebugSelfCheck
 * Prints one line per case and exits non-zero on any mismatch. Not part of release builds.
 */
object DebugSelfCheck {
    private val cases = listOf(
        "hello" to 5,
        "https://example.com/long?q=yes" to 23,
        "文語" to 4,
        "🙋🏽" to 2,
        "🧑🏽‍💻" to 2,
        "🏳️‍⚧️" to 2,
        "👨‍👩‍👧‍👦" to 2,
        "café" to 4,
        "a example.com." to 26,
        "Hello" to 5,
        "https://example.com/path?q=one." to 24,
        "👨‍👩‍👧‍👧 café 文" to 10,
        "🧑🏽‍🚀" to 2,
        "é" to 1,
        "See example.org/one(two)." to 28,
        "界".repeat(141) to 282,
        "x".repeat(280) to 280,
        "" to 0,
    )

    @JvmStatic
    fun main(args: Array<String>) {
        var bad = 0
        for ((text, want) in cases) {
            val got = try { XCounter.count(text) } catch (e: Throwable) { println("ERROR ${e}"); -1 }
            val ok = got == want
            if (!ok) bad++
            println("${if (ok) "ok  " else "FAIL"} want=$want got=$got  ${text.take(24)}")
        }
        val spec = buildShareSpec(
            parts = listOf("one", "two"),
            attachments = listOf(ShareAttachment("u1", "image", "image/png"), ShareAttachment("u2", "image", "image/png")),
            xInstalled = true,
        )
        val specOk = spec.action == ACTION_SEND_MULTIPLE_STR && spec.targetPackage == X_PACKAGE && spec.remainingThreadParts == listOf("two")
        println("${if (specOk) "ok  " else "FAIL"} share spec")
        if (!specOk) bad++
        println(if (bad == 0) "ALL OK" else "FAILURES: $bad")
        System.exit(if (bad == 0) 0 else 1)
    }
}
