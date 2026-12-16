package com.antenna.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Counts ("1.2M views") and the error messages people see. */
class TextTest {

    @Test
    fun `counts are shortened like YouTube's`() {
        assertEquals("", formatCount(-1, "view"))
        assertEquals("0 views", formatCount(0, "view"))
        assertEquals("1 view", formatCount(1, "view"))
        assertEquals("999 views", formatCount(999, "view"))
        assertEquals("1.2K views", formatCount(1_234, "view"))
        assertEquals("12K views", formatCount(12_345, "view"))
        assertEquals("4.6M subscribers", formatCount(4_600_000, "subscriber"))
        assertEquals("25M subscribers", formatCount(25_400_000, "subscriber"))
        assertEquals("1.8B views", formatCount(1_800_000_000, "view"))
    }

    @Test
    fun `whole numbers drop the decimal`() {
        assertEquals("1K views", formatCount(1_000, "view"))
        assertEquals("2M views", formatCount(2_000_000, "view"))
    }

    @Test
    fun `a count goes alone beside an icon`() {
        // A channel's subscribers, beside the people icon (👥 285K).
        assertEquals("0", compactCount(0))
        assertEquals("1", compactCount(1))
        assertEquals("999", compactCount(999))
        assertEquals("1K", compactCount(1_000))
        assertEquals("1.2K", compactCount(1_234))
        assertEquals("285K", compactCount(285_400))
        assertEquals("4.6M", compactCount(4_600_000))
        assertEquals("1.8B", compactCount(1_800_000_000))
    }

    @Test
    fun `playback speeds read like YouTube's`() {
        assertEquals("Normal", speedLabel(1f))
        assertEquals("0.25×", speedLabel(0.25f))
        assertEquals("1.5×", speedLabel(1.5f))
        assertEquals("2×", speedLabel(2f))
    }

    @Test
    fun `a double tap's seek says how far, as YouTube's does`() {
        assertEquals("10 seconds", secondsLabel(10_000))
        assertEquals("30 seconds", secondsLabel(30_000))
        assertEquals("1 second", secondsLabel(1_000))
    }

    @Test
    fun `errors read as what went wrong`() {
        assertEquals(
            "YouTube is limiting requests from this network. Wait a while, or switch networks.",
            ReCaptchaException("captcha", "https://www.youtube.com").readable(),
        )
        assertEquals(
            "This video is age-restricted, which needs a signed-in account.",
            AgeRestrictedContentException("age").readable(),
        )
        assertEquals(
            "YouTube is limiting requests from this network. Wait a while, or switch networks.",
            ParsingException("Got HTML document, expected JSON response (latest url was: \"https://youtubei.googleapis.com/youtubei/v1/player\")").readable(),
        )
        assertEquals("ParsingException: Could not get title", ParsingException("Could not get title").readable())
        assertEquals(
            "Can't reach YouTube. Check your internet connection.",
            UnknownHostException("www.youtube.com").readable(),
        )
    }

    @Test
    fun `members-only videos are told from paid ones, and neither offers Try again`() {
        // NewPipe's messages for the two
        val members = PaidContentException("This video is only available for members of the channel of this video")
        val paid = PaidContentException("This video is a paid video")
        assertTrue(members.isMembersOnly())
        assertFalse(paid.isMembersOnly())
        assertEquals("Only the channel's paying members can watch this video.", members.readable())
        assertEquals("This video has to be bought or rented on YouTube.", paid.readable())
        assertFalse(members.canRetry())
        assertFalse(paid.canRetry())
        assertFalse(PrivateContentException("This video is private").canRetry())
        assertTrue(UnknownHostException("www.youtube.com").canRetry())
        assertTrue(ContentNotAvailableException("Got error: \"Something went wrong\"").canRetry())
    }

    @Test
    fun `a lost connection waits for the network to come back, and YouTube's answers don't`() {
        assertTrue(UnknownHostException("www.youtube.com").isConnectionProblem()) // no network
        assertTrue(SocketTimeoutException("timeout").isConnectionProblem())
        assertTrue(SocketException("Connection reset").isConnectionProblem())
        assertTrue(ExtractionException("Could not fetch", SocketException("Software caused connection abort")).isConnectionProblem())
        assertFalse(ReCaptchaException("captcha", "https://www.youtube.com").isConnectionProblem())
        assertFalse(ContentNotAvailableException("Got error: \"This video is unavailable\"").isConnectionProblem())
        assertFalse(PrivateContentException("This video is private").isConnectionProblem())
    }

    @Test
    fun `YouTube's own reason is quoted for unavailable videos`() {
        assertEquals(
            "This video has been removed by the uploader",
            ContentNotAvailableException("Got error: \"This video has been removed by the uploader\"").readable(),
        )
        assertEquals("This video isn't available.", ContentNotAvailableException("no reason").readable())
    }
}
