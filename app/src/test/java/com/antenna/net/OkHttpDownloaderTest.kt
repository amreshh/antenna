package com.antenna.net

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/** What NewPipe gets of YouTube's answers (OkHttpDownloader). */
class OkHttpDownloaderTest {

    private fun get(url: String, code: Int, text: String) = OkHttpDownloader(
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(text.toResponseBody()).build()
        }.build(),
    ).get(url)

    private val feed = "https://www.youtube.com/feeds/videos.xml?channel_id=UCx"

    @Test
    fun `an error page isn't a channel's feed without videos`() {
        assertThrows(IOException::class.java) { get(feed, 500, "<html>Error 500</html>") }
        assertThrows(IOException::class.java) { get(feed, 200, "<html>Before you continue</html>") }
    }

    @Test
    fun `a feed, and a channel without one, are for NewPipe to read`() {
        assertEquals("<feed></feed>", get(feed, 200, "<feed></feed>").responseBody())
        assertEquals(404, get(feed, 404, "").responseCode())
    }

    @Test
    fun `other pages come with whatever YouTube answered`() {
        assertEquals(500, get("https://www.youtube.com/youtubei/v1/browse", 500, "").responseCode())
        assertThrows(ReCaptchaException::class.java) { get("https://www.youtube.com/", 429, "") }
    }
}
