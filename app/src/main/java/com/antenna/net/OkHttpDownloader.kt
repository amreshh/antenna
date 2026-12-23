package com.antenna.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/** Desktop browser user agent, same style NewPipe uses for non-mobile requests. */
const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

/** Where channels' RSS feeds are. */
const val FEED_PATH = "/feeds/videos.xml"

/**
 * The HTTP layer NewPipeExtractor calls for every request it makes
 * (search pages, player responses, JS for signature decoding, ...).
 */
class OkHttpDownloader(private val client: OkHttpClient) : Downloader() {

    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody() else null

        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .method(method, body)
            .header("User-Agent", DESKTOP_USER_AGENT)

        for ((name, values) in request.headers()) {
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }

        val feed = request.url().toHttpUrl().encodedPath == FEED_PATH
        client.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 429) {
                // YouTube rate-limited this IP and wants a captcha.
                throw ReCaptchaException("reCaptcha challenge requested", request.url())
            }
            val text = resp.body.string()
            // NewPipe takes any answer but a 404 for a channel's feed, and an error page for one
            // without videos: the channel would lose those it has, and look like it has none.
            if (feed && resp.code != 404 && (!resp.isSuccessful || "<feed" !in text)) {
                throw IOException("YouTube sent no feed (HTTP ${resp.code})")
            }
            return Response(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                text,
                resp.request.url.toString(),
            )
        }
    }
}
