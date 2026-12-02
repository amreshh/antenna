package com.antenna.data

import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor
import org.schabi.newpipe.extractor.stream.StreamExtractor
import java.lang.reflect.Field

/**
 * YouTube's label on a video whose creator says it was made or changed with AI, in YouTube's
 * words: [header] "Made with AI" (it used to say "Altered or synthetic content") and [text]
 * "Sounds or visuals were altered or fully generated." YouTube can also add it itself.
 * Creators only have to label realistic videos, so many AI-made videos don't have it.
 */
data class AiLabel(val header: String, val text: String)

/**
 * The "Made with AI" label in a video's page data (YouTube's `next` response, which NewPipe
 * fetches with the video's details), or null when it has none. It's in the description's
 * "How this was made" section, engagementPanels[].engagementPanelSectionListRenderer.content
 * .structuredDescriptionContentRenderer.items[].howThisWasMadeSectionViewModel: a header, a
 * line of text and a "Learn more" link to YouTube's help. The same section says when YouTube
 * dubbed the audio into other languages ("Auto-dubbed"; Antenna plays the original audio),
 * which isn't the label. Which help page it links to tells them apart in any language; the
 * words (YouTube answers NewPipe in English) are the fallback.
 *
 * The data is NewPipe's JSON (nanojson), read as the maps and lists it's made of.
 */
internal fun aiLabelIn(pageData: Map<*, *>): AiLabel? =
    pageData.list("engagementPanels").asSequence()
        .flatMap { panel ->
            panel.obj("engagementPanelSectionListRenderer").obj("content")
                .obj("structuredDescriptionContentRenderer").list("items").asSequence()
        }
        .mapNotNull { item -> item.obj("howThisWasMadeSectionViewModel").takeIf { it.isNotEmpty() }?.let(::labelOf) }
        .firstOrNull()

/** YouTube's help pages that a "How this was made" section links to. */
private val AI_HELP = listOf(
    "answer/15447836", // "Made with AI"
    "answer/14328491", // the older "Altered or synthetic content"
)
private val NOT_AI_HELP = listOf(
    "answer/15569972", // "Auto-dubbed"
    "answer/15446725", // "Captured with a camera"
)
private val AI_WORDS = Regex("made with ai|altered or synthetic|altered or fully generated|digitally (altered|generated)", RegexOption.IGNORE_CASE)

private fun labelOf(section: Map<*, *>): AiLabel? {
    val header = section.obj("bodyHeader").text("content").trim()
    val body = section.obj("bodyText")
    val content = body.text("content")
    val runs = body.list("commandRuns")
    val links = runs.map { run ->
        val command = run.obj("onTap").obj("innertubeCommand")
        command.obj("urlEndpoint").text("url").ifEmpty { command.obj("commandMetadata").obj("webCommandMetadata").text("url") }
    }
    val ai = when {
        links.any { link -> NOT_AI_HELP.any { it in link } } -> false
        links.any { link -> AI_HELP.any { it in link } } -> true
        else -> AI_WORDS.containsMatchIn(header) || AI_WORDS.containsMatchIn(content)
    }
    return if (ai) AiLabel(header.ifEmpty { "Made with AI" }, content.withoutLinkAtEnd(runs)) else null
}

/** The text without the "Learn more" link at its end: the label says enough on its own. */
private fun String.withoutLinkAtEnd(runs: List<*>): String {
    val cut = runs.mapNotNull { run ->
        val start = (run.value("startIndex") as? Number)?.toInt() ?: return@mapNotNull null
        val runLength = (run.value("length") as? Number)?.toInt() ?: return@mapNotNull null
        start.takeIf { start in 0..length && start + runLength >= length }
    }.minOrNull() ?: length
    return substring(0, cut).trim()
}

private fun Any?.value(key: String): Any? = (this as? Map<*, *>)?.get(key)
private fun Any?.obj(key: String): Map<*, *> = value(key) as? Map<*, *> ?: emptyMap<Any?, Any?>()
private fun Any?.list(key: String): List<*> = value(key) as? List<*> ?: emptyList<Any?>()
private fun Any?.text(key: String): String = value(key) as? String ?: ""

/**
 * The page data NewPipe fetched with the video's details (YouTube's `next` response). NewPipe
 * keeps it to itself, so it's read from its private field: null if a newer NewPipe renamed it
 * (AiLabelTest checks it's there) or the video isn't YouTube's.
 */
internal fun StreamExtractor.pageData(): Map<*, *>? =
    if (this !is YoutubeStreamExtractor) null
    else runCatching { pageDataField?.get(this) as? Map<*, *> }.getOrNull()

internal val pageDataField: Field? by lazy {
    runCatching { YoutubeStreamExtractor::class.java.getDeclaredField("nextResponse").apply { isAccessible = true } }.getOrNull()
}
