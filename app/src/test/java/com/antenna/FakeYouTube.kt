package com.antenna

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.util.concurrent.CopyOnWriteArrayList

/** Stands in for YouTube in NewPipe: [answer] gives each request's HTTP status and text (429 as OkHttpDownloader has it). */
internal class FakeYouTube(private val answer: (Request) -> Pair<Int, String>) : Downloader() {

    /** The urls asked for. */
    val asked = CopyOnWriteArrayList<String>()

    init {
        NewPipe.init(this)
    }

    override fun execute(request: Request): Response {
        asked += request.url()
        val (code, text) = answer(request)
        if (code == 429) throw ReCaptchaException("reCaptcha challenge requested", request.url())
        return Response(code, "", emptyMap(), text, request.url())
    }
}
