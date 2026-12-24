package eu.kanade.tachiyomi.extension.es.submanhwa

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale

class Submanhwa : HttpSource() {

    override val name = "Submanhwa"
    override val baseUrl = "https://submanhwa.com"
    override val lang = "es"
    override val supportsLatest = true

    private val dateFormat = SimpleDateFormat("dd MMM. yyyy", Locale.ENGLISH)

    override fun headersBuilder() = super.headersBuilder()
        .add("Accept-Language", "es-PE,es;q=0.9,en-US;q=0.8,en;q=0.7")
        .add("Referer", "$baseUrl/")

    override fun popularMangaRequest(page: Int): Request = GET(
        baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("filterList")
            addQueryParameter("page", page.toString())
            addQueryParameter("sortBy", "views")
            addQueryParameter("asc", "false")
        }.build(),
        headers,
    )

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select(".series-card").map { element ->
            SManga.create().apply {
                title = element.selectFirst(".series-title")!!.text()
                setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
                thumbnail_url = element.selectFirst("img")!!.absUrl("src")
            }
        }
        val hasNextPage = document.selectFirst("li a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override fun latestUpdatesRequest(page: Int): Request = GET(baseUrl, headers)

    override fun latestUpdatesParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("a.up-card").map { element ->
            SManga.create().apply {
                title = element.selectFirst(".up-title")!!.text()
                setUrlWithoutDomain(element.absUrl("href"))
                thumbnail_url = element.selectFirst("img")?.imgAttr()
            }
        }

        return MangasPage(mangas, false)
    }

    override fun searchMangaRequest(
        page: Int,
        query: String,
        filters: FilterList,
    ): Request = GET(
        baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("filterList")
            addQueryParameter("page", page.toString())
            addQueryParameter("sortBy", "views")
            addQueryParameter("asc", "false")
            addQueryParameter("alpha", query)
        }.build(),
        headers,
    )

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            val info = document.selectFirst(".sr-info")!!

            title = info.selectFirst("h1")!!.text()
            thumbnail_url = document.selectFirst("img.sr-cover")?.absUrl("src")
            description = info.selectFirst(".sr-summary > p")?.text()

            status = when {
                info.selectFirst(".sr-badge.ongoing") != null -> SManga.ONGOING
                info.selectFirst(".sr-badge.ended") != null -> SManga.COMPLETED
                else -> SManga.UNKNOWN
            }

            author = info.select("dt:contains(Autor) + dd a").joinToString { it.text() }
            artist = info.select("dt:contains(Artist) + dd a").joinToString { it.text() }
            genre = info.select(".sr-cat, .sr-tag").joinToString { it.text().removePrefix("#").trim() }
        }
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        // The series page only contains the newest chapters, the site loads the others separately
        val mangaId = response.asJsoup().selectFirst("#item-rating")!!.attr("data-item")
        val url = "$baseUrl/lista-capitulos/serie/$mangaId".toHttpUrl().newBuilder()
            .addQueryParameter("orden", "desc")
            .addQueryParameter("limit", "200")

        val chapters = mutableListOf<SChapter>()
        do {
            url.setQueryParameter("offset", chapters.size.toString())
            val page = client.newCall(GET(url.build(), headers)).execute().parseAs<ChapterListDto>()
            val pageChapters = Jsoup.parseBodyFragment(page.html, baseUrl)
                .select("[id^=chapter-card]")
                .map(::chapterFromElement)
            chapters += pageChapters
        } while (page.hasNext && pageChapters.isNotEmpty())

        return chapters
    }

    private fun chapterFromElement(element: Element) = SChapter.create().apply {
        val a = element.selectFirst("a.lc-t")!!
        name = a.text()
        setUrlWithoutDomain(a.absUrl("href"))
        date_upload = dateFormat.tryParse(element.selectFirst(".lc-d")?.ownText()?.substringAfter(" "))
    }

    @Serializable
    private class ChapterListDto(
        val html: String,
        @SerialName("mas") val hasNext: Boolean,
    )

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select("#all img").mapIndexed { idx, img ->
            Page(idx, imageUrl = img.imgAttr())
        }
    }

    private fun Element.imgAttr(): String = when {
        hasAttr("data-src") -> attr("abs:data-src")
        else -> attr("abs:src")
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()
}
