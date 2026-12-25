package eu.kanade.tachiyomi.extension.it.juinjutsuteamreader

import eu.kanade.tachiyomi.multisrc.foolslide.FoolSlide
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class JuinJutsuTeamReader : FoolSlide("Juin Jutsu Team Reader", "https://www.juinjutsureader.ovh", "it") {
    override val supportsLatest = false

    private val seenMangaUrls = mutableSetOf<String>()

    private val numberOnlyRegex = Regex("""\d+""")

    // /read/<title>/<language>/<volume>/<chapter>/ and, for a part of a chapter, one more number
    private val chapterNumberRegex = Regex("""/[a-z-]+/\d+/(\d+)(?:/(\d+))?/?$""")

    override fun popularMangaRequest(page: Int): Request {
        if (page == 1) seenMangaUrls.clear()
        return GET("$baseUrl/latest/$page/", headers)
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val mp = super.popularMangaParse(response)
        val newMangas = mp.mangas.filter { seenMangaUrls.add(it.url) }
        val hasNextPage = newMangas.isNotEmpty() && mp.hasNextPage
        return MangasPage(newMangas, hasNextPage)
    }

    override fun popularMangaNextPageSelector() = "div.next a"

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        // The site answers an empty search with an empty list
        if (query.isBlank()) return GET("$baseUrl/directory/$page/", headers)
        return super.searchMangaRequest(page, query, filters)
    }

    override fun searchMangaSelector() = "div.series_element"

    override fun searchMangaFromElement(element: Element): SManga = popularMangaFromElement(element)

    override fun searchMangaNextPageSelector() = popularMangaNextPageSelector()

    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        author = document.infoText("div.autore")
        artist = document.infoText("div.artista")
        description = document.infoText("div.trama")
        thumbnail_url = document.selectFirst("div.thumbnail_comic img")?.absUrl("src")?.replace("/thumb_", "/")
            ?: getDetailsThumbnail(document)
    }

    private fun Document.infoText(selector: String): String? = selectFirst("div.info_comic $selector")
        ?.ownText()?.removePrefix(":")?.trim()

    override fun chapterListSelector() = "div.group_comic div.element"

    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        chapterNumberRegex.find(url)?.destructured?.let { (number, part) ->
            chapter_number = "$number.${part.ifEmpty { "0" }}".toFloat()
        }
    }

    override fun chapterListParse(response: Response): List<SChapter> = super.chapterListParse(response).filter { chapter ->
        !chapter.name.trim().matches(numberOnlyRegex)
    }

    override fun chapterListRequest(manga: SManga): Request = super.chapterListRequest(manga).newBuilder()
        .removeHeader("If-Modified-Since")
        .removeHeader("If-None-Match")
        .build()

    override fun pageListRequest(chapter: SChapter): Request = super.pageListRequest(chapter).newBuilder()
        .removeHeader("If-Modified-Since")
        .removeHeader("If-None-Match")
        .build()
}
