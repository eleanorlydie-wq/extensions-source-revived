package eu.kanade.tachiyomi.extension.en.zinmanganet

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class ZinmangaNet :
    Madara(
        "Zinmanga.net",
        "https://www.zinmanga.net",
        "en",
        dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        },
    ) {
    override val useLoadMoreRequest = LoadMoreStrategy.Never

    override val filterNonMangaItems = false

    // The site redirects addresses with a trailing slash
    override fun searchPage(page: Int): String = if (page == 1) "" else "page/$page"

    override fun popularMangaRequest(page: Int): Request = listRequest(page, "views")

    override fun popularMangaNextPageSelector(): String? = "a[aria-label=Next]"

    override fun latestUpdatesRequest(page: Int): Request = listRequest(page, "latest")

    private fun listRequest(page: Int, order: String): Request {
        val path = if (page == 1) "" else "/${searchPage(page)}"
        return GET("$baseUrl/$mangaSubString$path?s=&post_type=wp-manga&orderby=$order", headers)
    }

    override fun searchRequest(page: Int, query: String, filters: FilterList): Request {
        val url = super.searchRequest(page, query, filters).url.toString()
        return GET(url.replace("m_orderby=", "orderby="), headers)
    }

    override val statusFilterOptions: Map<String, String> = mapOf(
        intl["status_filter_completed"] to "completed",
        intl["status_filter_ongoing"] to "ongoing",
        intl["status_filter_canceled"] to "drop",
    )

    // The rest of the text is the same promotion on every title
    override val mangaDetailsSelectorDescription = "div.description-summary h3:containsOwn(Main Plot) + p"

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        author = document.select("script[type=application/ld+json]")
            .firstOrNull { it.data().contains("\"Book\"") }
            ?.let { runCatching { it.data().parseAs<BookDto>() }.getOrNull() }
            ?.author
            ?.map { it.name.trim() }
            ?.filter { it.isNotEmpty() && it.notUpdating() }
            ?.joinToString()
            ?.ifEmpty { null }
    }

    override fun chapterListRequest(manga: SManga): Request = chapterListRequest(getMangaUrl(manga).toHttpUrl().pathSegments[1], 1)

    private fun chapterListRequest(slug: String, page: Int): Request = GET("$baseUrl/api/comics/$slug/chapters?page=$page&per_page=100&order=desc", xhrHeaders)

    override fun chapterListParse(response: Response): List<SChapter> {
        val slug = response.request.url.pathSegments[2]
        var data = response.parseAs<ChaptersResponse>().data
        val chapters = data.chapters.toMutableList()
        while (data.currentPage < data.lastPage) {
            data = client.newCall(chapterListRequest(slug, data.currentPage + 1)).execute().parseAs<ChaptersResponse>().data
            chapters += data.chapters
        }

        return chapters.map { chapter ->
            SChapter.create().apply {
                url = "$baseUrl/$mangaSubString/$slug/${chapter.slug}$chapterUrlSuffix"
                name = chapter.name
                date_upload = dateFormat.tryParse(chapter.updatedAt)
            }
        }
    }

    // The image server only accepts the site itself as Referer, not the chapter page
    override fun imageRequest(page: Page): Request = GET(page.imageUrl!!, headers)
}
