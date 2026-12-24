package com.ta7weel.core.network

import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import kotlin.random.Random
import okhttp3.Headers
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Headers from servers that write anything. */
class RandomAnswersTest {
    private val usual = listOf(
        "Content-Disposition" to "attachment; filename=\"clip \\\"one\\\".mp4\"; filename*=UTF-8''%D8%AA%D8%AD.mp4",
        "Content-Disposition" to "inline; filename=a%20b.pdf",
        "Content-Disposition" to "attachment; filename*=windows-1256''%CA%CD%E6%ED%E1.mp3",
        "Content-Range" to "bytes 0-0/16815344",
        "Content-Range" to "bytes */100",
        "Retry-After" to "120",
        "Retry-After" to "Wed, 21 Oct 2026 07:28:00 GMT"
    )

    private fun answer(random: Random): Response {
        val headers = Headers.Builder()
        repeat(random.nextInt(1, 4)) {
            val (name, value) = random.pick(usual)
            val changed = when {
                random.oneIn(10) -> RandomTexts.any(random, 40)

                random.oneIn(500) ->
                    "filename=" + random.pick(listOf("\"", "\\a", " ", "%41", "é", "'")).repeat(random.nextInt(100_000))

                else -> RandomTexts.changed(value, random, 5)
            }
            headers.addUnsafeNonAscii(name, changed.filterNot { it in "\r\n\u0000" })
        }
        return Response.Builder()
            .request(Request.Builder().url("https://example.org/a.mp4").build())
            .protocol(Protocol.HTTP_1_1)
            .code(random.pick(listOf(200, 206, 302, 401, 403, 404, 416, 429, 500, 503)))
            .message("")
            .headers(headers.build())
            .build()
    }

    @Test
    fun everyAnswerIsUnderstoodOrIgnored() = RandomInputs.tryAll("Headers", usual = 5_000, share = 4) {
        val check = { random: Random ->
            val answer = answer(random)
            WebAnswer.fileName(answer)?.let { assertTrue(it.isNotBlank()) }
            WebAnswer.contentRange(answer)
            WebAnswer.isAttachment(answer)
            assertEquals(answer.isSuccessful, WebAnswer.problem(answer) == null)
        }
        check
    }
}
