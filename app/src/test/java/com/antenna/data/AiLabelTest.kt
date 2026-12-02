package com.antenna.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException

/**
 * YouTube's "Made with AI" label, read from a video's page data ([aiLabelIn]). The sections
 * are shaped like real ones: "Auto-dubbed" as YouTube sent it in December 2026, "Made with AI"
 * as open-source tools that read it document it.
 */
class AiLabelTest {

    private val madeWithAi = section(
        "Made with AI",
        "Sounds or visuals were altered or fully generated. Learn more",
        link = "//support.google.com/youtube/answer/15447836?hl=en",
    )
    private val autoDubbed = section(
        "Auto-dubbed",
        "Audio tracks for some languages were automatically generated. Learn more",
        link = "//support.google.com/youtube/answer/15569972?hl=en",
    )

    @Test
    fun `the label is read in YouTube's words, without its Learn more link`() {
        assertEquals(
            AiLabel("Made with AI", "Sounds or visuals were altered or fully generated."),
            aiLabelIn(page(madeWithAi)),
        )
    }

    @Test
    fun `an auto-dubbed video isn't labelled, though its note says generated`() {
        assertNull(aiLabelIn(page(autoDubbed)))
    }

    @Test
    fun `the label is found next to the auto-dub note`() {
        assertEquals("Made with AI", aiLabelIn(page(autoDubbed, madeWithAi))?.header)
    }

    @Test
    fun `the older wording counts too, even without a link`() {
        val old = section("Altered or synthetic content", "Sound or visuals were significantly edited or digitally generated.", link = null)
        assertEquals(
            AiLabel("Altered or synthetic content", "Sound or visuals were significantly edited or digitally generated."),
            aiLabelIn(page(old)),
        )
    }

    @Test
    fun `in another language, the help page it links to tells`() {
        val spanish = section(
            "Creado con IA",
            "Los sonidos o las imágenes se han alterado o generado por completo. Más información",
            link = "//support.google.com/youtube/answer/15447836?hl=es",
            linkText = "Más información",
        )
        assertEquals(
            AiLabel("Creado con IA", "Los sonidos o las imágenes se han alterado o generado por completo."),
            aiLabelIn(page(spanish)),
        )
        val dubbed = section("Doblado automáticamente", "Algo generado. Más información", "//support.google.com/youtube/answer/15569972?hl=es", "Más información")
        assertNull(aiLabelIn(page(dubbed)))
    }

    @Test
    fun `no section, or page data shaped otherwise, has no label`() {
        assertNull(aiLabelIn(page()))
        assertNull(aiLabelIn(plain(JSONObject("{}"))))
        assertNull(aiLabelIn(plain(JSONObject("""{"engagementPanels": "not a list"}"""))))
    }

    @Test
    fun `NewPipe still keeps the page data where the label is read from`() {
        val field = pageDataField
        assertNotNull("YoutubeStreamExtractor.nextResponse is gone: the Made with AI label can't be read", field)
        assertTrue(Map::class.java.isAssignableFrom(field!!.type))
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = throw IOException("no network in tests")
        })
        val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl(TestData.id(1)))
        assertNull(extractor.pageData()) // before it's fetched: nothing yet, and no error
    }

    /** A "How this was made" section; its text ends with a link to [link], if there's one. */
    private fun section(header: String, body: String, link: String?, linkText: String = "Learn more"): String {
        val start = body.indexOf(linkText)
        val runs = if (link == null || start < 0) "[]" else """
            [{"startIndex": $start, "length": ${linkText.length}, "onTap": {"innertubeCommand": {
                "commandMetadata": {"webCommandMetadata": {"url": "$link", "webPageType": "WEB_PAGE_TYPE_UNKNOWN"}},
                "urlEndpoint": {"url": "$link", "target": "TARGET_NEW_WINDOW"}}}}]
        """
        return """
            {"howThisWasMadeSectionViewModel": {
                "sectionTitle": {"content": "How this was made"},
                "bodyHeader": {"content": "$header"},
                "bodyText": {"content": "$body", "commandRuns": $runs}}}
        """
    }

    /** A video's page data with [items] in its description, after a panel of another kind (chapters). */
    private fun page(vararg items: String): Map<*, *> = plain(
        JSONObject(
            """
            {"engagementPanels": [
                {"engagementPanelSectionListRenderer": {"content": {"macroMarkersListRenderer": {"contents": []}}}},
                {"engagementPanelSectionListRenderer": {"content": {"structuredDescriptionContentRenderer": {"items": [
                    {"videoDescriptionHeaderRenderer": {}}${items.joinToString("") { ", $it" }}
                ]}}}}
            ]}
            """,
        ),
    )

    /**
     * JSON as the maps and lists NewPipe's own JSON is made of. (JSONObject.toMap would do, but
     * the tests compile against Android's org.json, which doesn't have it.)
     */
    private fun plain(o: JSONObject): Map<String, Any?> = o.keys().asSequence().associateWith { plainValue(o.get(it)) }

    private fun plainValue(v: Any?): Any? = when (v) {
        is JSONObject -> plain(v)
        is JSONArray -> (0 until v.length()).map { plainValue(v.get(it)) }
        JSONObject.NULL -> null
        else -> v
    }
}
